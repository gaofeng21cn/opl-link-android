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
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        return GatewayApi(http)
    }

    private fun grantResponse(actor: String = "42", origin: String = "https://link.medopl.com",
                              expiry: Instant = now.plusSeconds(120)) =
        """{"service":"link_relay","enabled":true,"actor_id":"$actor","origin":"$origin","expires_at":"$expiry","grant_token":"$relayGrant"}"""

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
                    200 to """{"accountScope":"$scope","items":[{"deviceId":"$id","identityKey":"$pin","name":"Test Host","online":true}]}"""
                }
                else -> error("Unexpected origin")
            }
        }
        val challenge = client.login("x@example.test", "test password").text("temp_token")
        val accessToken = client.verify(challenge, "123456").text("access_token")
        val profile = client.identity(accessToken)
        val (accountScope, hosts) = client.directory(client.grant(profile.id, accessToken))
        assertEquals("42", profile.id)
        assertEquals(scope, accountScope)
        assertEquals(GatewayHost(scope, id, "Test Host", true, pin), hosts.single())
        assertEquals(listOf("/api/v1/auth/login", "/api/v1/auth/login/2fa", "/api/v1/auth/me",
            "/api/v2/client/service-grant", "/api/v1/link/account/hosts"), routes)
    }

    @Test fun serviceGrantRequiresExactAccountOriginAndFreshExpiry() {
        for (response in listOf(grantResponse(actor = "43"), grantResponse(origin = "https://unrelated.invalid"),
            grantResponse(expiry = now.minusSeconds(1)))) {
            assertThrows(IOException::class.java) { api { 200 to response }.grant("42", access) }
        }
        val missing = api { 404 to """{"error":"unknown_service"}""" }
        assertThrows(GatewayHttpError::class.java) { missing.grant("42", access) }
    }

    @Test fun cloudExceptionAdmitsOnlyExactPostAndRedirectsAreRejected() {
        val url = "https://cloud.medopl.com/api/v2/client/service-grant"
        GatewayApi.checkEndpoint("POST", url)
        assertThrows(IllegalArgumentException::class.java) { GatewayApi.checkEndpoint("GET", url) }
        for (invalid in listOf("$url/", "$url?service=link_relay", "$url#token", url.replace("cloud.", "alt."),
            url.replace("https://", "http://"), url.replace("cloud.", "example@cloud."))) {
            assertThrows(IllegalArgumentException::class.java) { GatewayApi.checkEndpoint("POST", invalid) }
        }
        val redirected = api { 307 to "{}" }
        assertEquals(307, assertThrows(GatewayHttpError::class.java) { redirected.grant("42", access) }.status)
    }
}
