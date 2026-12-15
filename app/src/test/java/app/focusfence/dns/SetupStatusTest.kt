package app.focusfence.dns

import app.focusfence.dns.SetupStatus.Headline
import app.focusfence.dns.SetupStatus.Piece
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupStatusTest {
    private fun rows(
        filter: Boolean = true, checks: Boolean = true, wanted: Boolean = checks, strict: Boolean = true, admin: Boolean = true,
        partner: Boolean = true, ads: Boolean = true, lockdown: String = "off",
    ) = SetupStatus.rows(filter, checks, wanted, strict, admin, partner, ads, lockdown)

    private fun extrasOff() = rows(checks = false, strict = false, admin = false, partner = false, ads = false)

    @Test fun theFilterAloneIsProtected() {
        assertEquals(Headline.PROTECTED, SetupStatus.headline(extrasOff(), false))
        assertTrue(SetupStatus.extras(extrasOff()).none { it.problem })
        assertEquals(listOf(Piece.FILTER), SetupStatus.main(extrasOff()).map { it.piece })
    }

    @Test fun extrasComeInTheOrderOfSettingUp() = assertEquals(
        listOf(Piece.SCREEN_CHECKS, Piece.STRICT, Piece.UNINSTALL, Piece.PARTNER, Piece.ADS), SetupStatus.extras(rows()).map { it.piece })

    @Test fun neverProtectedWhenItIsOffOrFailing() {
        assertEquals(Headline.OFF, SetupStatus.headline(rows(filter = false), false))
        assertEquals(Headline.FIX, SetupStatus.headline(rows(), true))
    }

    @Test fun checksThatWereChosenButCannotRunAreAProblem() {
        val r = rows(checks = false, wanted = true)
        assertEquals(Headline.FIX, SetupStatus.headline(r, false))
        assertEquals(listOf(Piece.FILTER, Piece.SCREEN_CHECKS), SetupStatus.main(r).map { it.piece })
        assertTrue(SetupStatus.extras(r).none { it.piece == Piece.SCREEN_CHECKS })
    }

    @Test fun blockConnectionsWithoutVpnShowsOnlyWhenItIsAProblem() {
        for (s in listOf("off", "on", "unknown")) assertTrue(s, (SetupStatus.main(rows(lockdown = s)) + SetupStatus.extras(rows(lockdown = s))).none { it.piece == Piece.LOCKDOWN })
        assertEquals(Piece.LOCKDOWN, SetupStatus.main(rows(lockdown = "lockdown")).last().piece)
    }
}
