package app.vitranslator.phone.run

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The files this app keeps for itself, sealed with a key of this phone: a random data key (AES-256-GCM), itself sealed
 * by a key in Android's Keystore that never leaves the phone; a copied file is no use anywhere else. The data key is
 * opened once and kept in memory, so each line opens fast. A sealed thing is the IV (12 bytes) then the GCM text.
 */
object Vault {
    private const val TAG = "Vault"
    private const val ALIAS = "gamefa_v1"
    private const val PREF = "vault_dk"
    @Volatile
    private var dk: SecretKey? = null
    private val rnd = SecureRandom()

    /** false when the phone's key could not be made or opened (the files are then made again from the server) */
    @Volatile
    var broken = false
        private set

    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return g.generateKey()
    }

    /** The data key: opened (or made and kept, sealed) once. */
    @Synchronized
    fun key(ctx: Context): SecretKey? {
        dk?.let { return it }
        val sp = ctx.applicationContext.getSharedPreferences("gamefa", 0)
        return try {
            val outer = keystoreKey()
            val saved = sp.getString(PREF, null)
            val k = if (saved != null) {
                val b = Base64.decode(saved, Base64.NO_WRAP)
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, outer, GCMParameterSpec(128, b, 0, 12))
                SecretKeySpec(c.doFinal(b, 12, b.size - 12), "AES")
            } else {
                val raw = ByteArray(32).also { rnd.nextBytes(it) }
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.ENCRYPT_MODE, outer)
                sp.edit().putString(PREF, Base64.encodeToString(c.iv + c.doFinal(raw), Base64.NO_WRAP)).commit()
                SecretKeySpec(raw, "AES")
            }
            dk = k
            k
        } catch (e: Exception) {
            // (the Keystore's key gone - a restored phone, cleared credentials: a new pair, the old files made again)
            Log.w(TAG, "key", e)
            try {
                KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS)
            } catch (_: Exception) {
            }
            sp.edit().remove(PREF).commit()
            broken = true
            null
        }
    }

    private val enc = ThreadLocal.withInitial { Cipher.getInstance("AES/GCM/NoPadding") }
    private val dec = ThreadLocal.withInitial { Cipher.getInstance("AES/GCM/NoPadding") }

    fun seal(ctx: Context, plain: ByteArray): ByteArray? {
        val k = key(ctx) ?: return null
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val c = enc.get()!!
        c.init(Cipher.ENCRYPT_MODE, k, GCMParameterSpec(128, iv))
        return iv + c.doFinal(plain)
    }

    /** 0.4.93: [seal] written straight to [f] (the nonce, then the sealed bytes: no third copy in memory). */
    fun sealTo(ctx: Context, plain: ByteArray, f: java.io.File): Boolean {
        val k = key(ctx) ?: return false
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val c = enc.get()!!
        c.init(Cipher.ENCRYPT_MODE, k, GCMParameterSpec(128, iv))
        val out = c.doFinal(plain)
        f.outputStream().use { it.write(iv); it.write(out) }
        return true
    }

    fun open(ctx: Context, sealed: ByteArray): ByteArray? {
        if (sealed.size < 29) return null
        val k = key(ctx) ?: return null
        return try {
            val c = dec.get()!!
            c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, sealed, 0, 12))
            c.doFinal(sealed, 12, sealed.size - 12)
        } catch (e: Exception) {
            null
        }
    }

    fun sealText(ctx: Context, s: String): ByteArray? = seal(ctx, s.toByteArray(Charsets.UTF_8))
    fun openText(ctx: Context, b: ByteArray): String? = open(ctx, b)?.toString(Charsets.UTF_8)
}
