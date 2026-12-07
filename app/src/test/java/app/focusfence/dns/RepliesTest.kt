package app.focusfence.dns

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepliesTest {
    @Test fun aboutIsAnAlertTimeAGoalIdOrNothing() {
        assertTrue(Replies.aboutOk("")); assertTrue(Replies.aboutOk("alert:1765100000000")); assertTrue(Replies.aboutOk("goal:ab12-cd34"))
        assertFalse(Replies.aboutOk("goal:")); assertFalse(Replies.aboutOk("alert:x")); assertFalse(Replies.aboutOk("goal:<script>"))
        assertEquals("ab12", Replies.goalId("goal:ab12")); assertEquals(5L, Replies.alertT("alert:5")); assertNull(Replies.goalId("alert:5"))
    }

    @Test fun theNoticeLineHasNameAndReplyOnly() {
        assertEquals("Sam: Proud of you", Replies.line("Sam", Replies.Kind.PROUD))
        assertEquals("A partner: Cheering you on", Replies.line("", Replies.Kind.CHEER))
        assertNull(Replies.Kind.fromKey("nonsense"))
    }

    @Test fun aNoteOpensOnlyAsAReplyOfThatPhone() {
        val key = ReportSeal.newKey()
        val sealed = ReportSeal.sealReply(key, "Made-up note".toByteArray(), "dev1")
        assertTrue(Replies.sealedOk(sealed))
        assertArrayEquals("Made-up note".toByteArray(), ReportSeal.openReply(key, sealed, "dev1"))
        assertNull(ReportSeal.openReply(key, sealed, "dev2"))
        assertNull("not a report slice", ReportSeal.open(key, sealed, "dev1"))
        assertFalse(Replies.sealedOk("a".repeat(Replies.SEALED_MAX + 1)))
        assertFalse(Replies.sealedOk("not base64!"))
    }
}
