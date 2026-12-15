package app.focusfence

import app.focusfence.dns.Connections
import org.junit.Assert.assertEquals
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

    private val code = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.associate { it.name to it.readText() }

    /** The Connections screen's rows are the page's rows, in the same order and by the same name, with the same hosts. */
    @Test fun theScreenAndThePageHaveTheSameRows() {
        val rows = File("../docs/network.md").readLines().filter { it.startsWith("| ") && !it.startsWith("| Connection |") }
            .map { it.trim('|', ' ').split(" | ") }
        val strings = File("src/main/res/values/strings.xml").readText()
        val titles = Connections.Kind.values().map { k ->
            Regex("""<string name="conn_${k.name.lowercase()}">(.*?)</string>""").find(strings)!!.groupValues[1]
        }
        assertEquals(titles, rows.map { it[0] })
        for ((k, row) in Connections.Kind.values().zip(rows)) for (h in k.hosts) assertTrue("$k: the page's row lacks $h", "`$h`" in row[1])
    }

    @Test fun everyHostInTheCodeBelongsToARow() {
        val known = Connections.Kind.values().flatMap { it.hosts }.toSet()
        val hosts = code.values.flatMap { f -> Regex("""https://([A-Za-z0-9.-]+)""").findAll(f).map { it.groupValues[1] } }.toSet() - skip
        assertEquals(emptySet<String>(), hosts - known)
    }

    /** A file that opens a connection records it, so "Last" on the screen can't miss one. */
    @Test fun everyConnectionIsRecorded() {
        val opens = Regex("""openConnection\(|DatagramSocket\(\)|\.loadUrl\(|getAllByName\(FilterCheck""")
        for ((name, text) in code) {
            val n = opens.findAll(text.replace("?: url.openConnection()", "")).count()
            assertEquals("$name opens $n connections", n, Regex("""ConnectionLog\.mark\(""").findAll(text).count())
        }
    }

    @Test fun noPlainHttpAddresses() {
        val plain = File("src/main/java").walkTopDown().filter { it.extension == "kt" }
            .filter { Regex("""["']http://(?!schemas)""").containsMatchIn(it.readText()) }.map { it.name }.toList()
        assertTrue("plain http in $plain", plain.isEmpty())
    }
}
