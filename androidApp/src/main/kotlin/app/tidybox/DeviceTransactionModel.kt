package app.tidybox

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

internal enum class TransactionModelStatus { READY, DOWNLOADABLE, DOWNLOADING, UNAVAILABLE }

/** Android AICore owns the weights and runs inference on the device. */
internal class DeviceTransactionModel {
    private val client = lazy { Generation.getClient() }

    suspend fun status(): TransactionModelStatus = withTimeoutOrNull(5_000) {
        modelCall {
            when (client.value.checkStatus()) {
                FeatureStatus.AVAILABLE -> TransactionModelStatus.READY
                FeatureStatus.DOWNLOADABLE -> TransactionModelStatus.DOWNLOADABLE
                FeatureStatus.DOWNLOADING -> TransactionModelStatus.DOWNLOADING
                else -> TransactionModelStatus.UNAVAILABLE
            }
        }
    } ?: TransactionModelStatus.UNAVAILABLE

    suspend fun download(): Boolean = modelCall {
        val result = client.value.download().firstOrNull {
            it is DownloadStatus.DownloadCompleted || it is DownloadStatus.DownloadFailed
        }
        result is DownloadStatus.DownloadCompleted
    } ?: false

    suspend fun interpret(
        transcript: String,
        speechLocale: Locale,
        categories: List<String>,
        fallback: CaptureDraft,
    ): TransactionProposal? {
        if (transcript.length > 500) return null
        return withTimeoutOrNull(15_000) {
            modelCall {
                val request = generateContentRequest(TextPart(transactionPrompt(transcript, speechLocale, categories))) {
                    temperature = 0f
                    maxOutputTokens = 256
                }
                val text = client.value.generateContent(request).candidates.firstOrNull()?.text ?: return@modelCall null
                parseTransactionProposal(text, categories, fallback)
            }
        }
    }

    fun close() {
        if (client.isInitialized()) client.value.close()
    }

    private suspend fun <T> modelCall(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
