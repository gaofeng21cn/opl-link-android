package cn.onepersonlab.opl.link.transport

import android.content.Context
import cn.onepersonlab.opl.link.protocol.*
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

internal class LinkRtcEndpoint private constructor(val origin: HttpUrl) {
    val connectUrl = origin.newBuilder().addPathSegments("ws/v1/connect").build()

    companion object {
        val production = LinkRtcEndpoint(OriginPolicy.RELAY_ORIGIN.toHttpUrl())

        fun debugLoopback(port: Int, enabled: Boolean): LinkRtcEndpoint {
            val policy = OriginPolicy(debugBuild = BuildConfig.DEBUG, enableLoopbackHttp = enabled)
            return LinkRtcEndpoint(policy.origin("http://127.0.0.1:$port").toString().toHttpUrl())
        }

        /** Instrumentation-only rewrite after the test fixture authenticates its TLS certificate. */
        fun fixtureTls(port: Int): LinkRtcEndpoint {
            require(BuildConfig.DEBUG && port in 1..65535)
            val origin = HttpUrl.Builder().scheme("https").host("link.medopl.com").port(port).build()
            return LinkRtcEndpoint(origin)
        }
    }
}

internal enum class LinkRouteAttempt(val preferences: List<String>) {
    DIRECT(listOf("lan", "p2p", "relay")),
    TURN(listOf("turn", "relay")),
    RELAY(listOf("relay"));

    /** A managed Relay can disable RTC. Each selected alternative opens its own connection. */
    fun negotiate(ack: JsonValue): List<String> {
        val supported = ack["capabilities"]?.items()?.mapNotNull { it.string }.orEmpty()
        require("transport.relay" in supported)
        val available = preferences.filter { "transport.$it" in supported }
        if (this != RELAY && (ack["webrtcEnabled"]?.boolean == false || available == listOf("relay")))
            throw LinkRtcUnavailable()
        return available
    }
}

internal class LinkRtcUnavailable : IOException("当前 WebRTC 路径不可用")

internal class RelayNotEntitledException : IOException("直连或 P2P 未能建立，当前账号未开通云端中转（Relay/TURN），请联系管理员开通。")

internal object LinkRtcRoutes {
    fun connect(context: Context, client: OkHttpClient, host: PairedHost,
                endpoint: LinkRtcEndpoint = LinkRtcEndpoint.production): LinkRelay {
        for (attempt in LinkRouteAttempt.entries) {
            val connection = LinkRelay(client, host, endpoint, attempt, context.applicationContext, triedDirect = attempt != LinkRouteAttempt.DIRECT)
            try {
                connection.connect()
                return connection
            } catch (error: LinkRtcUnavailable) {
                connection.close()
                if (attempt == LinkRouteAttempt.RELAY) throw error
            } catch (error: Exception) {
                connection.close()
                throw error
            }
        }
        throw IOException("与设备的连接未建立")
    }

    fun iceServers(client: OkHttpClient, host: PairedHost, endpoint: LinkRtcEndpoint, connectionId: String): List<RtcIceServer> {
        val url = endpoint.origin.newBuilder().addPathSegments("api/v1/turn/credentials")
            .addQueryParameter("connection_id", connectionId).build()
        val request = Request.Builder().url(url).header("X-OPL-Account", host.scope)
            .header("Authorization", "Bearer " + host.access).build()
        val call = client.newCall(request)
        call.timeout().timeout(8, TimeUnit.SECONDS)
        return try {
            call.execute().use { response ->
                if (response.code == 401) throw HostError(401)
                if (response.code == 403) throw IllegalStateException("设备授权已失效，请重新连接")
                if (response.code in 300..399) throw IllegalStateException("连接服务重定向已拒绝")
                if (response.code != 200) return emptyList()
                val source = requireNotNull(response.body).source()
                require(!source.request(65537))
                val rows = RemoteWire.decode(source.readByteArray(), 65536)["iceServers"]?.items().orEmpty()
                require(rows.size <= 32)
                rows.map(RtcIceServer::decode)
            }
        } catch (error: HostError) {
            throw error
        } catch (_: IOException) {
            // Host-only candidates are still usable on the local network.
            emptyList()
        }
    }
}
