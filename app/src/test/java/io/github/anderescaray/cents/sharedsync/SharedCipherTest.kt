package io.github.anderescaray.cents.sharedsync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SharedCipherTest {
    private val old = newSecret()
    private val now = newSecret()

    @Test
    fun `a record opens with its ring, and says nothing about itself`() {
        val cipher = SharedCipher("space", listOf(old))
        val (tag, sealed) = cipher.encrypt("expense/1", "Dinner 100")
        assertEquals("expense/1" to "Dinner 100", cipher.decrypt(tag, sealed))
        assertFalse("expense" in tag || "Dinner" in sealed)
        assertEquals(tag, SharedCipher("space", listOf(old, now)).tag("expense/1"))
        assertEquals("expense/1" to "Dinner 100", SharedCipher("space", listOf(old, now)).decrypt(tag, sealed))
    }

    @Test
    fun `another space, another record or a changed byte opens nothing`() {
        val cipher = SharedCipher("space", listOf(old))
        val (tag, sealed) = cipher.encrypt("expense/1", "Dinner")
        assertThrows(Exception::class.java) { SharedCipher("other", listOf(old)).decrypt(tag, sealed) }
        assertThrows(Exception::class.java) { cipher.decrypt(cipher.tag("expense/2"), sealed) }
        assertThrows(Exception::class.java) { SharedCipher("space", listOf(now)).decrypt(tag, sealed) }
        val broken = sealed.dropLast(2) + if (sealed.endsWith("AA")) "BB" else "AA"
        assertThrows(Exception::class.java) { cipher.decrypt(tag, broken) }
    }

    @Test
    fun `only the phone it is for opens a sealed copy, and only for its purpose`() {
        val mine = MemorySecrets()
        val key = mine.device().public
        val sealed = sealFor(key, "view/a/b", "secret".toByteArray())
        assertArrayEquals("secret".toByteArray(), mine.openMine("view/a/b", sealed))
        assertThrows(Exception::class.java) { mine.openMine("view/a/c", sealed) }
        assertThrows(Exception::class.java) { MemorySecrets().openMine("view/a/b", sealed) }
        assertNotEquals(sealed, sealFor(key, "view/a/b", "secret".toByteArray()))
    }
}
