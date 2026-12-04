package cn.onepersonlab.opl.link.protocol

import java.util.UUID

enum class LinkInvokeMethod(val mutates: Boolean = false) {
    listThreads,
    readThread,
    readThreadItem,
    releaseThread,
    startTurn(true),
    steerTurn(true),
    interruptTurn(true),
    listPendingServerRequests,
    respondToServerRequest(true),
    readCodexModels,
    listThreadWorkspace,
    readThreadWorkspaceFile,
    readThreadWorkspaceGit,
    renameThread(true),
    setArchived(true);

    companion object {
        fun decode(name: String): LinkInvokeMethod =
            entries.firstOrNull { it.name == name } ?: throw WireException("Unsupported Link invoke method")
    }
}

data class LinkInvokeRequest(
    val method: LinkInvokeMethod,
    val payload: JsonValue,
    val requestId: String,
) {
    init {
        wireCheck(requestId.isNotEmpty(), "Missing Link request ID")
        if (method == LinkInvokeMethod.startTurn || method == LinkInvokeMethod.steerTurn) {
            UploadPlanner.validateTurnAttachments(payload["attachments"])
        }
    }

    fun toJson(): JsonValue.Object = JsonValue.Object(mapOf(
        "method" to JsonValue.StringValue(method.name),
        "payload" to payload,
        "requestId" to JsonValue.StringValue(requestId),
    ))

    companion object {
        const val SCHEMA = "opl_link_studio_wire.v2"

        fun decode(value: JsonValue): LinkInvokeRequest = LinkInvokeRequest(
            LinkInvokeMethod.decode(value["method"]?.string.orEmpty()),
            value["payload"] ?: throw WireException("Missing Link invoke payload"),
            value["requestId"]?.string ?: throw WireException("Missing Link request ID"),
        )
    }
}

data class MutationTicket(val requestId: UUID, val method: LinkInvokeMethod) {
    init {
        wireCheck(method.mutates)
    }
}

/**
 * Payload-free mutation state for a single canonical owner. The caller can save
 * [uncertain] with its owner scope and restore it on a new connection or process.
 */
class MutationTracker(restoredUncertain: Collection<MutationTicket> = emptyList()) {
    private val inFlight = mutableMapOf<UUID, MutationTicket>()
    private val unknown = restoredUncertain.associateByTo(mutableMapOf()) { it.requestId }
    private var synchronized = false

    val uncertain: List<MutationTicket> @Synchronized get() = unknown.values.toList()

    @Synchronized
    fun ownerSynchronized() {
        synchronized = true
    }

    @Synchronized
    fun begin(method: LinkInvokeMethod): MutationTicket {
        wireCheck(synchronized, "Owner must be online and synchronized before writes")
        val ticket = MutationTicket(UUID.randomUUID(), method)
        wireCheck(ticket.requestId !in inFlight && ticket.requestId !in unknown)
        inFlight[ticket.requestId] = ticket
        return ticket
    }

    @Synchronized
    fun acknowledge(ticket: MutationTicket): Boolean = inFlight.remove(ticket.requestId, ticket)

    @Synchronized
    fun outcomeUnknown(ticket: MutationTicket): Boolean {
        if (!inFlight.remove(ticket.requestId, ticket)) return false
        unknown[ticket.requestId] = ticket
        return true
    }

    @Synchronized
    fun disconnected() {
        synchronized = false
        unknown.putAll(inFlight)
        inFlight.clear()
    }

    /** Call only after a fresh read of the canonical owner has resolved this operation. */
    @Synchronized
    fun clearAfterOwnerReadback(ticket: MutationTicket): Boolean =
        synchronized && unknown.remove(ticket.requestId, ticket)
}
