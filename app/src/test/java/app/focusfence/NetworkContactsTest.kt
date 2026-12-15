package app.focusfence

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** docs/network.md promises to name every host the app can contact; this keeps it true. */
class NetworkContactsTest {
    private val skip = setOf("server", "example.com", "ff.example.com") // placeholders in examples and hints, not hosts

    @Test fun everyHostInTheCodeIsNamedInTheNetworkPage() {
        val doc = File("../docs/network.md").readText()
        val hosts = File("src/main/java").walkTopDown().filter { it.extension == "kt" }
            .flatMap { f -> Regex("""https://([A-Za-z0-9.-]+)""").findAll(f.readText()).map { it.groupValues[1] } }
            .filter { it !in skip }.toSet()
        assertTrue("found no hosts, is the path right?", hosts.size >= 5)
        val missing = hosts.filter { it !in doc }
        assertTrue("docs/network.md doesn't name: $missing", missing.isEmpty())
    }

    @Test fun noPlainHttpAddresses() {
        val plain = File("src/main/java").walkTopDown().filter { it.extension == "kt" }
            .filter { Regex("""["']http://(?!schemas)""").containsMatchIn(it.readText()) }.map { it.name }.toList()
        assertTrue("plain http in $plain", plain.isEmpty())
    }
}
