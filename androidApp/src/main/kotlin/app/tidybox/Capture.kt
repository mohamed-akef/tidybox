package app.tidybox

import app.tidybox.db.TidyBoxDb
import app.tidybox.engine.CategoryReason
import app.tidybox.engine.RulePack
import app.tidybox.engine.Transaction
import app.tidybox.engine.TxType
import app.tidybox.engine.categorize
import app.tidybox.engine.normalize
import app.tidybox.engine.normalizeMerchant
import java.math.BigDecimal
import java.text.DecimalFormatSymbols
import java.util.Currency
import java.util.Locale
import java.util.UUID

internal enum class CaptureSource { VOICE, MANUAL }

internal enum class PaymentMethod(val label: Int) {
    CASH(R.string.payment_cash),
    CREDIT_CARD(R.string.payment_credit),
    DEBIT_CARD(R.string.payment_debit),
    TRANSFER(R.string.payment_transfer),
    OTHER(R.string.payment_other),
}

internal data class CapturedTransaction(
    val type: TxType,
    val amount: Double,
    val currency: String,
    val merchant: String?,
    val payment: PaymentMethod?,
) {
    init {
        require(amount.isFinite() && amount > 0)
        require(currencyCode(currency) == currency)
    }
}

internal data class CaptureDraft(
    val type: TxType = TxType.PURCHASE,
    val amount: String = "",
    val currency: String = "",
    val merchant: String = "",
    val payment: PaymentMethod? = null,
) {
    fun reviewed(locale: Locale): CapturedTransaction? {
        val code = currencyCode(currency) ?: return null
        val number = readAmount(amount, locale) ?: return null
        if (number.stripTrailingZeros().scale() > currencyFractionDigits(code)) return null
        return CapturedTransaction(type, number.toDouble(), code, merchant.trim().ifEmpty { null }, payment)
    }
}

private val ISO_CODE = Regex("[A-Z]{3}")

internal fun currencyCode(input: String): String? {
    val code = input.trim().uppercase(Locale.ROOT)
    if (!ISO_CODE.matches(code)) return null
    return runCatching { Currency.getInstance(code) }.getOrNull()
        ?.takeIf { it.defaultFractionDigits >= 0 }?.currencyCode
}

internal fun currencyFractionDigits(code: String): Int =
    runCatching { Currency.getInstance(code).defaultFractionDigits }.getOrDefault(2)

private val DECIMAL = Regex("[0-9]+(?:\\.[0-9]{1,4})?")

private fun readAmount(text: String, locale: Locale): BigDecimal? {
    val separator = DecimalFormatSymbols.getInstance(locale).decimalSeparator
    // In a dot-decimal locale, "1,250" is ambiguous. Leave it for review.
    val normalized = normalize(text).replace(separator, '.').replace('٫', '.')
    if (!DECIMAL.matches(normalized)) return null
    return normalized.toBigDecimalOrNull()?.takeIf { it.signum() > 0 && it.toDouble().isFinite() }
}

private val EXPENSE_WORDS = Regex("^(?:i )?(?:spent|paid|bought|دفعت|صرفت|اشتريت)\\s+", RegexOption.IGNORE_CASE)
private val INCOME_WORDS = Regex("^(?:i )?(?:received|earned|got paid|استلمت|تلقيت|قبضت)\\s+", RegexOption.IGNORE_CASE)
private val NUMBER = Regex("^([\\p{Nd}]+(?:[.,٫][\\p{Nd}]+)?)(?=\\s|$)")
private val ISO_TOKEN = Regex("^([a-z]{3})(?:\\s+|$)", RegexOption.IGNORE_CASE)
private val DOLLAR_CODES = setOf("USD", "CAD", "AUD", "NZD", "SGD", "HKD", "TWD", "MXN", "ARS", "CLP", "COP", "UYU")
private val DINAR_CODES = setOf("TND", "DZD", "LYD", "BHD", "IQD", "JOD", "KWD", "RSD")
private val DOLLARS = Regex("^dollars?\\b|^دولار(?=\\s|$)", RegexOption.IGNORE_CASE)
private val DINARS = Regex("^dinars?\\b|^دينار(?=\\s|$)", RegexOption.IGNORE_CASE)
private val CURRENCIES = listOf(
    Regex("^us dollars?\\b|^دولار [أا]مريكي(?=\\s|$)", RegexOption.IGNORE_CASE) to "USD",
    Regex("^euros?\\b|^يورو(?=\\s|$)", RegexOption.IGNORE_CASE) to "EUR",
    Regex("^tunisian dinars?\\b|^دينار تونسي(?=\\s|$)", RegexOption.IGNORE_CASE) to "TND",
    Regex("^saudi riyals?\\b|^ريال سعودي(?=\\s|$)", RegexOption.IGNORE_CASE) to "SAR",
    Regex("^egyptian pounds?\\b|^جنيه مصري(?=\\s|$)", RegexOption.IGNORE_CASE) to "EGP",
)
private val PAYMENT_WORDS = mapOf(
    PaymentMethod.CASH to "(?:in cash|with cash|نقد[اً]*|كاش)",
    PaymentMethod.CREDIT_CARD to "(?:(?:by |with (?:a |my )?|on (?:a |my )?)credit card|ببطاقة ائتمان)",
    PaymentMethod.DEBIT_CARD to "(?:(?:by |with (?:a |my )?|on (?:a |my )?)debit card|ببطاقة خصم)",
    PaymentMethod.TRANSFER to "(?:by (?:bank )?transfer|بتحويل(?: بنكي)?)",
).mapValues { (_, words) -> Regex("(?:^|\\s)$words$", RegexOption.IGNORE_CASE) }
private val MERCHANT_PREFIX = Regex("^(?:at|from|to|for|on|في|من|إلى|الى|عند)\\s+", RegexOption.IGNORE_CASE)
private val SECOND_AMOUNT = Regex("(?:\\band\\b|\\bor\\b|(?:^|\\s)و)\\s*[\\p{Nd}]", RegexOption.IGNORE_CASE)

private fun spokenCurrency(text: String, default: String): Pair<String, Int>? {
    when (text.firstOrNull()) {
        '$' -> return default.takeIf { it in DOLLAR_CODES }.orEmpty() to 1
        '€' -> return "EUR" to 1
    }
    val token = ISO_TOKEN.find(text)
    val code = token?.groupValues?.get(1)?.let(::currencyCode)
    if (token != null && code != null) return code to token.range.last + 1
    for ((pattern, currency) in CURRENCIES) {
        val match = pattern.find(text) ?: continue
        return currency to match.range.last + 1
    }
    DOLLARS.find(text)?.let { return default.takeIf { it in DOLLAR_CODES }.orEmpty() to (it.range.last + 1) }
    DINARS.find(text)?.let { return default.takeIf { it in DINAR_CODES }.orEmpty() to (it.range.last + 1) }
    return null
}

/** Proposes fields for one spoken transaction. The user confirms the draft before any write. */
internal fun draftFromTranscript(transcript: String, locale: Locale, defaultCurrency: String): CaptureDraft {
    val text = transcript.trim().trimEnd('.', '!', '؟', '?').replace(Regex("\\s+"), " ")
    val income = INCOME_WORDS.find(text)
    val direction = income ?: EXPENSE_WORDS.find(text)
    val type = if (income != null) TxType.DEPOSIT else TxType.PURCHASE
    val draft = CaptureDraft(type = type, currency = defaultCurrency)
    val phrase = direction?.let { text.substring(it.range.last + 1) } ?: text
    val currencyFirst = spokenCurrency(phrase, defaultCurrency)
    val value = phrase.drop(currencyFirst?.second ?: 0).trimStart()
    val number = NUMBER.find(value) ?: return draft
    val amount = readAmount(number.value, locale) ?: return draft
    val rest = value.substring(number.range.last + 1).trimStart()
    val currencyLast = if (currencyFirst == null) spokenCurrency(rest, defaultCurrency) else null
    val details = rest.drop(currencyLast?.second ?: 0).trimStart()
    val payment = PAYMENT_WORDS.entries.firstOrNull { (_, pattern) -> pattern.containsMatchIn(details) }
    val withoutPayment = payment?.value?.replace(details, "")?.trimEnd() ?: details
    val merchantPrefix = MERCHANT_PREFIX.find(withoutPayment)
    if (withoutPayment.isNotEmpty() && (merchantPrefix == null || SECOND_AMOUNT.containsMatchIn(withoutPayment))) return draft
    val merchant = merchantPrefix?.let { withoutPayment.substring(it.range.last + 1) }.orEmpty()
    return CaptureDraft(
        type, amount.stripTrailingZeros().toPlainString(),
        currencyFirst?.first ?: currencyLast?.first ?: defaultCurrency, merchant, payment?.key,
    )
}

internal fun storeCapture(
    db: TidyBoxDb,
    pack: RulePack,
    capture: CapturedTransaction,
    source: CaptureSource,
    receivedAt: Long,
    id: UUID,
    categoryOverride: String? = null,
): Boolean = db.transactionWithResult {
    val q = db.tidyBoxQueries
    val hash = "capture:$id"
    q.insertCapture(hash, receivedAt, source.name)
    val row = q.captureByHash(hash).executeAsOne()
    if (row.tx_id != null) return@transactionWithResult false

    val merchantKey = normalizeMerchant(capture.merchant).ifEmpty { null }
    val overrides = q.rules().executeAsList().associate { it.merchant_key to it.category }
    val tx = Transaction(capture.type, capture.amount, capture.currency, capture.merchant, null, null, null)
    val category = categorize(tx, overrides, pack)
    q.insertTx(
        row.id, capture.type.name, capture.amount, capture.currency, capture.merchant, merchantKey,
        null, null, categoryOverride ?: category.category,
        if (categoryOverride == null) category.reason.name else CategoryReason.OVERRIDE.name, capture.payment?.name,
    )
    true
}
