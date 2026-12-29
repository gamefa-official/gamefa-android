package app.vitranslator.phone.ui

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** The games asked for (owner 2026-12-29): the server's list as the tab reads it, and a name that is whole in the address */
class WishTest {
    @Test
    fun theServersList() {
        val s = Wish.read(JSONObject("""{"ok":true,"max":5,"said":"x","mine":[{"id":"gta5","name":"Grand Theft Auto V","have":false},{"id":"re4","name":"Resident Evil 4","have":true}]}"""))!!
        assertEquals(listOf("gta5", "re4"), s.mine.map { it.id })
        assertEquals(listOf(false, true), s.mine.map { it.have })
        assertEquals("x" to "", s.said to s.error)
        assertEquals(null, Wish.read(JSONObject("""{"error":"key"}""")))
        assertEquals(null, Wish.read(null))
    }

    @Test
    fun theAddress() {
        assertEquals("/wish?p=android&key=k", Wish.ask("k"))
        assertEquals("/wish?p=android&key=k&add=a%26b%3D%D8%AC+5%2B", Wish.ask("k", add = "a&b=\u062C 5+"))
        assertEquals("/wish?p=android&key=k&del=gta5", Wish.ask("k", del = "gta5"))
    }
}
