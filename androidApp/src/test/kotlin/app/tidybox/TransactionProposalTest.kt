package app.tidybox

import app.tidybox.engine.TxType
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TransactionProposalTest {
    private val categories = listOf("Food", "Income")
    private val blank = CaptureDraft(type = null, currency = "EUR")

    @Test
    fun `a model response can fill a draft for phrases the parser did not recognize`() {
        val locale = Locale.forLanguageTag("ar-TN")
        val transcript = "في مقهى الورد عطيت خمسة وعشرين دينار تونسي بالكاش"
        val fallback = draftFromTranscript(transcript, locale, "EUR")
        assertNull(fallback.reviewed(locale))
        val output = """
            {"direction":"expense","amount":"25","currency":"TND","merchant":"مقهى الورد","payment":"CASH","category":"Food"}
        """.trimIndent()
        val proposal = assertNotNull(parseTransactionProposal(output, categories, fallback))
        assertEquals(CapturedTransaction(TxType.PURCHASE, 25.0, "TND", "مقهى الورد", PaymentMethod.CASH), proposal.draft.reviewed(locale))
        assertEquals("Food", proposal.category)
    }

    @Test
    fun `a conflicting model amount or direction is rejected`() {
        val fallback = CaptureDraft(TxType.PURCHASE, "25.50", "TND", "Cafe")
        val output = """
            {"direction":"expense","amount":25.500,"currency":"TND","merchant":"Cafe","payment":null,"category":"Food"}
        """.trimIndent()
        assertNotNull(parseTransactionProposal(output, categories, fallback))
        assertNull(parseTransactionProposal(output.replace("25.500", "52"), categories, fallback))
        assertNull(parseTransactionProposal(output.replace("expense", "income"), categories, fallback))
    }

    @Test
    fun `uncertain currency and unsolicited categories remain unset`() {
        val output = """
            {"direction":"expense","amount":"8","currency":"USD","merchant":null,"payment":"WIRE","category":"Invented"}
        """.trimIndent()
        val ambiguousCurrency = CaptureDraft(TxType.PURCHASE, "8", "")
        val proposal = assertNotNull(parseTransactionProposal(output, categories, ambiguousCurrency))
        assertEquals("", proposal.draft.currency)
        assertNull(proposal.draft.payment)
        assertNull(proposal.category)
        assertNull(proposal.draft.reviewed(Locale.US))
        assertNull(parseTransactionProposal("null", categories, blank))
        assertNull(parseTransactionProposal("[]", categories, blank))
        assertNull(parseTransactionProposal("""{"amount":"8"}""", categories, blank))
    }
}
