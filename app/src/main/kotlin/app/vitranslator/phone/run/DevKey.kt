package app.vitranslator.phone.run

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.io.DataInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/**
 * gamefa 0.4.91: this phone's own key for gtr's /pack (gtr 0.36.0): made once in the phone's secure hardware, never
 * leaving it, and registered with gtr's /device with its attestation chain; /pack&dev=<id> then comes for this key only.
 */
object DevKey {
    private const val TAG = "DevKey"
    private const val ALIAS = "gamefa-dev"
    private const val CHUNK = 1 shl 20

    private fun sp(ctx: Context) = ctx.getSharedPreferences("gamefa", 0)

    /** "&dev=<id>" for /pack, registered first when needed; "" when this phone has none (gtr then answers as before). */
    fun param(ctx: Context, token: String): String = ensure(ctx, token)?.let { "&dev=$it" } ?: ""

    /** gamefa 0.4.91 (the map): this phone's registered id, registered first when needed; null when it has none. */
    fun id(ctx: Context, token: String): String? = ensure(ctx, token)

    @Volatile private var mapRetryAt = 0L

    /**
     * 0.6.9 (support #1131: «این دستگاه برای نقشه ثبت نشد» after closing and opening again): the map asks for a phone
     * that failed to register at once (at most once a minute), not only after the 6 hours a sync waits.
     */
    fun idNow(ctx: Context, token: String): String? {
        ensure(ctx, token)?.let { return it }
        val now = System.currentTimeMillis()
        if (now - mapRetryAt < 60 * 1000L) return null
        mapRetryAt = now
        retryNow(ctx)
        return ensure(ctx, token)
    }

    /** Why there is no id, as an HTTP-like code for the map's page: 422 this phone can't, 421 too many devices, 0 the internet. */
    fun mapCode(): Int = when {
        problem == "phone" -> 422
        problem == "HTTP 429" -> 421
        problem == "HTTP 403" -> 403
        problem.startsWith("HTTP") -> 409
        else -> 0
    }

    /** gamefa 0.4.91 (the map): a key gtr wrapped for this phone's own key (RSA-OAEP, as the pack's), opened. */
    fun unwrap(wrapped: ByteArray): ByteArray {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val priv = ks.getKey(ALIAS, null) as PrivateKey
        val rsa = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
        rsa.init(Cipher.DECRYPT_MODE, priv, OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT))
        return rsa.doFinal(wrapped)
    }

    /** 0.6.5: why this phone could not be registered, for the player and the support report: "" none, "phone" its own secure
     * hardware could not do it (it never will), else the server's answer or the network's fault */
    @Volatile var problem = ""

    /** 0.6.26 (owner 2026-12-19, a Samsung A70 whose offline pack never came): the last registration in detail for the
     *  support report: when, the server's answer and its reason (422 why: software, revoked, root, boot...), the chain's
     *  length, or the phone's own error */
    @Volatile var detail = ""

    private fun said(what: String) {
        detail = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US).format(java.util.Date()) + " " + what
    }

    /** 0.5.12: the player asked for the pack again: a failed registration is tried again now */
    fun retryNow(ctx: Context) {
        sp(ctx).edit().remove("dev_fail_at").apply()
    }

    /** gtr no longer knows this id (409): registered again next time */
    fun forget(ctx: Context) {
        sp(ctx).edit().remove("dev_id").apply()
    }

    @Synchronized
    private fun ensure(ctx: Context, token: String): String? {
        val p = sp(ctx)
        p.getString("dev_id", null)?.takeIf { it.isNotEmpty() }?.let { return it }
        // (refused or failed: tried again later, not at every sync; 0.5.12: a timeout or a server error after 10 minutes,
        // a refusal after 6 hours (was a day for both: a slow server evening left phones with no pack for a day))
        if (System.currentTimeMillis() - p.getLong("dev_fail_at", 0) < p.getLong("dev_fail_wait", 10 * 60 * 1000L)) return null
        return try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (!ks.containsAlias(ALIAS)) {
                val g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore")
                g.initialize(
                    KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_DECRYPT)
                        .setKeySize(2048)
                        .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA1)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
                        .setAttestationChallenge("gamefa".toByteArray())
                        .build()
                )
                g.generateKeyPair()
            }
            val chain = ks.getCertificateChain(ALIAS)?.map { Base64.encodeToString(it.encoded, Base64.NO_WRAP) }.orEmpty()
            val body = org.json.JSONObject().put("key", token).put("platform", "android").put("chain", org.json.JSONArray(chain))
            val c = java.net.URL(app.vitranslator.phone.Gtr.url + "/device").openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 15000
                c.readTimeout = 20000
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                if (c.responseCode == 200) {
                    val id = org.json.JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optString("id")
                    if (id.isNotEmpty()) {
                        problem = ""
                        said("registered, chain ${chain.size}")
                        p.edit().putString("dev_id", id).remove("dev_fail_at").apply()
                        return id
                    }
                }
                Log.w(TAG, "device: HTTP ${c.responseCode}")
                val why = try {
                    org.json.JSONObject((c.errorStream ?: c.inputStream).bufferedReader().use { it.readText() }).optString("why")
                } catch (_: Exception) { "" }
                said("HTTP ${c.responseCode}" + (if (why.isNotEmpty()) " why=$why" else "") + ", chain ${chain.size}, Android ${android.os.Build.VERSION.SDK_INT}")
                problem = if (c.responseCode == 422) "phone" else "HTTP ${c.responseCode}"
                val wait = if (c.responseCode >= 500) 10 * 60 * 1000L else 6 * 3600 * 1000L
                p.edit().putLong("dev_fail_at", System.currentTimeMillis()).putLong("dev_fail_wait", wait).apply()
                null
            } finally {
                c.disconnect()
            }
        } catch (e: Exception) {
            Log.w(TAG, "device", e)
            said("error " + e.javaClass.simpleName + ": " + (e.message ?: "").take(160))
            problem = if (e is java.security.GeneralSecurityException || e is java.security.ProviderException) "phone" else e.javaClass.simpleName
            p.edit().putLong("dev_fail_at", System.currentTimeMillis()).putLong("dev_fail_wait", 10 * 60 * 1000L).apply()
            null
        }
    }

    /** The answer's body as the app always read it: opened here when it came for this phone's key. */
    fun body(c: HttpURLConnection): InputStream {
        if (c.getHeaderField("X-Pack-Enc") != "1") return c.inputStream
        val wrapped = Base64.decode(c.getHeaderField("X-Pack-Key") ?: "", Base64.DEFAULT)
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val priv = ks.getKey(ALIAS, null) as PrivateKey
        val rsa = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
        rsa.init(Cipher.DECRYPT_MODE, priv, OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT))
        val key = SecretKeySpec(rsa.doFinal(wrapped), "AES")
        val plain = Opened(c.inputStream, key)
        return if (c.getHeaderField("X-Pack-Gz") == "1") java.util.zip.GZIPInputStream(plain, 64 * 1024) else plain
    }

    /** "GFP1", an 8-byte nonce start, then pieces of 1 MB (+16), each AES-GCM with the nonce start and its number. */
    private class Opened(src: InputStream, private val key: SecretKeySpec) : InputStream() {
        private val inp = DataInputStream(java.io.BufferedInputStream(src, 256 * 1024))
        private val pre = ByteArray(8)
        private var buf = ByteArray(0)
        private var pos = 0
        private var n = 0
        private var done = false

        init {
            val magic = ByteArray(4)
            inp.readFully(magic)
            if (String(magic) != "GFP1") throw java.io.IOException("not a pack")
            inp.readFully(pre)
        }

        private fun next(): Boolean {
            if (done) return false
            val piece = ByteArray(CHUNK + 16)
            var got = 0
            while (got < piece.size) {
                val r = inp.read(piece, got, piece.size - got)
                if (r < 0) break
                got += r
            }
            if (got == 0) {
                done = true
                return false
            }
            if (got < piece.size) done = true
            val nonce = pre + java.nio.ByteBuffer.allocate(4).putInt(n++).array()
            val gcm = Cipher.getInstance("AES/GCM/NoPadding")
            gcm.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce))
            gcm.updateAAD("gfp1".toByteArray())
            buf = gcm.doFinal(piece, 0, got)
            pos = 0
            return true
        }

        override fun read(): Int {
            while (pos >= buf.size) if (!next()) return -1
            return buf[pos++].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (pos >= buf.size) if (!next()) return -1
            val k = minOf(len, buf.size - pos)
            System.arraycopy(buf, pos, b, off, k)
            pos += k
            return k
        }

        override fun close() = inp.close()
    }
}
