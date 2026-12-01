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
    fun `Arabic speech preserves the merchant and all three dinar decimal places`() {
        val locale = Locale.forLanguageTag("ar-TN")
        val draft = draftFromTranscript("دفعت ١٢٫٥٢٥ دينار تونسي في مقهى الأندلس نقدًا", locale, "EUR")
        assertEquals(CapturedTransaction(TxType.PURCHASE, 12.525, "TND", "مقهى الأندلس", PaymentMethod.CASH), draft.reviewed(locale))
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
