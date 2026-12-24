package app.vitranslator.phone.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.math.BigInteger
import kotlin.concurrent.thread

/** Support #1589: a TV whose adb says "device::ro.product.name=aosp_almond_dtmb;…" with no "features=". */
class PlainAdbTest {
    private val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair()
    private val token = ByteArray(20) { (it * 7).toByte() }

    /** A TV's adb: `known`: the key is allowed already; `allows`: its owner presses OK. */
    private fun tv(known: Boolean, allows: Boolean, answer: String, run: (Int) -> Unit): List<String> {
        val seen = mutableListOf<String>()
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val t = thread {
                runCatching {
                    server.accept().use { s ->
                        val i = DataInputStream(s.getInputStream())
                        fun put(cmd: String, a: Int, b: Int, d: ByteArray) {
                            val c = ByteBuffer.wrap(cmd.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).int
                            val h = ByteBuffer.allocate(24 + d.size).order(ByteOrder.LITTLE_ENDIAN)
                            h.putInt(c).putInt(a).putInt(b).putInt(d.size).putInt(d.sumOf { it.toInt() and 0xff }).putInt(c.inv()).put(d)
                            s.getOutputStream().write(h.array())
                        }
                        val hello = "device::ro.product.name=aosp_almond_dtmb;ro.product.model=TV;".toByteArray()
                        while (true) {
                            val h = ByteBuffer.wrap(ByteArray(24).also { i.readFully(it) }).order(ByteOrder.LITTLE_ENDIAN)
                            val cmd = String(h.array(), 0, 4)
                            h.position(4)
                            val a = h.int; h.int
                            val d = ByteArray(h.int).also { i.readFully(it) }
                            assertEquals(d.sumOf { it.toInt() and 0xff }, h.int)
                            when (cmd) {
                                "CNXN" -> put("AUTH", 1, 0, token)
                                "AUTH" -> if (a == 2) {
                                    // (as adb checks it: the token under the key's signature)
                                    val k = pair.public as RSAPublicKey
                                    val open = BigInteger(1, d).modPow(k.publicExponent, k.modulus).toByteArray()
                                    seen += if (open.takeLast(20) == token.toList() && open.size == 255 && open[0].toInt() == 1) "signed" else "bad signature"
                                    if (known) put("CNXN", 0x01000000, 4096, hello) else put("AUTH", 1, 0, token)
                                } else {
                                    seen += "key ${String(d).trimEnd('\u0000')}"
                                    if (allows) put("CNXN", 0x01000000, 4096, hello) else put("AUTH", 1, 0, token)
                                }
                                "OPEN" -> {
                                    seen += String(d).trimEnd('\u0000')
                                    put("OKAY", 9, 1, ByteArray(0))
                                    for (p in answer.chunked(5)) put("WRTE", 9, 1, p.toByteArray())
                                    put("CLSE", 9, 1, ByteArray(0))
                                }
                                "CLSE" -> return@use
                            }
                        }
                    }
                }.onFailure { seen += "server: $it" }
            }
            run(server.localPort)
            t.join(3000)
        }
        return seen
    }

    private fun ask(port: Int) = PlainAdb.shell("127.0.0.1", port, pair.private, "KEY me@tv\u0000".toByteArray(), "appops set x SYSTEM_ALERT_WINDOW allow", 2000, 3000)

    @Test
    fun a_tv_that_allowed_the_app_before() {
        var got: Pair<String, Int?>? = null
        val seen = tv(known = true, allows = true, answer = "\r\nrc=0\r\n") { got = ask(it) }
        assertEquals(listOf("signed", "shell:appops set x SYSTEM_ALERT_WINDOW allow; echo rc=\$?"), seen)
        assertEquals("" to 0, got)
    }

    @Test
    fun a_tv_that_asks_its_owner_and_a_command_that_fails() {
        var got: Pair<String, Int?>? = null
        val seen = tv(known = false, allows = true, answer = "Error: no such op\nrc=1\n") { got = ask(it) }
        assertEquals(listOf("signed", "key KEY me@tv"), seen.take(2))
        assertEquals("Error: no such op" to 1, got)
    }

    @Test
    fun refused() {
        val seen = tv(known = false, allows = false, answer = "") { p -> assertThrows(PlainAdb.Refused::class.java) { ask(p) } }
        assertTrue(seen.toString(), seen.take(2) == listOf("signed", "key KEY me@tv"))
    }
}
