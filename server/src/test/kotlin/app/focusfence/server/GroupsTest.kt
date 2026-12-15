package app.focusfence.server

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.nio.file.Files
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Plan 14: groups are partner pairs made both ways; these check the pairs, not just the group record. */
class GroupsTest {

    private val json = Json { ignoreUnknownKeys = true }
    private var clock = 1_800_000_000_000L
    private val store = Store(Files.createTempDirectory("ff-groups").toFile())
    private val cfg = Config(publicUrl = "https://ff.test", now = { clock })

    private class Phone(val keys: KeyPair, val id: String)

    private fun newKeys(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private fun spki(k: KeyPair) = Base64.getEncoder().encodeToString(k.public.encoded)
    private fun sign(k: KeyPair, msg: String): String = Base64.getEncoder().encodeToString(
        Signature.getInstance("SHA256withECDSA").run { initSign(k.private); update(msg.toByteArray()); sign() })

    private fun run(config: Config = cfg, block: suspend (HttpClient) -> Unit) = testApplication {
        application { module(store, FakeNotifier(), config) }
        block(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.postJson(path: String, body: String, headers: Map<String, String> = emptyMap()): HttpResponse = post(path) {
        contentType(ContentType.Application.Json)
        header(app.focusfence.dns.Protocol.HEADER_APP, "2")
        headers.forEach { (k, v) -> header(k, v) }
        setBody(body)
    }

    private suspend fun HttpClient.phone(headers: Map<String, String> = emptyMap()): Phone {
        val k = newKeys()
        val r = postJson("/v1/enroll", """{"publicKeySpki":"${spki(k)}"}""", headers)
        assertEquals(HttpStatusCode.OK, r.status, r.bodyAsText())
        return Phone(k, json.decodeFromString(EnrollResponse.serializer(), r.bodyAsText()).deviceId)
    }

    /** A signed group call: [extra] is what the server signs over for [action]. */
    private suspend fun HttpClient.group(path: String, p: Phone, action: String, extra: String, fields: JsonObject = JsonObject(emptyMap())): HttpResponse {
        val body = buildJsonObject {
            put("deviceId", p.id); put("t", clock); put("signature", sign(p.keys, "$action|${p.id}|$clock|$extra"))
            fields.forEach { (k, v) -> put(k, v) }
        }
        return postJson(path, body.toString())
    }

    private suspend fun HttpClient.create(p: Phone, name: String = "Tuesday group", me: String = "Alex"): GroupCodeResponse {
        val r = group("/v1/groups/create", p, "group_create", name, buildJsonObject { put("name", name); put("label", me) })
        assertEquals(HttpStatusCode.OK, r.status, r.bodyAsText())
        return json.decodeFromString(GroupCodeResponse.serializer(), r.bodyAsText())
    }

    private suspend fun HttpClient.join(p: Phone, code: String, me: String): HttpResponse =
        group("/v1/groups/join", p, "group_join", normalizeCode(code), buildJsonObject { put("code", code); put("label", me) })

    private suspend fun HttpClient.leave(p: Phone, gid: String) = group("/v1/groups/leave", p, "group_leave", gid, buildJsonObject { put("groupId", gid) })

    private suspend fun HttpClient.heartbeat(p: Phone, keyId: String = "k1"): HeartbeatResponse {
        val r = postJson("/v1/heartbeat", """{"deviceId":"${p.id}","t":$clock,"lastSeq":0,"signature":"${sign(p.keys, "heartbeat|${p.id}|$clock|0")}","keyId":"$keyId"}""")
        assertEquals(HttpStatusCode.OK, r.status)
        return json.decodeFromString(HeartbeatResponse.serializer(), r.bodyAsText())
    }

    private fun partners(p: Phone) = store.device(p.id)!!.partners

    @Test
    fun joiningPairsEveryoneBothWaysAndKeysTravelAsForAnyPartner() = run { http ->
        val alex = http.phone(); val sam = http.phone(); val jo = http.phone()
        val g = http.create(alex)
        val look = http.postJson("/v1/codes/lookup", """{"code":"${g.code}"}""")
        assertEquals(LookupResponse("group", "Tuesday group", listOf("Alex")), json.decodeFromString(LookupResponse.serializer(), look.bodyAsText()))
        assertEquals(HttpStatusCode.OK, http.join(sam, g.code, "Sam").status)
        // Typed without the dash, in lower case: the same code.
        assertEquals(HttpStatusCode.OK, http.join(jo, g.code.replace("-", "").lowercase(), "Jo").status)
        // Three people: each phone has the other two as partners, made by the group, alerts "important" by default.
        for (p in listOf(alex, sam, jo)) {
            assertEquals(2, partners(p).size)
            assertTrue(partners(p).all { it.groupIds == listOf(g.groupId) && !it.chosen && it.alertLevel == "important" })
        }
        assertEquals(setOf("Sam", "Jo"), partners(alex).map { it.name }.toSet())
        assertTrue(store.device(alex.id)!!.ownerNotices.any { it.text == "Sam joined Tuesday group." && it.kind == "group_joined" })

        // Sam's phone hears it may read Alex's and Jo's reports, and sends a key for Alex's.
        val pairs = http.heartbeat(sam).groupPairs
        assertEquals(setOf("Alex", "Jo"), pairs.map { it.name }.toSet())
        val toAlex = pairs.first { it.name == "Alex" }
        val samKey = newKeys()
        val k = http.group("/v1/groups/key", sam, "group_key", "${toAlex.ownerDeviceId}|${toAlex.partnerId}|${Integrity.sha256(spki(samKey))}",
            buildJsonObject { put("ownerDeviceId", toAlex.ownerDeviceId); put("partnerId", toAlex.partnerId); put("publicKeySpki", spki(samKey)) })
        assertEquals(HttpStatusCode.OK, k.status, k.bodyAsText())
        assertEquals(listOf("Jo"), http.heartbeat(sam).groupPairs.map { it.name })
        // Jo can't add a key to the pair that is Sam's.
        val stolen = http.group("/v1/groups/key", jo, "group_key", "${toAlex.ownerDeviceId}|${toAlex.partnerId}|${Integrity.sha256(spki(samKey))}",
            buildJsonObject { put("ownerDeviceId", toAlex.ownerDeviceId); put("partnerId", toAlex.partnerId); put("publicKeySpki", spki(samKey)) })
        assertEquals(HttpStatusCode.NotFound, stolen.status)
        // Alex's phone is asked to seal to it, worded with the group.
        val seal = http.heartbeat(alex).seal.single()
        assertEquals("Sam", seal.name); assertEquals("Tuesday group", seal.groupName); assertTrue(seal.firstDevice)

        // A group pair isn't removed one-sidedly: leaving the group is how.
        val unlink = http.postJson("/v1/partners/unlink", """{"deviceId":"${alex.id}","t":$clock,"partnerId":"${seal.partnerId}","signature":"${sign(alex.keys, "unlink|${alex.id}|$clock|${seal.partnerId}")}"}""")
        assertEquals(HttpStatusCode.Conflict, unlink.status)

        // The list: Alex sees both, with the link each report is read at.
        val list = json.decodeFromString(GroupsResponse.serializer(), http.group("/v1/groups/list", sam, "groups", "").bodyAsText()).groups.single()
        assertEquals(listOf("Alex", "Sam", "Jo"), list.members.map { it.name })
        assertEquals(toAlex.token, list.members.first { it.name == "Alex" }.theirToken)

        // Jo leaves: Alex and Sam stop seeing Jo and Jo them, and both of theirs start new keys. Both are told.
        assertEquals(HttpStatusCode.OK, http.leave(jo, g.groupId).status)
        assertEquals(listOf("Sam"), partners(alex).map { it.name })
        assertEquals(emptyList(), partners(jo))
        assertTrue(store.device(alex.id)!!.rotateKey && store.device(sam.id)!!.rotateKey)
        assertTrue(store.device(sam.id)!!.ownerNotices.any { it.text == "Jo left Tuesday group." })
    }

    @Test
    fun twoGroupsMakeOnePairKeptUntilBothAreLeft() = run { http ->
        val a = http.phone(); val b = http.phone()
        val g1 = http.create(a, "One"); val g2 = http.create(a, "Two")
        http.join(b, g1.code, "B"); http.join(b, g2.code, "B")
        assertEquals(1, partners(a).size)
        assertEquals(setOf(g1.groupId, g2.groupId), partners(a).single().groupIds.toSet())
        http.leave(b, g1.groupId)
        assertEquals(1, partners(a).size)
        assertEquals(false, store.device(a.id)!!.rotateKey)
        http.leave(b, g2.groupId)
        assertEquals(0, partners(a).size)
        assertTrue(store.device(a.id)!!.rotateKey)
        // The last member leaving deletes the group.
        http.leave(a, g1.groupId)
        assertEquals(null, store.group(g1.groupId))
    }

    @Test
    fun aGroupHoldsSixAndThenItsCodeStops() = run { http ->
        val first = http.phone()
        val g = http.create(first)
        // Six phones on one Wi-Fi, as at a meeting: each enrolls with the group code.
        repeat(5) { assertEquals(HttpStatusCode.OK, http.join(http.phone(mapOf("X-FF-Group" to g.code)), g.code, "M$it").status) }
        assertEquals(HttpStatusCode.NotFound, http.join(http.phone(mapOf("X-FF-Group" to g.code)), g.code, "Late").status)
        assertEquals(6, store.group(g.groupId)!!.members.size)
        assertEquals(5, partners(first).size)
        // Already in it, or a seventh: refused.
        assertEquals(HttpStatusCode.Conflict, http.group("/v1/groups/code", first, "group_code", g.groupId, buildJsonObject { put("groupId", g.groupId) }).status)
    }

    @Test
    fun aGroupCodeEnrollsAPhoneAndItsQrPageOpensTheApp() = run(Config(publicUrl = "https://ff.test", enrollToken = "boot", now = { clock })) { http ->
        val alex = http.phone(mapOf("X-FF-Enroll" to "boot"))
        val g = http.create(alex)
        val sam = http.phone(mapOf("X-FF-Group" to g.code))
        assertEquals(HttpStatusCode.OK, http.join(sam, g.code, "Sam").status)
        val page = http.get("/c/${normalizeCode(g.code)}").bodyAsText()
        assertTrue(page.contains("Join Tuesday group") && page.contains("intent://join?") && page.contains("Alex, Sam"))
        clock += Groups.CODE_TTL_MS + 1
        assertEquals(HttpStatusCode.NotFound, http.join(http.phone(mapOf("X-FF-Enroll" to "boot")), g.code, "Late").status)
    }

    private suspend fun HttpClient.rename(p: Phone, name: String): HttpResponse =
        postJson("/v1/name", buildJsonObject { put("deviceId", p.id); put("t", clock); put("name", name); put("signature", sign(p.keys, "name|${p.id}|$clock|$name")) }.toString())

    private suspend fun HttpClient.renameGroup(p: Phone, gid: String, name: String): HttpResponse =
        group("/v1/groups/rename", p, "group_rename", "$gid|$name", buildJsonObject { put("groupId", gid); put("name", name) })

    @Test
    fun renamingYourselfReachesPartnerEntriesAndGroupMembers() = run { http ->
        val alex = http.phone(); val sam = http.phone()
        val g = http.create(alex)
        assertEquals(HttpStatusCode.OK, http.join(sam, g.code, "Sam").status)
        assertEquals(HttpStatusCode.OK, http.rename(sam, "  Samuel\u0007 ").status)
        assertEquals("Samuel", store.device(sam.id)!!.ownerName)
        assertEquals(listOf("Samuel"), partners(alex).map { it.name }, "the entry on Alex's phone for Sam's phone")
        val list = json.decodeFromString(GroupsResponse.serializer(), http.group("/v1/groups/list", alex, "groups", "").bodyAsText()).groups.single()
        assertEquals(listOf("Alex", "Samuel"), list.members.map { it.name })
        // Empty names are refused, and a bad signature is too.
        assertEquals(HttpStatusCode.BadRequest, http.rename(sam, "   ").status)
        val forged = http.postJson("/v1/name", """{"deviceId":"${sam.id}","t":$clock,"name":"Eve","signature":"${sign(alex.keys, "name|${sam.id}|$clock|Eve")}"}""")
        assertEquals(HttpStatusCode.Unauthorized, forged.status)
        assertEquals("Samuel", store.device(sam.id)!!.ownerName)
    }

    @Test
    fun aVeryLongNameIsCutAndRenamesAreLimitedPerDay() = run { http ->
        val alex = http.phone()
        assertEquals(HttpStatusCode.OK, http.rename(alex, "x".repeat(200)).status)
        assertEquals(40, store.device(alex.id)!!.ownerName.length)
        repeat(9) { assertEquals(HttpStatusCode.OK, http.rename(alex, "Name $it").status) }
        assertEquals(HttpStatusCode.TooManyRequests, http.rename(alex, "One more").status)
        clock += 25 * 3_600_000L
        assertEquals(HttpStatusCode.OK, http.rename(alex, "Tomorrow").status)
    }

    @Test
    fun anyMemberCanRenameTheGroupAndTheOthersAreTold() = run { http ->
        val alex = http.phone(); val sam = http.phone(); val outsider = http.phone()
        val g = http.create(alex)
        assertEquals(HttpStatusCode.OK, http.join(sam, g.code, "Sam").status)
        assertEquals(HttpStatusCode.OK, http.renameGroup(sam, g.groupId, "Wednesday group").status)
        assertEquals("Wednesday group", store.group(g.groupId)!!.name)
        assertTrue(store.device(alex.id)!!.ownerNotices.any { it.text == "Sam renamed Tuesday group to Wednesday group." && it.kind == "group_renamed" })
        assertTrue(store.device(sam.id)!!.ownerNotices.none { it.kind == "group_renamed" }, "the one who renamed isn't told")
        assertEquals(HttpStatusCode.NotFound, http.renameGroup(outsider, g.groupId, "Mine now").status)
        assertEquals(HttpStatusCode.BadRequest, http.renameGroup(alex, g.groupId, "   ").status)
        assertEquals("Wednesday group", store.group(g.groupId)!!.name)
    }

    /** The operator deletes a phone: it never leaves its groups itself, so its links must stop here. */
    @Test
    fun aDeletedPhoneStopsReadingItsGroup() = run { http ->
        val alex = http.phone(); val sam = http.phone(); val jo = http.phone()
        val g = http.create(alex)
        http.join(sam, g.code, "Sam"); http.join(jo, g.code, "Jo")
        val token = partners(alex).first { it.memberDeviceId == sam.id }.token
        assertEquals(HttpStatusCode.OK, http.get("/p/$token/data").status)
        assertEquals(0, store.dropOrphanPairs(clock), "a whole group is left alone")

        val file = store.dir.resolve("groups/${g.groupId}.json"); val good = file.readText()
        file.writeText("damaged")
        assertEquals(0, store.dropOrphanPairs(clock), "a damaged group file ends nothing")
        file.writeText(good)

        assertTrue(store.deleteDevice(sam.id))
        assertEquals(2, store.dropOrphanPairs(clock))
        assertEquals(HttpStatusCode.NotFound, http.get("/p/$token/data").status)
        for (p in listOf(alex, jo)) {
            assertEquals(1, partners(p).size, "the others still see each other")
            val beat = http.heartbeat(p, keyId = "")
            assertTrue(beat.rotateKey)
            assertTrue(beat.notices.any { it.kind == "group_left" && it.text.startsWith("Sam's phone was removed") })
        }
    }
}
