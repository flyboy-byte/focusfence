package app.focusfence.server

import app.focusfence.dns.Digest
import app.focusfence.dns.Ecies
import app.focusfence.dns.PhoneMove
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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Plan 28: the same person on a new phone, with the old one in hand and without it. Literal paths and JSON, as the app sends. */
class PhoneMoveTest {
    private var clock = 1_800_000_000_000L
    private val store = Store(Files.createTempDirectory("ff-move").toFile())
    private val notifier = FakeNotifier()
    private val cfg = Config(publicUrl = "https://ff.test", now = { clock })

    private class Phone(val keys: KeyPair, var id: String = "")
    private class Reader(val token: String, val device: String, val keys: KeyPair)

    private fun keys(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private fun spki(k: KeyPair) = Base64.getEncoder().encodeToString(k.public.encoded)
    private fun sign(k: KeyPair, msg: String) = Base64.getEncoder().encodeToString(
        Signature.getInstance("SHA256withECDSA").run { initSign(k.private); update(msg.toByteArray()); sign() })
    private suspend fun HttpResponse.obj(): JsonObject = Json.parseToJsonElement(bodyAsText()).jsonObject
    private fun JsonObject.str(k: String) = getValue(k).jsonPrimitive.content

    private fun run(block: suspend (HttpClient) -> Unit) = testApplication {
        application { module(store, notifier, cfg) }
        block(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.json(path: String, body: String) = post(path) {
        contentType(ContentType.Application.Json); header(app.focusfence.dns.Protocol.HEADER_APP, "3"); setBody(body)
    }
    private suspend fun HttpResponse.ok(): HttpResponse { assertEquals(HttpStatusCode.OK, status, bodyAsText()); return this }

    private suspend fun HttpClient.signed(path: String, p: Phone, action: String, extra: String = "", more: String = "") =
        json(path, """{"deviceId":"${p.id}","t":$clock,"signature":"${sign(p.keys, "$action|${p.id}|$clock|$extra")}"$more}""")

    private suspend fun HttpClient.phone(): Phone = keys().let { k -> Phone(k, json("/v1/enroll", """{"publicKeySpki":"${spki(k)}"}""").ok().obj().str("deviceId")) }
    private suspend fun HttpClient.beat(p: Phone, key: String) = signed("/v1/heartbeat", p, "heartbeat", "0", ""","lastSeq":0,"keyId":"$key"""")

    /** Seals whatever the server asks for. The content doesn't matter here, only that each device has "a key". */
    private suspend fun HttpClient.sync(p: Phone, key: String) {
        for (s in beat(p, key).ok().obj().getValue("seal").jsonArray.map { it.jsonObject })
            signed("/v1/seal", p, "seal", "${s.str("deviceId")}|$key|${Integrity.sha256("x")}", ""","partnerDeviceId":"${s.str("deviceId")}","keyId":"$key","sealed":"x"""").ok()
    }

    private suspend fun HttpClient.partner(p: Phone, name: String, key: String = "k1"): Reader {
        val code = signed("/v1/invites", p, "invite").ok().obj().str("code")
        val k = keys()
        val r = json("/v1/join", """{"code":"$code","name":"$name","kind":"web","publicKeySpki":"${spki(k)}"}""").ok().obj()
        sync(p, key)
        return Reader(r.str("token"), r.str("deviceId"), k)
    }

    private suspend fun HttpClient.result(p: Phone, move: String) =
        json("/v1/move/result", """{"moveId":"$move","t":$clock,"signature":"${sign(p.keys, "move_result|$move|$clock|")}"}""")
    private suspend fun HttpClient.lost(p: Phone) = json("/v1/move/start", """{"publicKeySpki":"${spki(p.keys)}","label":"Pixel 9"}""").ok().obj()
    private suspend fun HttpClient.check(r: Reader, code: String, device: String = r.device) = json("/p/${r.token}/move/check", """{"code":"$code","device":"$device"}""")
    private fun open(r: Reader, sealed: String) = String(Ecies.decrypt(Base64.getUrlDecoder().decode(sealed), r.keys.private, PhoneMove.INFO_PROOF))
    private suspend fun HttpClient.approve(r: Reader, move: String, answer: String) = json("/p/${r.token}/move/approve", """{"moveId":"$move","device":"${r.device}","answer":"$answer"}""")
    private suspend fun HttpClient.approveCode(r: Reader, code: String): JsonObject =
        check(r, code).ok().obj().let { approve(r, it.str("moveId"), open(r, it.str("proof"))).ok().obj() }
    private fun told(p: Phone) = store.device(p.id)!!.alerts.map { it.text }

    private suspend fun HttpClient.alert(p: Phone, cursor: Long, line: String) {
        val fp = Integrity.sha256(app.focusfence.dns.AlertBatch.payload(app.focusfence.dns.AlertBatch.Batch(listOf(line), emptySet(), cursor)))
        signed("/v1/alert-batches", p, "alert_batch", fp, ""","cursor":$cursor,"lines":["$line"],"minor":[]""").ok()
    }

    @Test
    fun theOldPhoneMovesItselfAndEverythingStays() = run { http ->
        val old = http.phone(); val sam = http.partner(old, "Sam")
        http.signed("/v1/reports", old, "report", "x") // refused, only to show the report below is the one that counts
        store.saveReport(old.id, Store.SealedReport(clock, clock - 1000, clock, "blob"), clock)
        http.alert(old, 900, "Strict mode turned off")

        val offer = http.signed("/v1/move/offer", old, "move_offer").ok().obj()
        assertTrue(offer.str("qrUrl").startsWith("https://ff.test/m/"))
        val (server, code) = assertNotNull(PhoneMove.parseLink(offer.str("qrUrl")))
        assertEquals("https://ff.test", server)
        val move = offer.str("moveId")
        val new = Phone(keys()); val list = keys()
        http.json("/v1/move/start", """{"publicKeySpki":"${spki(new.keys)}","listSpki":"${spki(list)}","code":"$code","label":"Pixel 9"}""").ok()
        val st = http.signed("/v1/move/status", old, "move_status", move, ""","moveId":"$move"""").ok().obj()
        assertEquals(listOf("claimed", "Pixel 9", spki(new.keys)), listOf(st.str("state"), st.str("label"), st.str("publicKeySpki")))
        assertEquals("claimed", http.result(new, move).ok().obj().str("state"))

        val confirm = PhoneMove.confirmExtra(move, spki(new.keys), spki(list), "LIST")
        // Signed for another phone's key: refused.
        assertEquals(HttpStatusCode.Unauthorized, http.signed("/v1/move/confirm", old, "move_confirm", confirm,
            ""","moveId":"$move","publicKeySpki":"${spki(keys())}","listSpki":"${spki(list)}","sealed":"LIST"""").status)
        http.signed("/v1/move/confirm", old, "move_confirm", confirm,
            ""","moveId":"$move","publicKeySpki":"${spki(new.keys)}","listSpki":"${spki(list)}","sealed":"LIST"""").ok()

        val done = http.result(new, move).ok().obj()
        assertEquals(listOf("done", old.id, "LIST"), listOf(done.str("state"), done.str("deviceId"), done.str("sealed")))
        new.id = old.id
        assertEquals("Moved to a new phone (Pixel 9)", told(new).last())

        // The old phone is told, in words older apps already act on.
        val refused = http.beat(old, "k1")
        assertEquals(HttpStatusCode.NotFound, refused.status)
        assertEquals("unknown device" to "true", refused.obj().let { it.str("error") to it.str("moved") })
        // Somebody else's signature still gets nothing.
        assertEquals(HttpStatusCode.Unauthorized, http.beat(Phone(keys(), old.id), "k1").status)

        // Same link, same history, and the new phone seals its own key to the same partner.
        http.sync(new, "k2")
        assertEquals("k2", store.device(new.id)!!.partners.single().devices.single().keyId)
        assertTrue("\"blob\"" in http.get("/p/${sam.token}/data").ok().bodyAsText())
        // Its log numbers start low: the alert still arrives.
        http.alert(new, 3, "New phone: website filter off, screen checks off")
        assertTrue(told(new).last().startsWith("New phone"))
    }

    @Test
    fun aPartnerApprovesWhenTheOldPhoneIsGone() = run { http ->
        val old = http.phone(); val sam = http.partner(old, "Sam"); http.partner(old, "Kim")
        clock += 3 * 3_600_000L
        val new = Phone(keys()); val m = http.lost(new)
        val seen = http.check(sam, m.str("code")).ok().obj()
        assertEquals("Pixel 9" to "false", seen.str("label") to seen.str("waits"))
        // The link alone isn't enough.
        assertEquals(HttpStatusCode.Forbidden, http.approve(sam, m.str("moveId"), "guess").status)
        assertEquals("done", http.approve(sam, m.str("moveId"), open(sam, seen.str("proof"))).ok().obj().str("state"))
        assertEquals(old.id, http.result(new, m.str("moveId")).ok().obj().str("deviceId"))
        assertTrue("Sam approved it" in told(old).last())
        assertEquals(2, store.device(old.id)!!.partners.size)
        // Used up.
        assertEquals(HttpStatusCode.NotFound, http.check(sam, m.str("code")).status)
        // Nobody else can ask how it went.
        assertEquals(HttpStatusCode.Unauthorized, http.result(Phone(keys()), m.str("moveId")).status)
    }

    @Test
    fun aDeviceTheOldPhoneNeverTrustedCannotApprove() = run { http ->
        val old = http.phone(); val sam = http.partner(old, "Sam")
        clock += 3 * 3_600_000L
        val k = keys()
        val added = http.json("/p/${sam.token}/devices", """{"kind":"web","label":"x","publicKeySpki":"${spki(k)}"}""").ok().obj().str("deviceId")
        val m = http.lost(Phone(keys()))
        assertEquals(HttpStatusCode.Forbidden, http.check(sam, m.str("code"), added).status)
    }

    @Test
    fun wrongAndExpiredCodesAreRefusedAndTriesAreLimited() = run { http ->
        val old = http.phone(); val sam = http.partner(old, "Sam")
        val m = http.lost(Phone(keys()))
        clock += PhoneMove.CODE_TTL_MS
        assertEquals(HttpStatusCode.NotFound, http.check(sam, m.str("code")).status)
        repeat(9) { assertEquals(HttpStatusCode.NotFound, http.check(sam, "AAAA-AAA$it").status) }
        assertEquals(HttpStatusCode.TooManyRequests, http.check(sam, "AAAA-AAAA").status)
    }

    @Test
    fun aPhoneSeenInTheLastHourGetsAnHourAndCanStopIt() = run { http ->
        val old = http.phone(); val sam = http.partner(old, "Sam")
        val new = Phone(keys()); val m = http.lost(new)
        assertEquals("waiting", http.approveCode(sam, m.str("code")).str("state"))
        assertEquals("waiting", http.result(new, m.str("moveId")).ok().obj().str("state"))
        val hb = http.beat(old, "k1").ok().obj()
        assertEquals("Sam", hb.getValue("move").jsonObject.str("by"))
        assertTrue(hb.getValue("notices").jsonArray.any { "If that isn't you" in it.jsonObject.str("text") })
        http.signed("/v1/move/stop", old, "move_stop", m.str("moveId"), ""","moveId":"${m.str("moveId")}"""").ok()
        clock += 2 * 3_600_000L
        assertEquals("stopped", http.result(new, m.str("moveId")).ok().obj().str("state"))
        assertEquals(spki(old.keys), store.device(old.id)!!.publicKeySpki)
        assertTrue(told(old).last().startsWith("The old phone stopped the move"))

        // Not stopped: it happens once the hour is over, when the new phone asks.
        val again = http.lost(new)
        http.beat(old, "k1").ok()
        http.approveCode(sam, again.str("code"))
        clock += PhoneMove.WAIT_MS - 1
        assertEquals("waiting", http.result(new, again.str("moveId")).ok().obj().str("state"))
        clock += 1
        assertEquals("done", http.result(new, again.str("moveId")).ok().obj().str("state"))
        assertEquals(spki(new.keys), store.device(old.id)!!.publicKeySpki)
    }

    @Test
    fun groupsComeAlongAndTheLostPhoneStopsReading() = run { http ->
        val a = http.phone(); val b = http.phone()
        val code = http.signed("/v1/groups/create", a, "group_create", "G", ""","name":"G","label":"Alex"""").ok().obj().str("code")
        val n = normalizeCode(code)
        http.signed("/v1/groups/join", b, "group_join", n, ""","code":"$n","label":"Sam"""").ok()
        suspend fun key(p: Phone): Pair<String, Reader> {
            val g = http.beat(p, "k").ok().obj().getValue("groupPairs").jsonArray.single().jsonObject
            val k = keys(); val o = g.str("ownerDeviceId"); val pid = g.str("partnerId")
            val d = http.signed("/v1/groups/key", p, "group_key", "$o|$pid|${Integrity.sha256(spki(k))}", ""","ownerDeviceId":"$o","partnerId":"$pid","publicKeySpki":"${spki(k)}"""").ok().obj().str("deviceId")
            return o to Reader(g.str("token"), d, k)
        }
        val (_, aReadsB) = key(a); val (_, bReadsA) = key(b)
        http.sync(a, "k"); http.sync(b, "k")

        clock += 3 * 3_600_000L
        val new = Phone(keys())
        // A group member approves.
        assertEquals("done", http.approveCode(bReadsA, http.lost(new).str("code")).str("state"))
        new.id = a.id
        assertEquals(listOf(a.id, b.id), store.allGroups().single().members.map { it.deviceId })
        assertEquals(HttpStatusCode.NotFound, http.get("/p/${aReadsB.token}/data").status)
        assertTrue(store.device(b.id)!!.rotateKey)
        val (owner, reader) = key(new)
        assertEquals(b.id, owner)
        assertNotEquals(aReadsB.token, reader.token)
        // Sam's own link to Alex still works.
        http.get("/p/${bReadsA.token}/data").ok()
    }

    @Test
    fun aPhoneWithPartnersOfItsOwnIsRefusedAndAnUnfollowedRecordIsReplaced() = run { http ->
        val old = http.phone(); val sam = http.partner(old, "Sam")
        val busy = http.phone(); http.partner(busy, "Kim")
        assertEquals(HttpStatusCode.Conflict, http.json("/v1/move/start", """{"publicKeySpki":"${spki(busy.keys)}"}""").status)
        clock += 3 * 3_600_000L
        val spare = http.phone()
        http.approveCode(sam, http.lost(spare).str("code"))
        assertNull(store.device(spare.id))
        assertNotNull(store.device(old.id))
    }

    @Test
    fun aMoveInterruptedAfterTheKeyChangedFinishesWhenAsked() = run { http ->
        val old = http.phone(); val sam = http.partner(old, "Sam")
        val new = Phone(keys()); val m = http.lost(new)
        http.approveCode(sam, m.str("code"))
        store.replaceKey(old.id, spki(new.keys), "Pixel 9", "Sam", clock)
        assertEquals("done", http.result(new, m.str("moveId")).ok().obj().str("state"))
        assertEquals(1, store.device(old.id)!!.moves)
    }

    @Test
    fun emailsOfANewPhoneAreNotTakenForTheOldPhonesOnes() = run { http ->
        val old = http.phone(); http.partner(old, "Sam")
        store.updateDevice(old.id) { d -> d.partners.single().let { it.email = "sam@example.com"; it.alertLevel = "all" } }
        http.alert(old, 5, "Strict mode turned off")
        clock += 3 * 60_000L
        store.replaceKey(old.id, spki(keys()), "x", "", clock)
        val new = Phone(keys(), old.id)
        store.updateDevice(old.id) { it.publicKeySpki = spki(new.keys) }
        http.alert(new, 5, "Strict mode turned on")
        assertEquals(2, notifier.emails.size)
    }

    @Test
    fun whatTheOldPhoneSaidAboutItsFilterEndsWithTheMove() {
        val off = 1L to Digest.FILTER_STOPPED
        assertEquals(1L, Digest.filterOffSince(listOf(off)))
        assertNull(Digest.filterOffSince(listOf(off, 2L to PhoneMove.movedLine("Pixel", ""))))
        assertEquals(3L, Digest.filterOffSince(listOf(off, 2L to PhoneMove.movedLine("Pixel", ""), 3L to PhoneMove.arrivedLine(false, true))))
        assertFalse(PhoneMove.arrivedLine(true, true).startsWith(PhoneMove.ARRIVED_OFF))
    }

    @Test
    fun theListSurvivesTheTripAndBadRowsAreDropped() {
        val f = PhoneMove.Followed("https://ff.test", "t".repeat(32), "Sam \"x\"", "p1", "d1", "")
        val back = PhoneMove.decode(PhoneMove.encode(PhoneMove.Handover(listOf(f, f.copy(server = "http://evil")), setOf("a:b"))) + "\nnonsense")
        assertEquals(listOf(f), back.followed)
        assertEquals(setOf("a:b"), back.pins)
        // Twenty reports and more keys than fit still go through a proxy's 16 KB limit, reports first.
        val full = PhoneMove.encode(PhoneMove.Handover(List(20) { f.copy(partnerId = java.util.UUID.randomUUID().toString(), oldDeviceId = java.util.UUID.randomUUID().toString()) },
            List(200) { "${java.util.UUID.randomUUID()}:${"h".repeat(43)}" }.toSet()))
        val sealed = Base64.getUrlEncoder().encodeToString(Ecies.encrypt(full.toByteArray(), keys().public, PhoneMove.INFO_LIST))
        assertTrue(sealed.length <= PhoneMove.MAX_SEALED, "${sealed.length}")
        assertEquals(20, PhoneMove.decode(full).followed.size)
        assertEquals(4, PhoneMove.digits("m", "a", "b").length)
    }
}
