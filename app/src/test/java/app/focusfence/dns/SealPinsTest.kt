package app.focusfence.dns

import app.focusfence.dns.SealPins.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

class SealPinsTest {
    @Test
    fun aKnownDeviceWithAnotherKeyIsRefused() {
        assertEquals(Verdict.NEW, SealPins.check(emptySet(), "d1", "a"))
        val pins = SealPins.add(emptySet(), "d1", "a")
        assertEquals(Verdict.KNOWN, SealPins.check(pins, "d1", "a"))
        assertEquals(Verdict.CHANGED, SealPins.check(pins, "d1", "b"))
        assertEquals("another device is simply new", Verdict.NEW, SealPins.check(pins, "d2", "b"))
    }

    @Test
    fun aDeviceFromBeforePinsTakesItsFirstKey() {
        assertEquals(Verdict.KNOWN, SealPins.check(setOf("d1"), "d1", "a"))
        val pins = SealPins.add(setOf("d1"), "d1", "a")
        assertEquals(setOf("d1:a"), pins)
        assertEquals(Verdict.CHANGED, SealPins.check(pins, "d1", "b"))
    }
}
