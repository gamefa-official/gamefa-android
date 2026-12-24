package app.vitranslator.phone.tv

import android.content.Context
import android.provider.Settings
import android.util.Base64
import dadb.AdbKeyPair
import dadb.Dadb
import java.io.File
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec

/**
 * Gamefa TV 1.0.10 (owner 2026-12-05, F121: a TV with no page for "Display over other apps" asked for a
 * computer and adb): the app allows itself. With the TV's own "USB debugging" on, it connects to the TV's
 * adb on 127.0.0.1:5555, the TV asks "Allow debugging?" once (OK with the remote), and the app runs the same
 * `appops set` a computer would. The permission stays after debugging is switched off again.
 * (A TV that only has Android 11's "Wireless debugging", with a pairing code and a random port, isn't
 * reached this way: there the computer, or Play inside the app.)
 */
object SelfAdb {
    enum class Result { OK, OFF, REFUSED, DENIED, FAILED }

    /** "USB debugging" on (on most TVs it also opens adb on the network, port 5555). */
    fun on(c: Context): Boolean = try {
        Settings.Global.getInt(c.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
    } catch (e: Exception) {
        false
    }

    /** "Developer options" opened already (the 7 presses on Build). */
    fun devOptions(c: Context): Boolean = try {
        Settings.Global.getInt(c.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
    } catch (e: Exception) {
        false
    }

    fun command(pkg: String) = "appops set $pkg SYSTEM_ALERT_WINDOW allow"

    /**
     * 1.0.14 (crash reports of 2026-12-15, an Android 7 TV, support #1152 #1253 #1314): dadb makes and reads its key with
     * java.util.Base64, which only Android 8 and newer have: the app closed at «اجازه دادن». The same key, in the same
     * two files, made and read here with Android's own Base64.
     */
    private fun key(priv: File, pub: File): AdbKeyPair {
        if (!priv.exists() || !pub.exists() || pub.length() == 0L) {
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair()
            priv.writeText(pem("BEGIN") + "\n" + Base64.encodeToString(pair.private.encoded, Base64.DEFAULT).trim() + "\n" + pem("END"))
            pub.writeText(Base64.encodeToString(adbPublic(pair.public as RSAPublicKey), Base64.NO_WRAP) + " unknown@unknown")
        }
        return AdbKeyPair(secret(priv), ended(pub))
    }

    /** the first and the last line of a key's file (made on this TV, for this TV; none is in the code) */
    private fun pem(edge: String) = "-----$edge PRIVATE KEY-----"

    private fun secret(priv: File): PrivateKey {
        val der = priv.readText().lines().filter { !it.startsWith("-----") }.joinToString("")
        return KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(Base64.decode(der, Base64.DEFAULT)))
    }

    private fun ended(pub: File): ByteArray = pub.readBytes().let { it.copyOf(it.size + 1) }

    /** Android's RSAPublicKey struct: words, -1/n[0] mod 2^32, n, 2^4096 mod n (little endian words), exponent. */
    internal fun adbPublic(k: RSAPublicKey): ByteArray {
        val r32 = BigInteger.ZERO.setBit(32)
        val n = k.modulus
        val b = ByteBuffer.allocate(4 + 4 + 256 + 256 + 4).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(64).putInt(n.mod(r32).modInverse(r32).negate().toInt())
        for (x in listOf(n, BigInteger.ZERO.setBit(4096).mod(n))) for (i in 0 until 64) b.putInt(x.shiftRight(32 * i).toInt())
        return b.putInt(k.publicExponent.toInt()).array()
    }

    /** Blocking (a thread): up to a minute, while the TV waits for OK on its "Allow debugging?". */
    fun grant(c: Context): Pair<Result, String> {
        if (!on(c)) return Result.OFF to ""
        val dir = File(c.filesDir, "adb").apply { mkdirs() }
        val priv = File(dir, "adbkey")
        val pub = File(dir, "adbkey.pub")
        return try {
            val key = key(priv, pub)
            val (said, code) = try {
                Dadb.create("127.0.0.1", 5555, key, 4000, 60000).use { adb -> adb.shell(command(c.packageName)).let { it.allOutput to it.exitCode as Int? } }
            } catch (e: Exception) {
                // (#1589: a TV whose adb doesn't list its features: dadb can't talk to it)
                if (e.message?.contains("features") != true) throw e
                PlainAdb.shell("127.0.0.1", 5555, secret(priv), ended(pub), command(c.packageName), 4000, 60000)
            }
            if (Settings.canDrawOverlays(c) || code == 0) Result.OK to ""
            else Result.FAILED to said.trim().take(200)
        } catch (e: ConnectException) {
            Result.REFUSED to ""
        } catch (e: SocketTimeoutException) {
            Result.DENIED to ""
        } catch (e: LinkageError) {
            Result.FAILED to (e.message ?: "").take(200)
        } catch (e: PlainAdb.Refused) {
            Result.DENIED to ""
        } catch (e: Exception) {
            val m = (e.message ?: e.javaClass.simpleName).take(200)
            // (the TV closed the connection: "Allow" was refused, or the key not accepted)
            if (e.javaClass.simpleName.contains("Auth") || m.contains("auth", true)) Result.DENIED to m
            else if (e.cause is ConnectException) Result.REFUSED to ""
            // (dadb wraps it: no OK pressed on "Allow debugging?" within the minute)
            else if (e.cause is SocketTimeoutException) Result.DENIED to ""
            else Result.FAILED to m
        }
    }
}
