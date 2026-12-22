package app.focusfence.monitor

import android.app.Application
import android.content.Intent
import android.os.Looper
import app.focusfence.data.EventLog
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Android's broadcasts reach the log, once each. The rule itself is `UserSwitchTest`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UserSwitchWatchTest {
    @Test
    fun broadcastsAreLoggedOnceEach() {
        val app = RuntimeEnvironment.getApplication()
        EventLog.init(app)
        UserSwitchWatch.start(app)
        EventLog.prefs().edit().putLong("user_away_since", 0L).commit()
        EventLog.flushBlocking()
        val before = states()
        for (action in listOf(Intent.ACTION_USER_BACKGROUND, Intent.ACTION_USER_BACKGROUND, Intent.ACTION_USER_FOREGROUND, Intent.ACTION_USER_FOREGROUND)) {
            app.sendBroadcast(Intent(action))
            shadowOf(Looper.getMainLooper()).idle()
        }
        EventLog.flushBlocking()
        assertEquals(listOf("switched_away", "switched_back"), states().drop(before.size))
    }

    private fun states(): List<String> = File(EventLog.dir(), "activity.jsonl").takeIf { it.exists() }?.readLines().orEmpty()
        .filter { "\"comp\":\"user\"" in it }.map { Regex("\"state\":\"(\\w+)\"").find(it)!!.groupValues[1] }
}
