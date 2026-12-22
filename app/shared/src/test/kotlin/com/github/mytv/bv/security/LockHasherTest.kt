package com.github.mytv.bv.security

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class LockHasherTest {
    @Test
    fun `hash verifies and keeps what the keypad needs`() {
        val stored = LockHasher.hash("1234")
        assertTrue(LockHasher.isHashed(stored))
        assertFalse("1234" in stored.substringAfterLast(':'))
        assertTrue(LockHasher.verify(stored, "1234"))
        assertFalse(LockHasher.verify(stored, "1235"))
        assertFalse(LockHasher.verify(stored, "12345"))
        assertFalse(LockHasher.verify(stored, ""))
        assertTrue(LockHasher.isNumeric(stored))
        assertEquals(4, LockHasher.lengthOf(stored))
    }

    @Test
    fun `arrow lock is not numeric`() {
        val stored = LockHasher.hash("uuddlr")
        assertFalse(LockHasher.isNumeric(stored))
        assertEquals(6, LockHasher.lengthOf(stored))
        assertTrue(LockHasher.verify(stored, "uuddlr"))
    }

    @Test
    fun `same lock never hashes to the same text`() {
        assertNotEquals(LockHasher.hash("1234"), LockHasher.hash("1234"))
    }

    @Test
    fun `old plain text still works`() {
        assertFalse(LockHasher.isHashed("1234"))
        assertTrue(LockHasher.verify("1234", "1234"))
        assertFalse(LockHasher.verify("1234", "4321"))
        assertTrue(LockHasher.isNumeric("1234"))
        assertEquals(6, LockHasher.lengthOf("uuddlr"))
    }

    @Test
    fun `hash cannot be typed in as the password`() {
        val stored = LockHasher.hash("1234")
        assertFalse(LockHasher.verify(stored, stored))
    }

    @Test
    fun `empty means no lock`() {
        assertEquals("", LockHasher.hash(""))
        assertFalse(LockHasher.verify("", ""))
        assertFalse(LockHasher.isNumeric(""))
    }
}
