package app.focusfence.gallery

import android.content.Context
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Every permission in the built app, libraries' included, has a row in docs/audit.md, and the page has no others. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PermissionsPageTest {
    @Test fun everyPermissionHasARow() {
        val c: Context = RuntimeEnvironment.getApplication()
        val asked = c.packageManager.getPackageInfo(c.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
            .map { it.substringAfterLast('.') }.toSet()
        assertTrue("read no permissions", asked.size > 5)
        val table = File("../docs/audit.md").readText().substringAfter("## Permissions").substringBefore("## Promises")
        val rows = table.lines().filter { it.startsWith("| `") }
            .flatMap { Regex("`([A-Z_]+)`").findAll(it.split("|")[1]).map { m -> m.groupValues[1] } }.toSet()
        assertEquals(asked, rows)
    }
}
