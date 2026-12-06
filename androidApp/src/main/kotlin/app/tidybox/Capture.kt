package app.tidybox

import app.tidybox.db.TidyBoxDb
import app.tidybox.engine.Categorized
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
    val type: TxType? = TxType.PURCHASE,
    val amount: String = "",
    val currency: String = "",
    val merchant: String = "",
    val payment: PaymentMethod? = null,
) {
    fun reviewed(locale: Locale): CapturedTransaction? {
        val direction = type ?: return null
        val code = currencyCode(currency) ?: return null
        val number = readAmount(amount, locale) ?: return null
        if (number.stripTrailingZeros().scale() > currencyFractionDigits(code)) return null
        return CapturedTransaction(direction, number.toDouble(), code, merchant.trim().ifEmpty { null }, payment)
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

private val EXPENSE_WORDS = Regex(
    "^(?:i |j['’]ai )?(?:spent|paid|bought|payé|dépensé|acheté|دفعت|صرفت|اشتريت|خلصت|شريت)[\\u064B-\\u0652]*\\s+",
    RegexOption.IGNORE_CASE,
)
private val INCOME_WORDS = Regex(
    "^(?:i |j['’]ai )?(?:received|earned|got paid|reçu|gagné|استلمت|تلقيت|قبضت|تحصلت على)[\\u064B-\\u0652]*\\s+",
    RegexOption.IGNORE_CASE,
)
private const val SPOKEN_NUMBER = "[\\p{Nd}]+(?:[.,٫][\\p{Nd}]+)?"
private val NUMBER = Regex("^$SPOKEN_NUMBER(?=\\s|[€$،]|$)")
private val NUMBER_ANYWHERE = Regex("(?<![\\p{L}\\p{Nd}.,٫])$SPOKEN_NUMBER(?![\\p{L}\\p{Nd}.,٫])")
private val ISO_TOKEN = Regex("^([a-z]{3})(?=\\s|[,،]|$)", RegexOption.IGNORE_CASE)
private val CURRENCY_BEFORE_NUMBER = Regex("(?:^|\\s)[a-z]{3}$|[€$]$", RegexOption.IGNORE_CASE)
private val DOLLAR_CODES = setOf("USD", "CAD", "AUD", "NZD", "SGD", "HKD", "TWD", "MXN", "ARS", "CLP", "COP", "UYU")
private val DINAR_CODES = setOf("TND", "DZD", "LYD", "BHD", "IQD", "JOD", "KWD", "RSD")
private val DOLLARS = Regex("^dollars?\\b|^دولار(?=\\s|$)", RegexOption.IGNORE_CASE)
private val DINARS = Regex("^dinars?\\b|^دينار[ًا]*(?=\\s|[,،]|$)", RegexOption.IGNORE_CASE)
private val CURRENCIES = listOf(
    Regex("^us dollars?\\b|^دولار [أا]مريكي(?=\\s|$)", RegexOption.IGNORE_CASE) to "USD",
    Regex("^euros?\\b|^يورو(?=\\s|$)", RegexOption.IGNORE_CASE) to "EUR",
    Regex("^(?:tunisian dinars?|dinars? tunisiens?)\\b|^دينار[ًا]* تونسي[ًا]*(?=\\s|[,،]|$)", RegexOption.IGNORE_CASE) to "TND",
    Regex("^saudi riyals?\\b|^ريال سعودي(?=\\s|$)", RegexOption.IGNORE_CASE) to "SAR",
    Regex("^egyptian pounds?\\b|^جنيه مصري(?=\\s|$)", RegexOption.IGNORE_CASE) to "EGP",
)
private val PAYMENT_WORDS = mapOf(
    PaymentMethod.CASH to "(?:in cash|with cash|en espèces|en liquide|نقد[اً]*|نقدي[اً]*|كاش|بالكاش)",
    PaymentMethod.CREDIT_CARD to "(?:(?:by |with (?:a |my )?|on (?:a |my )?)credit card|par carte de crédit|ببطاقة ائتمان)",
    PaymentMethod.DEBIT_CARD to "(?:(?:by |with (?:a |my )?|on (?:a |my )?)debit card|par carte de débit|ببطاقة خصم)",
    PaymentMethod.TRANSFER to "(?:by (?:bank )?transfer|par virement(?: bancaire)?|بتحويل(?: بنكي)?)",
).mapValues { (_, words) -> Regex("(?:^|[\\s,،]+)$words$", RegexOption.IGNORE_CASE) }
private val MERCHANT_PREFIX = Regex("^(?:at|from|to|for|on|chez|pour|de|à|au|aux|في|من|إلى|الى|عند)\\s+", RegexOption.IGNORE_CASE)
private val MERCHANT_FIRST_AMOUNT = Regex(
    "\\s+(?:for\\s+|pour\\s+|بـ?\\s*)(?=[\\p{Nd}€$]|[a-z]{3} +[\\p{Nd}])",
    RegexOption.IGNORE_CASE,
)
private val SECOND_AMOUNT = Regex("(?:\\b(?:and|or|et|ou)\\b|(?:^|\\s)و)\\s*[\\p{Nd}€$]", RegexOption.IGNORE_CASE)
private val SPEECH_SPACES = Regex("[\\s\\p{Zs}]+")
private val BIDI_CONTROLS = Regex("[\\u061C\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]")
private val INCOMPLETE_ENGLISH_TRANSACTION = Regex(
    "^(?:tomorrow[,\\s]+)?(?:i\\s+)?(?:did not|didn't|will|won't|never|plan to|am going to)\\s+" +
        "(?:pay|spend|buy|receive|get paid)\\b",
    RegexOption.IGNORE_CASE,
)
private val ADDITIONAL_ENGLISH_TRANSACTION = Regex(
    "\\b(?:then|and|after that)\\s+(?:i\\s+)?(?:paid|spent|bought|received|earned|got paid)\\s+",
    RegexOption.IGNORE_CASE,
)
private val ENGLISH_PRICE_QUESTION = Regex("^(?:how much|what does|does)\\b", RegexOption.IGNORE_CASE)

internal fun needsManualVoiceEntry(transcript: String): Boolean {
    val text = SPEECH_SPACES.replace(transcript.replace('’', '\''), " ").trim()
    return text.endsWith('?') || ENGLISH_PRICE_QUESTION.containsMatchIn(text) ||
        INCOMPLETE_ENGLISH_TRANSACTION.containsMatchIn(text) ||
        ADDITIONAL_ENGLISH_TRANSACTION.containsMatchIn(text)
}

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

/** Recognize one explicitly priced amount in an unfamiliar sentence. Direction still needs review. */
private fun draftFromPrice(text: String, locale: Locale, draft: CaptureDraft): CaptureDraft {
    val number = NUMBER_ANYWHERE.findAll(text).singleOrNull() ?: return draft
    val amount = readAmount(number.value, locale) ?: return draft
    val after = text.substring(number.range.last + 1).trimStart()
    val before = text.substring(0, number.range.first).trimEnd()
    val leadingCurrency = CURRENCY_BEFORE_NUMBER.find(before)?.value?.trim()
    val currency = spokenCurrency(after, "") ?: leadingCurrency?.let { spokenCurrency(it, "") } ?: return draft
    return draft.copy(amount = amount.stripTrailingZeros().toPlainString(), currency = currency.first)
}

/** Proposes fields for one spoken transaction. The user confirms the draft before any write. */
internal fun draftFromTranscript(transcript: String, locale: Locale, defaultCurrency: String): CaptureDraft {
    val text = SPEECH_SPACES.replace(BIDI_CONTROLS.replace(transcript, ""), " ").trim().trimEnd('.', '!', '؟', '?')
    val income = INCOME_WORDS.find(text)
    val expense = EXPENSE_WORDS.find(text)
    val direction = income ?: expense
    val draft = CaptureDraft(type = when {
        income != null -> TxType.DEPOSIT
        expense != null -> TxType.PURCHASE
        else -> null
    }, currency = defaultCurrency)
    if (direction == null) return draftFromPrice(text, locale, draft)
    val phrase = text.substring(direction.range.last + 1)

    val directCurrency = spokenCurrency(phrase, defaultCurrency)
    val directValue = phrase.drop(directCurrency?.second ?: 0).trimStart()
    val directNumber = NUMBER.find(directValue)
    val merchantFirst = if (directNumber == null) MERCHANT_FIRST_AMOUNT.find(phrase) else null
    val amountPhrase = merchantFirst?.let { phrase.substring(it.range.last + 1) } ?: phrase
    val currencyFirst = if (merchantFirst == null) directCurrency else spokenCurrency(amountPhrase, defaultCurrency)
    val value = if (merchantFirst == null) directValue else amountPhrase.drop(currencyFirst?.second ?: 0).trimStart()
    val number = directNumber ?: NUMBER.find(value) ?: return draft
    val amount = readAmount(number.value, locale) ?: return draft
    val rest = value.substring(number.range.last + 1).trimStart()
    val currencyLast = if (currencyFirst == null) spokenCurrency(rest, defaultCurrency) else null
    val details = rest.drop(currencyLast?.second ?: 0).trimStart(' ', ',', '،')
    val payment = PAYMENT_WORDS.entries.firstOrNull { (_, pattern) -> pattern.containsMatchIn(details) }
    val withoutPayment = payment?.value?.replace(details, "")?.trimEnd() ?: details
    if (SECOND_AMOUNT.containsMatchIn(phrase)) return draft
    val merchantPrefix = MERCHANT_PREFIX.find(withoutPayment)
    if (withoutPayment.isNotEmpty() && (merchantPrefix == null || merchantFirst != null)) return draft
    val merchant = if (merchantFirst != null) {
        phrase.substring(0, merchantFirst.range.first).replaceFirst(MERCHANT_PREFIX, "").trim()
    } else {
        merchantPrefix?.let { withoutPayment.substring(it.range.last + 1) }.orEmpty()
    }
    return draft.copy(
        amount = amount.stripTrailingZeros().toPlainString(),
        currency = currencyFirst?.first ?: currencyLast?.first.orEmpty(),
        merchant = merchant,
        payment = payment?.key,
    )
}

internal fun categorizeCapture(capture: CapturedTransaction, overrides: Map<String, String>, pack: RulePack): Categorized =
    categorize(Transaction(capture.type, capture.amount, capture.currency, capture.merchant, null, null, null), overrides, pack)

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
    val category = categorizeCapture(capture, overrides, pack)
    q.insertTx(
        row.id, capture.type.name, capture.amount, capture.currency, capture.merchant, merchantKey,
        null, null, categoryOverride ?: category.category,
        if (categoryOverride == null) category.reason.name else CategoryReason.OVERRIDE.name, capture.payment?.name,
    )
    true
}
