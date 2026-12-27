package app.focusfence.dns

/**
 * What one alert line means to a partner, the same answer the report page gives (`report-model.js` `kind` for server
 * alerts): `server/src/test/js/alert-kinds.json` runs through both, so change them together. Only lines the server sent
 * as alerts come here, so one this app doesn't know is worth a look.
 */
enum class AlertKind {
    OFF, SILENT, GOOD, LOOK, INFO;

    companion object {
        private val OFF_RE = Regex("^(Website filter stopped|Website filter is still off|New phone: website filter off|Filter turned off|Filter VPN revoked|Filter failed to start|vpn changed: running → stopped)")
        private val SILENT_RE = Regex("^The phone hasn't checked in")
        private val GOOD_RE = Regex("^(Website filter running again|New phone: website filter on|The phone is checking in again|vpn changed: stopped → running|Strict mode turned on|Strict mode: wait lengthened|Uninstall protection turned on|A new goal was set|A goal was made harder|A goal reached \\d+ (days?|weeks?) in a row)|: (off|Report) → (on|Block)$")
        private val NETWORK_RE = Regex("^Filter problem: (degraded|upstream_down)$")
        private val INFO_RE = Regex("^(Paused blocking|Removed a block rule|Stopped blocking an app|Back from another user|A new partner|A partner added|App updated|Possibly suggestive|A picture the checks|A flagged picture couldn|A risky screen couldn|Screen checks couldn|A screenshot was queued|A queued screenshot|The phone's owner asks|.* (approved:|said no to:)|.* stopped being an accountability partner)")
        /** Lines the report page names as worth a look before it reads the "info" ones. */
        private val LOOK_RE = Regex("blocked screenshots \\(usually|, which gets around the website filter$|→ (off|Report|unavailable)$|\\(less strict\\)$")

        fun of(text: String): AlertKind = when {
            OFF_RE.containsMatchIn(text) -> OFF
            SILENT_RE.containsMatchIn(text) -> SILENT
            GOOD_RE.containsMatchIn(text) -> GOOD
            LOOK_RE.containsMatchIn(text) -> LOOK
            INFO_RE.containsMatchIn(text) || NETWORK_RE.containsMatchIn(text) -> INFO
            else -> LOOK
        }

        fun filterBack(text: String) = text.startsWith(Digest.FILTER_RUNNING) || text.startsWith("vpn changed: stopped → running")
        fun phoneBack(text: String) = text.startsWith("The phone is checking in again")
    }
}
