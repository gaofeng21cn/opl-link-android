package cn.onepersonlab.opl.link.protocol

import org.bouncycastle.util.IPAddress
import java.util.UUID

class RtcIceServer private constructor(
    val urls: List<String>,
    val username: String?,
    val credential: String?,
) {
    fun forAttempt(turn: Boolean): RtcIceServer? {
        val filtered = urls.filter { (it.substringBefore(':') in TURN) == turn }
        return if (filtered.isEmpty()) null
        else RtcIceServer(filtered, username.takeIf { turn }, credential.takeIf { turn })
    }

    companion object {
        private val TURN = setOf("turn", "turns")
        private val SCHEMES = TURN + setOf("stun", "stuns")

        fun decode(value: JsonValue): RtcIceServer {
            val urls = when (val field = value["urls"]) {
                is JsonValue.StringValue -> listOf(field.value)
                is JsonValue.Array -> field.values.map {
                    it.string ?: throw WireException("Invalid ICE server URL")
                }
                else -> throw WireException("Missing ICE server URLs")
            }
            wireCheck(urls.size in 1..16)
            for (url in urls) {
                wireCheck(url.toByteArray(Charsets.UTF_8).size <= 2048)
                val uri = parseUri(url)
                wireCheck(uri.scheme in SCHEMES && uri.rawSchemeSpecificPart.isNotEmpty() && uri.rawFragment == null)
            }
            return RtcIceServer(urls, nullableString(value["username"]), nullableString(value["credential"]))
        }

        private fun nullableString(value: JsonValue?): String? = when (value) {
            null, JsonValue.Null -> null
            is JsonValue.StringValue -> value.value
            else -> throw WireException("Invalid ICE credential field")
        }
    }
}

enum class TransportPath { lan, p2p, turn, relay }
enum class IceCandidateType { host, srflx, prflx, relay }
enum class IcePairState { succeeded }

data class RtcSelectedPath(
    val transport: TransportPath,
    val localType: IceCandidateType,
    val remoteType: IceCandidateType,
    val state: IcePairState,
) {
    companion object {
        /** Only enum values leave the report reducer. */
        fun inspect(entries: List<JsonValue>): RtcSelectedPath? {
            val byId = entries.mapNotNull { entry -> entry["id"]?.string?.let { it to entry } }.toMap()
            val selected = entries.asSequence()
                .filter { it["type"]?.string == "transport" }
                .mapNotNull { it["selectedCandidatePairId"]?.string?.let(byId::get) }
            val nominated = entries.asSequence().filter {
                it["selected"]?.boolean == true || it["nominated"]?.boolean == true
            }
            for (pair in selected + nominated) {
                if (pair["type"]?.string != "candidate-pair" || pair["state"]?.string != "succeeded") continue
                val local = pair["localCandidateId"]?.string?.let(byId::get) ?: continue
                val remote = pair["remoteCandidateId"]?.string?.let(byId::get) ?: continue
                val localType = candidateType(local) ?: continue
                val remoteType = candidateType(remote) ?: continue
                val path = when {
                    localType == IceCandidateType.relay || remoteType == IceCandidateType.relay -> TransportPath.turn
                    isLan(localType, scope(local), remoteType, scope(remote)) -> TransportPath.lan
                    else -> TransportPath.p2p
                }
                return RtcSelectedPath(path, localType, remoteType, IcePairState.succeeded)
            }
            return null
        }

        private fun candidateType(entry: JsonValue): IceCandidateType? =
            IceCandidateType.entries.firstOrNull { it.name == entry["candidateType"]?.string }

        private enum class Scope { LOCAL, NON_LOCAL, UNKNOWN }

        private fun scope(candidate: JsonValue): Scope {
            val address = candidate["address"]?.string ?: candidate["ip"]?.string ?: return Scope.UNKNOWN
            val ip = address.lowercase()
            if (IPAddress.isValidIPv4(ip)) {
                val parts = ip.split('.').map(String::toInt)
                return if (
                    parts[0] == 10 || parts[0] == 127 ||
                    parts[0] == 169 && parts[1] == 254 ||
                    parts[0] == 172 && parts[1] in 16..31 ||
                    parts[0] == 192 && parts[1] == 168
                ) Scope.LOCAL else Scope.NON_LOCAL
            }
            if (':' !in ip) return Scope.UNKNOWN
            if (!IPAddress.isValidIPv6(ip)) return Scope.NON_LOCAL
            val first = ip.substringBefore(':').toIntOrNull(16) ?: 0
            return when {
                ip.startsWith("fd7a:115c:a1e0:") -> Scope.NON_LOCAL
                ip == "::1" || first in 0xfc00..0xfdff || first in 0xfe80..0xfebf -> Scope.LOCAL
                else -> Scope.NON_LOCAL
            }
        }

        private fun isLan(lt: IceCandidateType, ls: Scope, rt: IceCandidateType, rs: Scope): Boolean {
            val host = IceCandidateType.host
            val reflexive = IceCandidateType.prflx
            if (lt == host && rt == host) return ls != Scope.NON_LOCAL && rs != Scope.NON_LOCAL
            if (lt !in setOf(host, reflexive) || rt !in setOf(host, reflexive)) return false
            return (ls == Scope.LOCAL && rs == Scope.LOCAL) ||
                (lt == host && ls == Scope.LOCAL && rt == reflexive && rs == Scope.UNKNOWN) ||
                (rt == host && rs == Scope.LOCAL && lt == reflexive && ls == Scope.UNKNOWN)
        }
    }
}

data class RemoteTransportEvidence(
    val selectedTransport: TransportPath,
    val bytesSent: Long,
    val bytesReceived: Long,
    val localCandidateType: IceCandidateType? = null,
    val remoteCandidateType: IceCandidateType? = null,
    val candidatePairState: IcePairState? = null,
    val directAttempted: Boolean = false,
    val relayFallback: Boolean = false,
) {
    init {
        wireCheck(bytesSent >= 0 && bytesReceived >= 0)
    }
}

data class TransportByteCount(val sent: Long = 0, val received: Long = 0) {
    val total: Long get() = Math.addExact(sent, received)
    internal operator fun plus(other: TransportByteCount) = TransportByteCount(
        Math.addExact(sent, other.sent),
        Math.addExact(received, other.received),
    )
}

data class TransportUsageReport(
    val paths: Map<TransportPath, TransportByteCount>,
    val unattributableMigrationBytes: TransportByteCount,
)

/** Takes cumulative counters from the active session. Session identifiers stay process-local. */
class TransportUsage {
    private var session: UUID? = null
    private var previous = TransportByteCount()
    private var previousPath: TransportPath? = null
    private val paths = mutableMapOf<TransportPath, TransportByteCount>()
    private var migration = TransportByteCount()

    @Synchronized
    fun record(session: UUID, evidence: RemoteTransportEvidence) {
        if (session != this.session) {
            this.session = session
            previous = TransportByteCount()
            previousPath = null
        }
        val delta = TransportByteCount(
            (evidence.bytesSent - previous.sent).coerceAtLeast(0),
            (evidence.bytesReceived - previous.received).coerceAtLeast(0),
        )
        val path = evidence.selectedTransport
        if (previousPath == null || previousPath == path) {
            paths[path] = (paths[path] ?: TransportByteCount()) + delta
        } else {
            migration += delta
        }
        previous = TransportByteCount(maxOf(previous.sent, evidence.bytesSent), maxOf(previous.received, evidence.bytesReceived))
        previousPath = path
    }

    @Synchronized
    fun report() = TransportUsageReport(paths.toMap(), migration)

    @Synchronized
    fun reset() {
        paths.clear()
        migration = TransportByteCount()
    }
}
