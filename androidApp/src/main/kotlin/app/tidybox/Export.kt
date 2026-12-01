package app.tidybox

import app.tidybox.db.TidyBoxDb
import app.tidybox.engine.CategoryReason
import app.tidybox.engine.RulePack
import app.tidybox.engine.TxType
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The backup story (design §3, §7): an encrypted file the user keeps wherever they like.
 * Bank transactions are re-derived from any retained SMS. Voice and manual transactions
 * are backed up as reviewed fields, and merchant corrections are included in either case.
 *
 * Format: magic "TDB1" || salt(16) || iv(12) || AES-256-GCM(PBKDF2-HMAC-SHA256(passphrase, salt, 200k) , json)
 */
private const val MAGIC = "TDB1"
private const val ITER = 200_000

private fun key(passphrase: CharArray, salt: ByteArray) = SecretKeySpec(
    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(passphrase, salt, ITER, 256)).encoded, "AES",
)

/** Pure: plaintext → sealed blob. Random salt and IV each call. */
fun seal(plain: ByteArray, passphrase: CharArray): ByteArray {
    val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(passphrase, salt)) }
    return MAGIC.toByteArray() + salt + cipher.iv + cipher.doFinal(plain)
}

/** Pure: sealed blob → plaintext. Throws on wrong passphrase, tamper, or wrong magic. */
fun open(blob: ByteArray, passphrase: CharArray): ByteArray {
    require(blob.size > 32 && String(blob, 0, 4) == MAGIC) { "not a Tidy Box export" }
    val salt = blob.copyOfRange(4, 20)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(passphrase, salt), GCMParameterSpec(128, blob, 20, 12)) }
    return cipher.doFinal(blob, 32, blob.size - 32)
}

fun exportEncrypted(db: TidyBoxDb, passphrase: CharArray, includeRawMessages: Boolean): ByteArray {
    val q = db.tidyBoxQueries
    val json = db.transactionWithResult {
        JSONObject().apply {
            put("version", 2)
            put("messages", JSONArray().apply {
                if (includeRawMessages) {
                    q.allMessages().executeAsList().filter { it.body.isNotEmpty() }
                        .forEach { put(JSONObject().put("s", it.sender).put("b", it.body).put("t", it.received_at)) }
                }
            })
            put("rules", JSONArray().apply {
                q.rules().executeAsList().forEach { put(JSONObject().put("k", it.merchant_key).put("c", it.category)) }
            })
            put("captures", JSONArray().apply {
                q.savedCaptures().executeAsList().forEach {
                    put(JSONObject()
                        .put("id", it.hash.removePrefix("capture:")).put("source", it.capture_source)
                        .put("time", it.received_at).put("type", it.type).put("amount", it.amount)
                        .put("currency", it.currency).put("merchant", it.merchant).put("payment", it.payment_method)
                        .put("categoryOverride", it.category.takeIf { _ -> it.category_reason == CategoryReason.OVERRIDE.name }))
                }
            })
        }.toString().toByteArray()
    }
    return seal(json, passphrase)
}

internal data class BackupImport(val messages: Int, val corrections: Int, val captures: Int)

/**
 * Restore a sealed file. A backup is untrusted input like any other — it may be older than the
 * user's current allowlist, or not theirs at all — so every message goes through [storeMessage]'s
 * allowlist guard and messages from senders they no longer allow are dropped, not restored.
 *
 * Throws on wrong passphrase or corrupt file.
 */
internal fun importEncrypted(db: TidyBoxDb, allowed: Set<String>, pack: RulePack, keepRaw: Boolean, blob: ByteArray, passphrase: CharArray): BackupImport {
    val json = JSONObject(open(blob, passphrase).decodeToString())
    val q = db.tidyBoxQueries
    val version = json.getInt("version")
    require(version in 1..2) { "unsupported Tidy Box export version" }
    val msgs = json.getJSONArray("messages")
    val rules = json.getJSONArray("rules")
    val captures = if (version == 2) json.getJSONArray("captures") else JSONArray()
    var stored = 0
    var captured = 0
    db.transaction {
        for (i in 0 until msgs.length()) msgs.getJSONObject(i).let {
            val body = it.getString("b")
            if (body.isNotEmpty() && storeMessage(db, allowed, it.getString("s"), body, it.getLong("t"))) stored++
        }
        for (i in 0 until rules.length()) rules.getJSONObject(i).let { q.upsertRule(it.getString("k"), it.getString("c")) }
        for (i in 0 until captures.length()) {
            val saved = captures.getJSONObject(i)
            val capture = CapturedTransaction(
                TxType.valueOf(saved.getString("type")), saved.getDouble("amount"), saved.getString("currency"),
                saved.optString("merchant").ifEmpty { null },
                saved.optString("payment").takeIf(String::isNotEmpty)?.let(PaymentMethod::valueOf),
            )
            if (storeCapture(db, pack, capture, CaptureSource.valueOf(saved.getString("source")),
                    saved.getLong("time"), UUID.fromString(saved.getString("id")),
                    saved.optString("categoryOverride").ifEmpty { null })) captured++
        }
        parsePending(db, pack, keepRaw)
        // Imported rules also apply to transactions already on this device.
        for (i in 0 until rules.length()) rules.getJSONObject(i).let { q.applyRule(it.getString("c"), it.getString("k")) }
    }
    return BackupImport(stored, rules.length(), captured)
}
