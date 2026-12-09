package app.focusfence.dns

import app.focusfence.dns.SetupStatus.Piece
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupStatusTest {
    private fun rows(
        filter: Boolean = true, checks: Boolean = true, strict: Boolean = true, admin: Boolean = true,
        partner: Boolean = true, ads: Boolean = true, lockdown: String = "off",
    ) = SetupStatus.rows(filter, checks, strict, admin, partner, ads, lockdown)

    @Test fun theOrderIsTheOrderOfSettingUp() {
        assertEquals(
            listOf(Piece.FILTER, Piece.SCREEN_CHECKS, Piece.STRICT, Piece.UNINSTALL, Piece.PARTNER, Piece.ADS, Piece.LOCKDOWN),
            rows().map { it.piece },
        )
    }

    @Test fun everythingOnCountsAll() {
        val r = rows()
        assertEquals(7, SetupStatus.onCount(r))
        assertTrue(SetupStatus.allOn(r))
        assertTrue(SetupStatus.off(r).isEmpty())
    }

    @Test fun offPiecesAreListedInOrder() {
        val r = rows(strict = false, partner = false, ads = false)
        assertEquals(listOf(Piece.STRICT, Piece.PARTNER, Piece.ADS), SetupStatus.off(r).map { it.piece })
        assertEquals(4, SetupStatus.onCount(r))
        assertFalse(SetupStatus.allOn(r))
    }

    @Test fun blockConnectionsWithoutVpnIsGoodWhenItIsOff() {
        for (s in listOf("off", "on", "unknown")) assertTrue(s, rows(lockdown = s).last().on)
        val bad = rows(lockdown = "lockdown")
        assertFalse(bad.last().on)
        assertEquals(6, SetupStatus.onCount(bad))
    }
}
