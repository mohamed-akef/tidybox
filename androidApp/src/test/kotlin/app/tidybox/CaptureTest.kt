package app.tidybox

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.tidybox.db.TidyBoxDb
import app.tidybox.engine.RulePack
import app.tidybox.engine.TxType
import org.junit.Test
import java.util.Locale
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaptureTest {
    @Test
    fun `English speech prefills amount merchant and payment method`() {
        val draft = draftFromTranscript("I spent 12.50 USD at Cedar Café in cash.", Locale.US, "TND")
        assertEquals(CapturedTransaction(TxType.PURCHASE, 12.5, "USD", "Cedar Café", PaymentMethod.CASH), draft.reviewed(Locale.US))
    }

    @Test
    fun `English voice capture leaves unclear payments for manual entry`() {
        for (transcript in listOf(
            "I didn’t pay 100 Egyptian pounds. The order was cancelled.",
            "Tomorrow I will pay 70 Egyptian pounds to the pharmacy",
            "I paid 20 Egyptian pounds at the bakery, then paid 50 Egyptian pounds at the pharmacy",
            "Does this cafe charge 25 Egyptian pounds",
        )) {
            assertTrue(needsManualVoiceEntry(transcript), transcript)
        }
        assertFalse(needsManualVoiceEntry("I received 250 USD from Sam by bank transfer"))
        val draft = draftFromTranscript("I paid 50 at Palm Restaurant in cash", ENGLISH_SPEECH_LOCALE, "USD")
        assertEquals("50", draft.amount)
        assertEquals("", draft.currency)
        assertNull(draft.reviewed(Locale.US))
    }

    @Test
    fun `Arabic speech preserves the merchant and all three dinar decimal places`() {
        val locale = Locale.forLanguageTag("ar-TN")
        val draft = draftFromTranscript("دفعت ١٢٫٥٢٥ دينار تونسي في مقهى الأندلس نقدًا", locale, "EUR")
        assertEquals(CapturedTransaction(TxType.PURCHASE, 12.525, "TND", "مقهى الأندلس", PaymentMethod.CASH), draft.reviewed(locale))
    }

    @Test
    fun `Tunisian Arabic expense and Arabic income land in the right categories`() {
        val locale = Locale.forLanguageTag("ar-TN")
        val expense = draftFromTranscript("خلصت \u061C١٢٫٥٢٥ دينار تونسي عند مقهى الأندلس بالكاش", locale, "EUR").reviewed(locale)
        assertEquals(CapturedTransaction(TxType.PURCHASE, 12.525, "TND", "مقهى الأندلس", PaymentMethod.CASH), expense)
        val income = draftFromTranscript("استلمتُ ٢٥٠ دينارًا تونسيًا من أحمد بتحويل بنكي", locale, "EUR").reviewed(locale)
        assertEquals(CapturedTransaction(TxType.DEPOSIT, 250.0, "TND", "أحمد", PaymentMethod.TRANSFER), income)

        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            TidyBoxDb.Schema.create(driver)
            val db = TidyBoxDb(driver)
            storeCapture(db, RulePack.bundled, checkNotNull(expense), CaptureSource.VOICE, 100, UUID.randomUUID())
            storeCapture(db, RulePack.bundled, checkNotNull(income), CaptureSource.VOICE, 200, UUID.randomUUID())
            val rows = db.tidyBoxQueries.recentTx().executeAsList()
            assertEquals(listOf("Income", "Food"), rows.map { it.category })
            assertEquals(listOf("أحمد", "مقهى الأندلس"), rows.map { it.merchant })
        }
    }

    @Test
    fun `French speech parses comma decimals and merchant first with a selected category`() {
        val draft = draftFromTranscript("J’ai payé chez Carrefour pour 12,50 € par carte de crédit", Locale.FRANCE, "TND")
        val capture = checkNotNull(draft.reviewed(Locale.US))
        assertEquals(CapturedTransaction(TxType.PURCHASE, 12.5, "EUR", "Carrefour", PaymentMethod.CREDIT_CARD), capture)
        val cafe = checkNotNull(draftFromTranscript("J’ai payé 5 € au café", Locale.FRANCE, "EUR").reviewed(Locale.US))
        assertEquals("Food", categorizeCapture(cafe, emptyMap(), RulePack.bundled).category)

        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            TidyBoxDb.Schema.create(driver)
            val db = TidyBoxDb(driver)
            val pack = RulePack.bundled
            storeCapture(db, pack, capture, CaptureSource.VOICE, 100, UUID.randomUUID())
            storeCapture(db, pack, capture, CaptureSource.VOICE, 200, UUID.randomUUID(), categoryOverride = "Food")
            assertEquals(listOf("Food", "Groceries"), db.tidyBoxQueries.recentTx().executeAsList().map { it.category })
            assertTrue(db.tidyBoxQueries.rules().executeAsList().isEmpty())
        }
    }

    @Test
    fun `a numeric transcript without a direction needs confirmation`() {
        for (transcript in listOf("25 EUR", "Ich habe im Café 25 Euro bezahlt")) {
            val draft = draftFromTranscript(transcript, Locale.GERMANY, "USD")
            assertEquals("25", draft.amount)
            assertEquals("EUR", draft.currency)
            assertNull(draft.reviewed(Locale.GERMANY))
            assertEquals(TxType.DEPOSIT, draft.copy(type = TxType.DEPOSIT).reviewed(Locale.GERMANY)?.type)
        }
        assertEquals("", draftFromTranscript("2 Artikel für 25 EUR", Locale.GERMANY, "USD").amount)
    }

    @Test
    fun `speech recognizes income and does not guess amounts or ambiguous currencies`() {
        val income = draftFromTranscript("I received 40 EUR from Sam by bank transfer", Locale.US, "USD")
        assertEquals(CapturedTransaction(TxType.DEPOSIT, 40.0, "EUR", "Sam", PaymentMethod.TRANSFER), income.reviewed(Locale.US))
        assertEquals("", draftFromTranscript("I spent 12 or 20 USD at the cafe", Locale.US, "USD").amount)
        assertEquals("", draftFromTranscript("Paid 1,250 USD", Locale.US, "USD").amount)
        val dollars = draftFromTranscript("Paid \$12.50 at the cafe", Locale.US, "TND")
        assertEquals("12.5", dollars.amount)
        assertEquals("", dollars.currency)
        assertNull(dollars.reviewed(Locale.US))
        assertNull(CaptureDraft(amount = "1.234", currency = "USD").reviewed(Locale.US))
    }

    @Test
    fun `captured transactions survive SMS reprocessing and keep private details out of samples`() {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            TidyBoxDb.Schema.create(driver)
            val db = TidyBoxDb(driver)
            val q = db.tidyBoxQueries
            val pack = RulePack.bundled
            val id = UUID.randomUUID()
            val entry = CapturedTransaction(TxType.PURCHASE, 12.5, "TND", "Private counterparty", PaymentMethod.CREDIT_CARD)
            assertTrue(storeCapture(db, pack, entry, CaptureSource.VOICE, 100, id))
            assertFalse(storeCapture(db, pack, entry, CaptureSource.VOICE, 100, id))
            assertTrue(storeCapture(db, pack, entry, CaptureSource.MANUAL, 101, UUID.randomUUID()))

            assertEquals(0, reparseUnread(db, pack, keepRaw = false))
            assertTrue(q.allMessages().executeAsList().isEmpty())
            assertTrue(q.uncategorizedMerchants().executeAsList().isEmpty())
            assertEquals(2, q.savedCaptures().executeAsList().size)
            val row = q.recentTx().executeAsList().last()
            val detail = q.txDetail(row.id).executeAsOne()
            assertEquals("VOICE", detail.capture_source)
            assertEquals("CREDIT_CARD", detail.payment_method)
            assertEquals("", detail.body)
            assertEquals(entry.merchant, detail.merchant)

            q.setHidden(1, row.id)
            assertFalse(storeCapture(db, pack, entry, CaptureSource.VOICE, 100, id))
            assertEquals(1, q.savedCaptures().executeAsList().size)
        }
    }
}
