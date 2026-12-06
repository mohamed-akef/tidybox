package app.tidybox

import android.content.Context
import android.os.Build
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Runs only the verified model installed in app-specific storage. */
internal class GemmaTransactionModel(private val context: Context) {
    private val legacyModel = File(context.noBackupFilesDir, MODEL_NAME)
    private val downloadedModel get() = context.getExternalFilesDir(null)?.let { File(it, MODEL_NAME) }
    private fun installedModel() = sequenceOf(legacyModel, downloadedModel).filterNotNull().firstOrNull {
        it.length() == MODEL_BYTES
    }

    val supported: Boolean get() = "arm64-v8a" in Build.SUPPORTED_64_BIT_ABIS
    fun installed(): Boolean = supported && installedModel() != null

    suspend fun install(download: File): Boolean = withContext(Dispatchers.IO) {
        modelAccess.withLock {
            if (!supported) return@withLock false
            if (installed()) return@withLock true
            val model = downloadedModel ?: return@withLock false
            if (download.length() != MODEL_BYTES) return@withLock false
            try {
                val hash = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(256 * 1024)
                download.inputStream().use { input ->
                    while (true) {
                        ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        hash.update(buffer, 0, count)
                    }
                }
                val sha = hash.digest().joinToString("") { "%02x".format(it) }
                if (sha != MODEL_SHA256) return@withLock false
                ensureActive()
                Files.move(download.toPath(), model.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        }
    }

    suspend fun remove(): Boolean = withContext(Dispatchers.IO) {
        modelAccess.withLock {
            listOfNotNull(legacyModel, downloadedModel).all { it.delete() || !it.exists() }
        }
    }

    suspend fun interpret(transcript: String, categories: List<String>, fallback: CaptureDraft): TransactionProposal? {
        if (transcript.length > 500) return null
        return withTimeoutOrNull(25_000) {
            withContext(Dispatchers.IO) {
                modelAccess.withLock {
                    val model = installedModel() ?: return@withLock null
                    val prompt = transactionPrompt(transcript, categories)
                    val response = generate(model, Backend.GPU(), prompt) ?: generate(model, Backend.CPU(), prompt)
                    response?.let { parseTransactionProposal(it, categories, fallback) }
                }
            }
        }
    }

    private suspend fun generate(model: File, backend: Backend, prompt: String): String? = try {
        Engine(EngineConfig(model.path, backend = backend, maxNumTokens = 1024,
            cacheDir = context.cacheDir.path)).use { engine ->
            engine.initialize()
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            engine.createConversation(ConversationConfig(
                samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
                maxOutputToken = 192,
                thinkingConfig = ThinkingConfig(enableThinking = false),
            )).use { conversation -> conversation.sendMessage(prompt).toString() }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    } catch (_: LinkageError) {
        null
    }

    companion object {
        private const val MODEL_NAME = "gemma-4-E2B-it.litertlm"
        const val MODEL_BYTES = 2_588_147_712L
        private const val MODEL_SHA256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c"
        const val DOWNLOAD_URL = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/" +
            "2e12bfd869b2962984f97a1f2a26807316d534cc/" + MODEL_NAME + "?download=true"
        private val modelAccess = Mutex()
    }
}
