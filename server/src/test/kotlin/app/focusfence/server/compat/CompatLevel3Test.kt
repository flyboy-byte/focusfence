package app.focusfence.server.compat

import app.focusfence.server.Config
import app.focusfence.server.FakeNotifier
import app.focusfence.server.Store
import app.focusfence.server.module
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals

class CompatLevel3Test {
    @Test
    fun orderedBatchesSurviveARepeatedRequestWithoutMergingDifferentIncidents() = testApplication {
        val dir = Files.createTempDirectory("ff-compat3").toFile()
        val store = Store(dir)
        val clock = 1_800_000_000_000L
        val key = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val id = store.createDevice(Base64.getEncoder().encodeToString(key.public.encoded), clock).id
        application { module(store, FakeNotifier(), Config("https://ff.test", now = { clock })) }

        suspend fun upload(cursor: Int, signedCursor: Int = cursor, text: String = "Filter turned off", minor: String = "") =
            client.post("/v1/alert-batches") {
                contentType(ContentType.Application.Json)
                header("X-FF-Protocol", "3")
                val fingerprint = Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest("$signedCursor||${text.length}:$text".toByteArray())
                )
                val signature = Base64.getEncoder().encodeToString(Signature.getInstance("SHA256withECDSA").run {
                    initSign(key.private)
                    update("alert_batch|$id|$clock|$fingerprint".toByteArray())
                    sign()
                })
                setBody("""{"deviceId":"$id","t":$clock,"cursor":$cursor,"lines":["$text"],"minor":[$minor],"signature":"$signature"}""")
            }

        val first = upload(12)
        assertEquals(HttpStatusCode.OK, first.status)
        assertEquals("3", first.headers["X-FF-Server-Protocol"])
        assertEquals(HttpStatusCode.OK, upload(12).status)
        assertEquals(listOf(1L), Store(dir).device(id)!!.alerts.map { it.seq })
        assertEquals(HttpStatusCode.Unauthorized, upload(13, signedCursor = 12).status)
        assertEquals(HttpStatusCode.Unauthorized, upload(12, minor = "0").status)
        assertEquals(HttpStatusCode.Conflict, upload(12, text = "Different change").status)
        assertEquals(HttpStatusCode.OK, upload(13).status)
        assertEquals(HttpStatusCode.OK, upload(12).status)
        assertEquals(listOf(1L, 2L), Store(dir).device(id)!!.alerts.map { it.seq })
    }
}
