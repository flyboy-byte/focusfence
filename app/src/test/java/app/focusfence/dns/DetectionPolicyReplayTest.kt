package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Test

/** Replays synthetic detector outputs through the same policy and verification source selection as ScreenCapture. */
class DetectionPolicyReplayTest {
    @Test
    fun fixtureOutcomesMatchPartnerAlertPolicy() {
        val rows = checkNotNull(javaClass.classLoader?.getResourceAsStream("detection_policy_cases.jsonl"))
            .bufferedReader().use { reader -> reader.readLines() }.filter { it.isNotBlank() }
            .map { checkNotNull(LogJson.decode(it)) }
        val ids = rows.map { it.getValue("id") }
        check(rows.isNotEmpty() && ids.toSet().size == rows.size) { "Fixture IDs must be present and unique" }
        val expected = rows.associate { it.getValue("id") to it.getValue("expected") }
        val actual = rows.associate { it.getValue("id") to replay(it) }
        assertEquals(expected, actual)
    }

    private fun replay(row: Map<String, Any?>): String {
        val pkg = "synthetic.app"
        val id = (row["active_window"] as? Number)?.toInt()
        if (CapturePolicy.window(pkg, active = pkg, id = id, generation = 0) == null) return "UNOBSERVED"

        val risk = (row.getValue("risk") as Number).toDouble()
        val body = BodyCheck.Result(
            BodyCheck.Kind.valueOf(row.getValue("body") as String),
            score = (row["body_score"] as? Number)?.toDouble() ?: 0.0,
        )
        val policy = FlagPolicy()
        fun decide(now: Long) = policy.decide(pkg, body, risk, risk, rawHit = true, now = now)
        if (row["repeat"] == true) assertEquals(FlagPolicy.RECHECK, decide(0))
        val now = FlagPolicy.RECHECK_MS
        val verified = VerifierInput.decidingScore(row["source"] as? String,
            (row["whole"] as? Number)?.toDouble(), (row["crop"] as? Number)?.toDouble())
        return Incident().level(pkg, decide(now), null, now, body.kind, verified).name
    }
}
