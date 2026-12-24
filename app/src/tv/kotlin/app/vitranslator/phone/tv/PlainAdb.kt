package app.vitranslator.phone.tv

import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.PrivateKey
import javax.crypto.Cipher

/**
 * One shell command on the TV's own adb, in adb's oldest way (support #1589, an X.Vision TV, Android's
 * "aosp_almond_dtmb"): that TV's adb doesn't say what it can do ("features="), and the dadb library stops there:
 * "Failed to parse features from connection string". Used only then, with the same key: the TV has allowed it already,
 * or asks once more.
 */
internal object PlainAdb {
    private const val CNXN = 0x4e584e43
    private const val AUTH = 0x48545541
    private const val OPEN = 0x4e45504f
    private const val OKAY = 0x59414b4f
    private const val WRTE = 0x45545257
    private const val CLSE = 0x45534c43

    class Refused : Exception("auth")

    private class Msg(val cmd: Int, val a: Int, val b: Int, val data: ByteArray)

    private fun send(o: OutputStream, cmd: Int, a: Int, b: Int, data: ByteArray = ByteArray(0)) {
        val h = ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        h.putInt(cmd).putInt(a).putInt(b).putInt(data.size).putInt(data.sumOf { it.toInt() and 0xff }).putInt(cmd.inv()).put(data)
        o.write(h.array())
        o.flush()
    }

    private fun read(i: DataInputStream): Msg {
        val h = ByteArray(24).also { i.readFully(it) }
        val b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
        val (cmd, a, c, n) = listOf(b.int, b.int, b.int, b.int)
        require(n in 0..1_048_576) { "adb: $n bytes" }
        return Msg(cmd, a, c, ByteArray(n).also { i.readFully(it) })
    }

    /** adb's token signed as a SHA-1 digest already made (PKCS#1 v1.5). */
    internal fun sign(key: PrivateKey, token: ByteArray): ByteArray {
        val info = byteArrayOf(0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14) + token
        val padded = byteArrayOf(0, 1) + ByteArray(256 - 3 - info.size) { -1 } + byteArrayOf(0) + info
        return Cipher.getInstance("RSA/ECB/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }.doFinal(padded)
    }

    /** What the command said, and its exit code (null: not told). `pub`: adbkey.pub's bytes, ended with a zero. */
    fun shell(host: String, port: Int, key: PrivateKey, pub: ByteArray, command: String, connectMs: Int, waitMs: Int): Pair<String, Int?> {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), connectMs)
            s.soTimeout = waitMs
            val i = DataInputStream(s.getInputStream().buffered())
            val o = s.getOutputStream()
            send(o, CNXN, 0x01000000, 4096, "host::\u0000".toByteArray())
            var tokens = 0
            while (true) {
                val m = read(i)
                if (m.cmd == CNXN) break
                if (m.cmd != AUTH) continue
                // (the first token signed; not known yet: the key itself, and the TV asks its owner; asked again: refused)
                when (tokens++) {
                    0 -> send(o, AUTH, 2, 0, sign(key, m.data))
                    1 -> send(o, AUTH, 3, 0, pub)
                    else -> throw Refused()
                }
            }
            send(o, OPEN, 1, 0, "shell:$command; echo rc=${"$"}?\u0000".toByteArray())
            val out = StringBuilder()
            while (true) {
                val m = read(i)
                if (m.cmd == WRTE) {
                    out.append(String(m.data))
                    send(o, OKAY, 1, m.a)
                } else if (m.cmd == CLSE) {
                    send(o, CLSE, 1, m.a)
                    break
                }
            }
            val said = out.toString()
            val rc = Regex("rc=(\\d+)\\s*$").find(said)
            return said.substring(0, rc?.range?.first ?: said.length).trim() to rc?.groupValues?.get(1)?.toIntOrNull()
        }
    }
}
