package cn.onepersonlab.opl.link.transport

import cn.onepersonlab.opl.link.protocol.RemoteWire
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.time.Instant
import javax.net.ssl.SSLHandshakeException

class GatewayApiTest {
    private val access = "test-gateway-session"
    private val relayGrant = "test-scoped-service-grant"
    private val now = Instant.now()
    private val scope = RemoteWire.base64Url(ByteArray(32) { 1 })
    private val pin = RemoteWire.base64Url(ByteArray(32) { 2 })
    private val id = "00000000-0000-4000-8000-000000000001"

    private fun api(reply: (Request) -> Pair<Int, String>): GatewayApi {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val (status, body) = reply(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("Test")
                .apply { if (status == 307) header("Location", "https://unrelated.invalid/grant") }
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        return GatewayApi(http)
    }

    private fun grantResponse(actor: String = "42", origin: String = "https://link.medopl.com",
                              expiry: String = now.plusSeconds(120).toString(), enabled: Boolean = true) =
        """{"service":"link_relay","enabled":$enabled,"actor_id":"$actor","origin":"$origin","expires_at":"$expiry","grant_token":"$relayGrant"}"""

    @Test fun gatewayLoginChallengeIdentityAndScopedHostDiscoveryUseTheirOwnRecipients() {
        val routes = mutableListOf<String>()
        val client = api { request ->
            routes.add(request.url.encodedPath)
            when (request.url.host) {
                "gateway.medopl.com" -> when (request.url.encodedPath.substringAfter("/auth/")) {
                    "login" -> {
                        assertNull(request.header("Authorization"))
                        200 to """{"code":0,"data":{"requires_2fa":true,"temp_token":"once"}}"""
                    }
                    "login/2fa" -> 200 to """{"code":0,"data":{"access_token":"$access"}}"""
                    "me" -> {
                        assertEquals("Bearer $access", request.header("Authorization"))
                        200 to """{"code":0,"data":{"id":42,"status":"active","role":"user","email":"x@example.test"}}"""
                    }
                    else -> error("Unexpected auth operation")
                }
                "cloud.medopl.com" -> {
                    assertEquals("Bearer $access", request.header("Authorization"))
                    200 to grantResponse()
                }
                "link.medopl.com" -> {
                    assertEquals("Bearer $relayGrant", request.header("Authorization"))
                    200 to """{"accountScope":"$scope","items":[{"deviceId":"$id","identityKey":"$pin","name":"Test Host","platform":"android","online":true}]}"""
                }
                else -> error("Unexpected origin")
            }
        }
        val challenge = client.login("x@example.test", "test password").text("temp_token")
        val accessToken = client.verify(challenge, "123456").text("access_token")
        val profile = client.identity(accessToken)
        val (accountScope, hosts) = client.directory(checkNotNull(client.grant(profile.id, accessToken)))
        assertEquals("42", profile.id)
        assertEquals(scope, accountScope)
        assertEquals(GatewayHost(scope, id, "Test Host", true, pin, "android"), hosts.single())
        assertEquals(listOf("/api/v1/auth/login", "/api/v1/auth/login/2fa", "/api/v1/auth/me",
            "/api/v2/client/service-grant", "/api/v1/link/account/hosts"), routes)
    }

    @Test fun serviceGrantRequiresExactAccountOriginAndFreshExpiry() {
        val invalid = listOf(
            grantResponse(actor = "43"),
            grantResponse(origin = "https://unrelated.invalid"),
            grantResponse(expiry = now.minusSeconds(1).toString()),
            grantResponse(expiry = "malformed timestamp"),
            grantResponse(enabled = false),
            "{}",
            "{",
        )
        for (response in invalid) {
            assertThrows(IOException::class.java) { api { 200 to response }.grant("42", access) }
        }
    }

    @Test fun serviceGrantFallsBackOnTransientFailures() {
        for (status in listOf(404, 408, 429, 500, 503)) {
            assertNull(api { status to "{}" }.grant("42", access))
        }
        assertNull(api { throw IOException("Network unavailable") }.grant("42", access))
    }

    @Test fun serviceGrantRejectsAuthorizationErrorsAndOtherClientFailures() {
        for (status in listOf(400, 401, 403, 422)) {
            val error = assertThrows(GatewayHttpError::class.java) { api { status to "{}" }.grant("42", access) }
            assertEquals(status, error.status)
        }
        assertThrows(SSLHandshakeException::class.java) {
            api { throw SSLHandshakeException("Certificate not trusted") }.grant("42", access)
        }
    }

    @Test fun cloudExceptionAdmitsOnlyExactPostAndRedirectsAreRejected() {
        val url = "https://cloud.medopl.com/api/v2/client/service-grant"
        GatewayApi.checkEndpoint("POST", url)
        assertThrows(IllegalArgumentException::class.java) { GatewayApi.checkEndpoint("GET", url) }
        for (invalid in listOf("$url/", "$url?service=link_relay", "$url#token", url.replace("cloud.", "alt."),
            url.replace("https://", "http://"), url.replace("cloud.", "example@cloud."))) {
            assertThrows(IllegalArgumentException::class.java) { GatewayApi.checkEndpoint("POST", invalid) }
        }
        val redirected = api {
            assertEquals(url, it.url.toString())
            307 to "{}"
        }
        assertEquals(307, assertThrows(GatewayHttpError::class.java) { redirected.grant("42", access) }.status)
    }

    @Test fun oidcPkceAndAccountSummaryAllowExactCloudEndpoints() {
        val req = GatewayApi.beginOidcAuthorization()
        assertTrue(req.authorizeUrl.contains("code_challenge_method=S256"))
        assertTrue(req.authorizeUrl.contains("client_id=opl-link-android"))
        GatewayApi.checkEndpoint("POST", "https://cloud.medopl.com/oauth2/token")
        GatewayApi.checkEndpoint("GET", "https://cloud.medopl.com/oauth2/userinfo")
        GatewayApi.checkEndpoint("GET", "https://cloud.medopl.com/api/v2/client/account-summary")
        assertThrows(IllegalArgumentException::class.java) {
            GatewayApi.checkEndpoint("GET", "https://cloud.medopl.com/oauth2/token")
        }
        val client = api { request ->
            when (request.url.toString()) {
                "https://cloud.medopl.com/api/v2/client/account-summary" ->
                    200 to """{"account":{"actorId":"99","email":"oidc@example.test","name":"Owner"},"origins":{"cloud":"https://cloud.medopl.com","gateway":"https://gateway.medopl.com","link":"https://link.medopl.com","status":"https://status.medopl.com"},"entitlements":{"linkRemote":{"available":true,"enabled":true},"linkRelay":{"available":true,"enabled":true,"turnEnabled":true}}}"""
                "https://cloud.medopl.com/oauth2/userinfo" ->
                    200 to """{"sub":"99","email":"oidc@example.test","name":"Owner"}"""
                else -> error("Unexpected url ${request.url}")
            }
        }
        val (profile, usage) = client.accountSummary("oidc-access-token", isOidc = true)
        assertEquals("oidc@example.test", profile.email)
        assertEquals("Owner", profile.displayName)
        assertEquals("https://link.medopl.com", usage.origins.link)
        assertEquals(true, usage.relayDataEnabled)
    }
}
