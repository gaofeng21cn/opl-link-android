package cn.onepersonlab.opl.link.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.onepersonlab.opl.link.protocol.*
import cn.onepersonlab.opl.link.transport.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class Target(val host: String, val harness: String, val thread: String?)

data class PendingApprovalEntry(
    val hostKey: String,
    val hostName: String,
    val harnessId: String,
    val threadId: String?,
    val request: JsonValue,
)

/** The canonical Host owns every thread and mutation. This model only projects that state. */
class CompanionModel(private val repo: LinkRepository) : ViewModel() {
    var pairedHosts by mutableStateOf<List<HostRef>>(emptyList())
        private set
    var pairedHostsLoaded by mutableStateOf(false)
        private set
    var accountProfile by mutableStateOf<GatewayProfile?>(null)
        private set
    var accountUsage by mutableStateOf<GatewayUsageSummary?>(null)
        private set
    var discoveredHosts by mutableStateOf<List<GatewayHost>>(emptyList())
        private set
    var selectedHost by mutableStateOf<HostRef?>(null)
        private set
    var selectedHarness by mutableStateOf<Harness?>(null)
        private set
    var selectedFilterId by mutableStateOf<String?>(null)
        private set
    val harness: Harness? get() = selectedHarness
    var target by mutableStateOf<Target?>(null)
        private set
    var composingNew by mutableStateOf(false)
        private set
    var connection by mutableStateOf<HostConnection?>(null)
        private set
    var capabilities by mutableStateOf<HostCapabilities?>(null)
        private set
    var harnesses by mutableStateOf<List<Harness>>(emptyList())
        private set
    var threads by mutableStateOf<List<CanonicalThread>>(emptyList())
        private set
    var detail by mutableStateOf<CanonicalThread?>(null)
        private set
    var pending by mutableStateOf<List<JsonValue>>(emptyList())
        private set
    var hostPending by mutableStateOf<List<PendingApprovalEntry>>(emptyList())
        private set
    var globalPending by mutableStateOf<List<PendingApprovalEntry>>(emptyList())
        private set
    var unreadCompletedKeys by mutableStateOf<Set<String>>(emptySet())
        private set
    var pendingOidcRequest by mutableStateOf<GatewayOidcAuthRequest?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var draft by mutableStateOf("")
        private set
    var unknown by mutableStateOf(false)
        private set
    var canConfirm by mutableStateOf(false)
        private set
    var threadLockedConflict by mutableStateOf(false)
        private set
    var showArchived by mutableStateOf(false)
        private set
    var transportEvidence by mutableStateOf<RemoteTransportEvidence?>(null)
        private set

    private val connections = ConcurrentHashMap<String, HostConnection>()
    private val caches = ConcurrentHashMap<String, HostThreadCache>()
    private val readers = ConcurrentHashMap<String, Job>()
    private val uncertain = ConcurrentHashMap<String, Uncertain>()
    private val draftsSaving = ConcurrentHashMap<String, Job>()
    private val pendingDraftEvents = ConcurrentHashMap<String, OwnerEvent>()
    private val draftCoalesceJobs = ConcurrentHashMap<String, Job>()
    private val pendingByHost = ConcurrentHashMap<String, List<PendingApprovalEntry>>()
    private var generation = 0L
    private var eventRefresh: Job? = null
    private var lastEventRefreshAt = 0L
    private var evidenceTicker: Job? = null
    private var connectJob: Job? = null
    private var jumpPendingTarget: Target? = null
    private var scrollKey = 0
    private var foregroundActive = true
    private var transientListFailures = 0
    private var transientPendingFailures = 0
    private val memorySnapshots = object : LinkedHashMap<String, JsonValue.Object>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, JsonValue.Object>?): Boolean =
            size > MAX_MEMORY_SNAPSHOTS
    }
    private val networkObserver = repo.observeNetwork(::onNetworkChanged)

    private data class Uncertain(val method: String, val requestId: String, val at: Long)

    init {
        refreshPairedHosts()
        refreshAccountState(discoverHosts = true, autoSync = true)
    }

    val canWrite: Boolean
        get() {
            val active = target ?: return false
            val hostConnection = connection ?: return false
            val harness = harnesses.singleOrNull { it.id == active.harness } ?: return false
            return !busy && !unknown && harness.online && harness.writable &&
                hostConnection.capabilities.harnesses.any { it.id == harness.id }
        }

    val writable: Boolean get() = canWrite && detail?.readOnly != true

    val canForkLockedThread: Boolean
        get() = canWrite && target?.thread != null && detail?.readOnly != true &&
            selectedHarness?.id == "codex" && "forkThread" in selectedHarness?.capabilities.orEmpty()

    val canHandoffToAgyCli: Boolean
        get() {
            val thread = detail ?: return false
            if (!thread.readOnly || connection == null || busy || unknown) return false
            val cli = harnesses.singleOrNull { it.id == "antigravity-cli" } ?: return false
            return cli.online && cli.writable && "startTurn" in cli.capabilities
        }

    private fun releaseIdleThread(previous: Target?) {
        val threadId = previous?.thread ?: return
        if (previous.harness != "codex") return
        val active = connections[previous.host] ?: return
        val codex = active.capabilities.harnesses.singleOrNull { it.id == "codex" } ?: return
        if (!codex.supports(LinkInvokeMethod.releaseThread)) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                active.invoke(
                    LinkInvokeMethod.releaseThread,
                    obj(
                        "harnessId" to "codex".takeUnless { active.capabilities.legacyStudio }?.let(::str),
                        "threadId" to str(threadId),
                    ),
                )
            }
        }
    }

    val canArchiveActiveThread: Boolean
        get() {
            val active = target ?: return false
            val thread = detail ?: return false
            val hostConnection = connection ?: return false
            val harness = harnesses.singleOrNull { it.id == active.harness } ?: return false
            return !busy && !unknown && harness.online &&
                hostConnection.capabilities.harnesses.any { it.id == harness.id } &&
                harness.supports(LinkInvokeMethod.setArchived, thread)
        }

    fun refreshPairedHosts() {
        viewModelScope.launch {
            pairedHosts = withContext(Dispatchers.IO) { repo.hosts() }
            for (host in pairedHosts) {
                if (!uncertain.containsKey(host.key)) {
                    val state = withContext(Dispatchers.IO) { repo.uiState(uncertainKey(host.key)) }
                    if (state != null) {
                        uncertain[host.key] = Uncertain(
                            state["method"]?.string ?: "mutation",
                            state["requestId"]?.string ?: UUID.randomUUID().toString(),
                            (state["createdAt"] as? JsonValue.Number)?.value?.toLong() ?: 0L,
                        )
                    }
                }
            }
            if (selectedHost != null) {
                unknown = isUncertain(selectedHost!!.key)
            } else {
                pairedHosts.firstOrNull()?.let(::selectHost)
            }
            pairedHostsLoaded = true
        }
    }

    fun paired(host: HostRef) {
        refreshPairedHosts()
        selectHost(host)
    }

    fun removeHost(key: String) {
        generation++
        connections.remove(key)?.close()
        readers.remove(key)?.cancel()
        caches.remove(key)
        pendingByHost.remove(key)
        clearHostDraftJobs(key)
        clearMemorySnapshots(key)
        uncertain.remove(key)
        unreadCompletedKeys = unreadCompletedKeys.filterNot { it.startsWith("$key\u0000") }.toSet()
        rebuildGlobalPending()
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { repo.forget(key) } }
            pairedHosts = withContext(Dispatchers.IO) { repo.hosts() }
            if (selectedHost?.key == key) resetSelection()
        }
    }

    fun isThreadUnread(hostKey: String, thread: CanonicalThread): Boolean =
        threadUnreadKey(hostKey, thread.harnessId, thread.canonicalThreadId) in unreadCompletedKeys ||
            threadUnreadKey(hostKey, "", thread.canonicalThreadId) in unreadCompletedKeys

    fun beginOidcSignIn(): GatewayOidcAuthRequest {
        val request = repo.account.beginOidc()
        pendingOidcRequest = request
        return request
    }

    fun clearPendingOidc() {
        pendingOidcRequest = null
    }

    fun refreshAccountState(discoverHosts: Boolean = true, autoSync: Boolean = true) {
        viewModelScope.launch {
            val cachedProfile = withContext(Dispatchers.IO) { repo.account.profile() }
            accountProfile = cachedProfile
            if (cachedProfile == null) {
                accountUsage = null
                discoveredHosts = emptyList()
                return@launch
            }
            val refreshedSummary = withContext(Dispatchers.IO) {
                runCatching { repo.account.refreshAccountSummary() }.getOrNull()
            }
            if (refreshedSummary != null) {
                accountProfile = refreshedSummary.first
                accountUsage = refreshedSummary.second
            }
            if (discoverHosts) {
                val hosts = withContext(Dispatchers.IO) {
                    runCatching { repo.account.hosts() }.getOrNull()
                }
                if (hosts != null) {
                    discoveredHosts = hosts
                    if (autoSync) syncGatewayHosts(hosts, repo.account)
                }
            }
        }
    }

    fun syncGatewayHosts(discovered: List<GatewayHost>, account: GatewayAccount = repo.account) {
        viewModelScope.launch {
            val updatedHosts = withContext(Dispatchers.IO) {
                runCatching { account.syncDiscoveredHosts(discovered) }.getOrNull() ?: repo.hosts()
            }
            pairedHosts = updatedHosts
            if (selectedHost == null) {
                updatedHosts.firstOrNull()?.let(::selectHost)
            }
        }
    }

    fun openPendingApproval(entry: PendingApprovalEntry) {
        val host = pairedHosts.firstOrNull { it.key == entry.hostKey } ?: return
        val threadId = entry.threadId
        if (selectedHost?.key != host.key) {
            jumpPendingTarget = if (!threadId.isNullOrBlank()) Target(host.key, entry.harnessId, threadId) else null
            selectHost(host)
            return
        }
        if (threadId.isNullOrBlank()) return
        val existing = threads.firstOrNull {
            it.canonicalThreadId == threadId && (entry.harnessId.isBlank() || it.harnessId == entry.harnessId)
        }
        if (existing != null) {
            openThread(existing)
        } else {
            jumpPendingTarget = Target(host.key, entry.harnessId, threadId)
            listThreads()
        }
    }

    fun signOut() {
        resetSelection()
        pendingByHost.clear()
        hostPending = emptyList()
        globalPending = emptyList()
        unreadCompletedKeys = emptySet()
        accountProfile = null
        accountUsage = null
        discoveredHosts = emptyList()
        pendingOidcRequest = null
        draftCoalesceJobs.values.forEach(Job::cancel)
        draftCoalesceJobs.clear()
        pendingDraftEvents.clear()
        readers.values.forEach(Job::cancel)
        connections.values.forEach(Closeable::close)
        readers.clear()
        connections.clear()
        synchronized(memorySnapshots) { memorySnapshots.clear() }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { repo.account.signOut() }
                status = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status = "账号已退出，部分设备的授权撤销仍待确认。"
            }
            refreshPairedHosts()
        }
    }

    fun selectHost(host: HostRef) {
        if (selectedHost?.key == host.key) {
            if (connection == null) connect(host)
            return
        }
        releaseIdleThread(target)
        saveDraft()
        generation++
        connectJob?.cancel()
        evidenceTicker?.cancel()
        selectedHost = host
        selectedHarness = null
        selectedFilterId = null
        target = null
        composingNew = false
        showArchived = false
        transientListFailures = 0
        transientPendingFailures = 0
        connection = null
        transportEvidence = null
        capabilities = null
        harnesses = emptyList()
        threads = emptyList()
        detail = null
        pending = emptyList()
        hostPending = pendingByHost[host.key].orEmpty()
        rebuildGlobalPending()
        draft = ""
        unknown = isUncertain(host.key)
        canConfirm = false
        threadLockedConflict = false
        status = null
        connect(host)
    }

    fun selectFilter(filterId: String?) {
        val host = selectedHost ?: return
        composingNew = false
        if (selectedFilterId == filterId && selectedHarness == null && target?.thread == null) return
        if (filterId == null) {
            releaseIdleThread(target)
            saveDraft()
            generation++
            selectedFilterId = null
            selectedHarness = null
            target = null
            detail = null
            draft = ""
            pending = emptyList()
            canConfirm = false
            threadLockedConflict = false
            listThreads()
            return
        }
        val candidates = harnesses.filter { it.filterId == filterId }
        val chosen = candidates.firstOrNull { it.online && it.writable }
            ?: candidates.firstOrNull { it.online }
            ?: candidates.firstOrNull()
        selectedFilterId = filterId
        if (chosen != null) {
            selectHarness(chosen)
        } else {
            selectedHarness = null
            target = Target(host.key, filterId, null)
            listThreads()
        }
    }

    fun selectHarness(harness: Harness) {
        val host = selectedHost ?: return
        composingNew = false
        if (selectedHarness?.id == harness.id && selectedFilterId == harness.filterId && target?.thread == null) return
        releaseIdleThread(target)
        saveDraft()
        generation++
        selectedFilterId = harness.filterId
        selectedHarness = harness
        target = Target(host.key, harness.id, null)
        detail = null
        draft = ""
        pending = emptyList()
        canConfirm = false
        threadLockedConflict = false
        listThreads()
        loadDraft()
    }

    fun newConversation(harness: Harness) {
        if (!harness.writable || !harness.supports(LinkInvokeMethod.startTurn)) {
            status = "这个工具当前只支持查看会话。"
            return
        }
        selectHarness(harness)
        composingNew = true
    }

    fun openThread(thread: CanonicalThread) {
        val host = selectedHost ?: return
        composingNew = false
        unreadCompletedKeys = unreadCompletedKeys -
            threadUnreadKey(host.key, thread.harnessId, thread.canonicalThreadId) -
            threadUnreadKey(host.key, "", thread.canonicalThreadId)
        if (target?.thread != null && target?.thread != thread.canonicalThreadId) {
            releaseIdleThread(target)
        }
        saveDraft()
        generation++
        selectedHarness = harnesses.singleOrNull { it.id == thread.harnessId }
        selectedFilterId = selectedHarness?.filterId ?: Harness.canonicalFilterId(thread.harnessId)
        target = Target(host.key, thread.harnessId, thread.canonicalThreadId)
        val cachedMemory = readMemorySnapshot(host.key, thread.harnessId, thread.canonicalThreadId)
        detail = cachedMemory?.let { runCatching { CanonicalThread.decode(it) }.getOrNull() }
        unknown = isUncertain(host.key)
        canConfirm = false
        threadLockedConflict = false
        draft = ""
        scrollKey++
        if (detail == null) {
            loadCachedThread(host.key, thread.harnessId, thread.canonicalThreadId, generation)
        }
        loadDraft()
        refreshThread()
        listPending()
        rebuildGlobalPending()
    }

    fun back() {
        if (target?.thread != null) {
            releaseIdleThread(target)
            saveDraft()
            generation++
            composingNew = false
            target = selectedHarness?.let { Target(selectedHost?.key.orEmpty(), it.id, null) }
            detail = null
            draft = ""
            pending = emptyList()
            canConfirm = false
            threadLockedConflict = false
            scrollKey++
            loadDraft()
            listPending()
            rebuildGlobalPending()
        } else if (composingNew) {
            saveDraft()
            generation++
            composingNew = false
            detail = null
            pending = emptyList()
            canConfirm = false
            threadLockedConflict = false
            scrollKey++
            loadDraft()
            listPending()
            rebuildGlobalPending()
        } else if (selectedHarness != null || selectedFilterId != null) {
            saveDraft()
            generation++
            selectedFilterId = null
            selectedHarness = null
            target = null
            detail = null
            draft = ""
            pending = emptyList()
            threadLockedConflict = false
            listThreads()
            listPending()
            rebuildGlobalPending()
        } else if (selectedHost != null) {
            resetSelection()
        }
    }

    fun editDraft(value: String) {
        draft = value
        scheduleDraftSave()
    }

    fun confirmReadback() {
        val host = selectedHost ?: return
        if (!unknown || !canConfirm) return
        uncertain.remove(host.key)
        unknown = false
        canConfirm = false
        viewModelScope.launch(Dispatchers.IO) { repo.removeUiState(uncertainKey(host.key)) }
        status = "设备最新状态已核对，不确定提示已清除。"
    }

    fun requestReadback() {
        if (!unknown || loading || connection == null) return
        canConfirm = false
        refresh()
    }

    fun refresh() {
        val host = selectedHost ?: return
        if (connection == null) {
            connect(host)
            return
        }
        if (target?.thread != null) refreshThread()
        listThreads()
        listPending()
        sampleTransportEvidence()
    }

    fun reconnect() {
        val host = selectedHost ?: return
        saveDraft()
        generation++
        connectJob?.cancel()
        readers.remove(host.key)?.cancel()
        connections.remove(host.key)?.close()
        connection = null
        transportEvidence = null
        connect(host)
    }

    private fun onNetworkChanged() {
        viewModelScope.launch {
            if (selectedHost == null) return@launch
            if (loading && connection == null) return@launch
            reconnect()
        }
    }

    fun older() {
        val active = target ?: return
        val selected = detail ?: return
        val hostConnection = connection ?: return
        val caps = capabilities ?: return
        val run = generation
        loading = true
        viewModelScope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    cache(active.host).older(active.harness, active.thread.orEmpty(),
                        selected.snapshot as? JsonValue.Object, caps.legacyStudio,
                        windowed = !caps.legacyStudio || "readThreadWindow" in selectedHarness?.capabilities.orEmpty(),
                    ) { query -> hostConnection.invoke(LinkInvokeMethod.readThread, query) }
                }
                if (run == generation && hostConnection === connection) {
                    detail = CanonicalThread.decode(snapshot)
                    canConfirm = true
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (run == generation) status = "读取更早的对话失败，请稍后重试。"
            } finally {
                if (run == generation) loading = false
            }
        }
    }

    fun item(turnId: String, itemId: String, callback: (JsonValue) -> Unit) {
        val active = target ?: return
        val hostConnection = connection ?: return
        val run = generation
        viewModelScope.launch {
            try {
                val value = withContext(Dispatchers.IO) {
                    hostConnection.invoke(LinkInvokeMethod.readThreadItem, obj(
                        "harnessId" to active.harness.takeUnless { hostConnection.capabilities.legacyStudio }?.let(::str),
                        "threadId" to active.thread?.let(::str), "turnId" to str(turnId), "itemId" to str(itemId),
                    ))
                }
                if (run == generation) callback(value)
            } catch (_: Exception) {
                if (run == generation) status = "读取完整过程失败。"
            }
        }
    }

    internal fun send(
        attachments: List<PhoneAttachment>,
        choice: ComposerChoice,
        forkLockedThread: Boolean = false,
        onSent: () -> Unit = {},
    ) {
        val active = target ?: return
        val harness = selectedHarness ?: return
        val hostConnection = connection ?: return
        val message = draft.trim()
        if (!canWrite || message.isEmpty() && attachments.isEmpty()) return
        val run = generation
        val snapshot = detail
        val turn = if (forkLockedThread) null else activeTurn(snapshot)
        val method = if (turn != null && active.thread != null && harness.supports(LinkInvokeMethod.steerTurn, snapshot)) {
            LinkInvokeMethod.steerTurn
        } else LinkInvokeMethod.startTurn
        if (!harness.supports(method, snapshot.takeIf { method == LinkInvokeMethod.steerTurn })) {
            status = "这个工具暂不支持发送或插话。"
            return
        }
        threadLockedConflict = false
        mutate(
            method, active, run,
            prepare = {
                if (attachments.isEmpty()) null else hostConnection.uploadAttachments(
                    harness.id,
                    active.thread,
                    snapshot?.snapshot?.get("cwd")?.string ?: hostConnection.cwd,
                    attachments,
                )
            },
            onSuccessWithResult = { result ->
                if (run == generation) {
                    draft = ""
                    saveDraft()
                    val createdThreadId = result["threadId"]?.string
                    if ((active.thread == null || forkLockedThread) && !createdThreadId.isNullOrBlank() && createdThreadId != active.thread) {
                        composingNew = false
                        target = Target(active.host, harness.id, createdThreadId)
                        detail = null
                        scrollKey++
                    }
                    onSent()
                }
            },
        ) { requestId, uploaded ->
            val fields = linkedMapOf<String, JsonValue>()
            if (!hostConnection.capabilities.legacyStudio) fields["harnessId"] = str(harness.id)
            if (forkLockedThread && active.thread != null) {
                fields["forkFromThreadId"] = str(active.thread)
            } else {
                active.thread?.let { fields["threadId"] = str(it) }
            }
            if (message.isNotEmpty()) fields["prompt"] = str(message)
            uploaded?.let { fields["attachments"] = it }
            choice.model?.let { fields["model"] = str(it) }
            choice.effort?.let { fields["reasoningEffort"] = str(it) }
            if (method == LinkInvokeMethod.steerTurn && turn != null) fields["expectedTurnId"] = str(turn)
            hostConnection.invoke(method, JsonValue.Object(fields), requestId)
        }
    }

    fun stop() {
        val active = target ?: return
        val thread = detail ?: return
        val harness = selectedHarness ?: return
        val turn = activeTurn(thread) ?: return
        val hostConnection = connection ?: return
        if (!canWrite || !harness.supports(LinkInvokeMethod.interruptTurn, thread)) return
        mutate(LinkInvokeMethod.interruptTurn, active, generation, onSuccess = { status = "已请求设备停止当前轮次。" }) { requestId, _ ->
            hostConnection.invoke(LinkInvokeMethod.interruptTurn, payload(active, thread.canonicalThreadId,
                "turnId" to str(turn)), requestId)
        }
    }

    fun rename(name: String) {
        val active = target ?: return
        val thread = detail ?: return
        val harness = selectedHarness ?: return
        val hostConnection = connection ?: return
        if (!canWrite || !harness.supports(LinkInvokeMethod.renameThread, thread)) return
        mutate(LinkInvokeMethod.renameThread, active, generation, onSuccess = { status = "对话名称已更新。" }) { requestId, _ ->
            hostConnection.invoke(LinkInvokeMethod.renameThread, payload(active, thread.canonicalThreadId,
                "name" to str(name)), requestId)
        }
    }

    fun toggleShowArchived() {
        showArchived = !showArchived
        if (target?.thread != null) {
            saveDraft()
            target = selectedHarness?.let { Target(selectedHost?.key.orEmpty(), it.id, null) }
            detail = null
        }
        listThreads()
    }

    fun archive() {
        val active = target ?: return
        val thread = detail ?: return
        val hostConnection = connection ?: return
        if (!canArchiveActiveThread) return
        val nextArchived = !thread.archived && thread.snapshot["archived"]?.boolean != true
        mutate(LinkInvokeMethod.setArchived, active, generation, onSuccess = {
            target = Target(active.host, active.harness, null)
            detail = null
            status = if (nextArchived) "对话已归档。" else "对话已恢复。"
            listThreads()
        }) { requestId, _ ->
            hostConnection.invoke(LinkInvokeMethod.setArchived, payload(active, thread.canonicalThreadId,
                "archived" to JsonValue.Bool(nextArchived), "confirmed" to JsonValue.Bool(true)), requestId)
        }
    }

    fun handoff() {
        val active = target ?: return
        val source = detail ?: return
        val cli = harnesses.singleOrNull { it.id == "antigravity-cli" } ?: return
        val hostConnection = connection ?: return
        val text = buildHandoffPrompt(source, draft.trim())
        if ((!source.readOnly && !canWrite) || busy || unknown || !cli.online || !cli.writable || "startTurn" !in cli.capabilities) {
            status = "请确认 Antigravity CLI 在线且可写后再试。"
            return
        }
        val run = generation
        val delegated = active.copy(harness = cli.id, thread = null)
        mutate(
            LinkInvokeMethod.startTurn,
            delegated,
            run,
            onSuccessWithResult = { result ->
                if (run == generation) {
                    draft = ""
                    saveDraft()
                    selectedHarness = cli
                    selectedFilterId = cli.filterId
                    val createdThreadId = result["threadId"]?.string?.takeIf { it.isNotBlank() }
                    if (createdThreadId != null) {
                        composingNew = false
                        target = Target(active.host, cli.id, createdThreadId)
                        detail = null
                        scrollKey++
                        refreshThread()
                        listPending()
                    } else {
                        newConversation(cli)
                    }
                    status = "已接力到 Antigravity CLI。"
                }
            },
        ) { requestId, _ ->
            val input = obj(
                "harnessId" to str(cli.id),
                "prompt" to str(text),
                "handoffFrom" to obj("threadId" to str(source.canonicalThreadId), "harnessId" to str(source.harnessId)),
            )
            hostConnection.invoke(LinkInvokeMethod.startTurn, input, requestId)
        }
    }

    private fun buildHandoffPrompt(source: CanonicalThread, customNote: String): String {
        if (customNote.isNotEmpty()) return customNote
        val lines = mutableListOf(
            "请接手继续处理以下只读会话的任务：",
            "会话标题：${source.title}",
        )
        source.snapshot["cwd"]?.string?.takeIf { it.isNotBlank() }?.let {
            lines.add("工作目录：$it")
        }
        val recentTurns = (source.snapshot["turns"] as? JsonValue.Array)?.values.orEmpty().takeLast(3)
        val snippets = recentTurns.flatMap { turn ->
            (turn["items"] as? JsonValue.Array)?.values.orEmpty().mapNotNull { item ->
                val kind = item["type"]?.string
                if (kind !in setOf("userMessage", "agentMessage", "assistantMessage")) return@mapNotNull null
                val raw = item["text"]?.string ?: item["message"]?.string
                    ?: (item["content"] as? JsonValue.Array)?.values?.mapNotNull { it.string ?: it["text"]?.string }?.joinToString("\n")
                    ?: return@mapNotNull null
                val clean = if (kind == "userMessage") CanonicalThread.sanitizeUserMessageBody(raw).text else raw
                val trimmed = clean.trim().take(280)
                if (trimmed.isEmpty()) null else "${if (kind == "userMessage") "用户" else "助手"}：$trimmed"
            }
        }.takeLast(4)
        if (snippets.isNotEmpty()) {
            lines.add("近期上下文摘要：")
            lines.addAll(snippets)
        }
        lines.add("请结合工作区现状继续推进并给出下一步建议。")
        return lines.joinToString("\n")
    }

    internal fun answer(reply: ApprovalReply) {
        val active = target ?: return
        val thread = detail ?: return
        val harness = selectedHarness ?: return
        val hostConnection = connection ?: return
        if (!canWrite || !harness.supports(LinkInvokeMethod.respondToServerRequest, thread) ||
            !reply.matches(active.host, thread, pending)) {
            status = "此工具不支持处理该请求。"
            return
        }
        val current = pending.singleOrNull { sameRequest(it, reply.request) } ?: return
        mutate(LinkInvokeMethod.respondToServerRequest, active, generation, prepare = {
            val latest = hostConnection.invoke(LinkInvokeMethod.listPendingServerRequests,
                obj("harnessId" to active.harness.takeUnless { hostConnection.capabilities.legacyStudio }?.let(::str)))
            val fresh = arrayValues(latest).singleOrNull { sameRequest(it, current) }
                ?: throw IllegalStateException("Request was already handled")
            require(fresh["params"] == current["params"] && fresh["method"] == current["method"])
            JsonValue.Bool(true)
        }, onSuccess = { listPending(); refreshThread() }) { requestId, _ ->
            hostConnection.invoke(LinkInvokeMethod.respondToServerRequest, reply.payload, requestId)
        }
    }

    fun selectNewTarget(harness: Harness) = newConversation(harness)

    private fun connect(host: HostRef) {
        val run = generation
        connectJob?.cancel()
        loading = true
        transportEvidence = null
        status = "正在连接 " + host.name + "…"
        connections[host.key]?.let { old ->
            if (old.capabilities.harnesses.isNotEmpty()) {
                install(host, old, run)
                return
            }
        }
        connectJob = viewModelScope.launch {
            try {
                val active = withContext(Dispatchers.IO) { repo.connect(host.key) }
                if (run != generation || selectedHost?.key != host.key) {
                    active.close()
                    return@launch
                }
                connections[host.key] = active
                install(host, active, run)
                startReader(host, active)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (run == generation) {
                    loading = false
                    connection = null
                    transportEvidence = null
                    status = "无法连接 " + host.name + "，请确认设备在线。"
                }
            }
        }
    }

    private fun install(host: HostRef, active: HostConnection, run: Long) {
        connection = active
        capabilities = active.capabilities
        harnesses = active.capabilities.harnesses
        caches[host.key] = repo.threadCache.owner(host.key)
        unknown = isUncertain(host.key)
        status = "已连接 " + active.capabilities.name
        loading = false
        sampleTransportEvidence()
        startEvidenceTicker(host, active, run)
        viewModelScope.launch {
            val requestedArchived = showArchived
            val directory = withContext(Dispatchers.IO) { cache(host.key).directory() }
            if (run == generation && directory != null && !requestedArchived) {
                threads = CanonicalDirectory.decode(directory).filter { !it.archived }
            }
            listThreads()
            listPending()
        }
    }

    fun setForegroundActive(active: Boolean) {
        if (foregroundActive == active) return
        foregroundActive = active
        if (!active) {
            evidenceTicker?.cancel()
            evidenceTicker = null
        } else {
            val host = selectedHost
            val conn = connection
            if (host != null && conn != null) {
                sampleTransportEvidence()
                startEvidenceTicker(host, conn, generation)
            }
        }
    }

    fun dismissStatus() {
        status = null
    }

    private fun sampleTransportEvidence() {
        transportEvidence = connection?.evidence()
    }

    private fun startEvidenceTicker(host: HostRef, active: HostConnection, run: Long) {
        evidenceTicker?.cancel()
        if (!foregroundActive) return
        evidenceTicker = viewModelScope.launch {
            while (foregroundActive && run == generation && connection === active && selectedHost?.key == host.key) {
                transportEvidence = active.evidence()
                delay(5_000)
            }
        }
    }

    private fun listThreads() {
        val active = connection ?: return
        val host = selectedHost ?: return
        val harness = selectedHarness
        val groupKey = harness?.let { harnessGroupKey(it.id) }
        val requestHarnessId = harness?.id?.takeUnless { active.capabilities.legacyStudio || groupKey == "antigravity" }
        val requestedArchived = showArchived
        val run = generation
        loading = true
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    active.invoke(LinkInvokeMethod.listThreads, obj(
                        "harnessId" to requestHarnessId?.let(::str),
                        "archived" to JsonValue.Bool(requestedArchived),
                        "limit" to num(100),
                    ))
                }
                if (run != generation || active !== connection || requestedArchived != showArchived) return@launch
                if (!requestedArchived) {
                    withContext(Dispatchers.IO) { cache(host.key).saveDirectory(result) }
                }
                transientListFailures = 0
                if (status?.startsWith("读取设备对话") == true || status?.startsWith("读取电脑对话") == true || status?.startsWith("已连接") == true) {
                    status = null
                }
                threads = CanonicalDirectory.decode(result).filter {
                    it.archived == requestedArchived && (groupKey == null || Harness.canonicalFilterId(it.harnessId) == groupKey)
                }
                loading = false
                if (unknown && target?.thread == null) canConfirm = true
                jumpPendingTarget?.takeIf { it.host == host.key }?.let { pendingJump ->
                    val matched = threads.firstOrNull {
                        it.canonicalThreadId == pendingJump.thread &&
                            (pendingJump.harness.isBlank() || it.harnessId == pendingJump.harness)
                    }
                    if (matched != null) {
                        jumpPendingTarget = null
                        openThread(matched)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (run == generation) {
                    loading = false
                    transientListFailures++
                    if (transientListFailures >= 3 || threads.isEmpty()) {
                        status = "读取设备对话列表失败。"
                    }
                }
            }
        }
    }

    private fun refreshThread() {
        val activeTarget = target ?: return
        val threadId = activeTarget.thread ?: return
        val active = connection ?: return
        val caps = capabilities ?: return
        val run = generation
        loading = true
        viewModelScope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    val previous = readMemorySnapshot(activeTarget.host, activeTarget.harness, threadId)
                        ?: cache(activeTarget.host).thread(activeTarget.harness, threadId)
                    cache(activeTarget.host).refresh(
                        activeTarget.harness, threadId, previous, caps.legacyStudio,
                        windowed = !caps.legacyStudio || "readThreadWindow" in selectedHarness?.capabilities.orEmpty(),
                    ) { query -> active.invoke(LinkInvokeMethod.readThread, query) }
                }
                if (run != generation || active !== connection) return@launch
                writeMemorySnapshot(activeTarget.host, activeTarget.harness, threadId, snapshot)
                detail = CanonicalThread.decode(snapshot)
                canConfirm = true
                unknown = isUncertain(activeTarget.host)
                loading = false
                listPending()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (run == generation) {
                    loading = false
                    status = "读取设备对话失败。"
                }
            }
        }
    }

    private fun listPending() {
        val active = connection ?: return
        val host = selectedHost ?: return
        val harness = selectedHarness
        val run = generation
        viewModelScope.launch {
            try {
                val collected = withContext(Dispatchers.IO) {
                    if (!active.capabilities.legacyStudio) {
                        arrayValues(
                            active.invoke(
                                LinkInvokeMethod.listPendingServerRequests,
                                obj(),
                            ),
                        )
                    } else {
                        active.capabilities.harnesses.flatMap { h ->
                            runCatching {
                                arrayValues(
                                    active.invoke(
                                        LinkInvokeMethod.listPendingServerRequests,
                                        obj("harnessId" to str(h.id)),
                                    ),
                                )
                            }.getOrDefault(emptyList())
                        }
                    }
                }
                if (run != generation || active !== connection) return@launch
                transientPendingFailures = 0
                val hostEntries = collected.map { item ->
                    val reqHarness = item["harnessId"]?.string ?: if (active.capabilities.legacyStudio) "codex" else ""
                    val reqThreadId = item["params"]?.get("threadId")?.string
                    PendingApprovalEntry(
                        hostKey = host.key,
                        hostName = host.name,
                        harnessId = reqHarness,
                        threadId = reqThreadId,
                        request = item,
                    )
                }
                pendingByHost[host.key] = hostEntries
                hostPending = hostEntries
                pending = collected.filter { item ->
                    val itemHarness = item["harnessId"]?.string ?: if (active.capabilities.legacyStudio) "codex" else ""
                    val harnessMatches = harness == null || itemHarness == harness.id
                    val threadMatches = target?.thread == null || item["params"]?.get("threadId")?.string == target?.thread
                    harnessMatches && threadMatches
                }
                rebuildGlobalPending()
            } catch (_: Exception) {
                if (run == generation) {
                    transientPendingFailures++
                    if (transientPendingFailures >= 3) {
                        status = "读取设备待处理请求失败。"
                    }
                }
            }
        }
    }

    private fun loadCachedThread(host: String, harness: String, thread: String, run: Long) {
        viewModelScope.launch {
            val cached = withContext(Dispatchers.IO) { cache(host).thread(harness, thread) }
            if (cached != null) writeMemorySnapshot(host, harness, thread, cached)
            if (run == generation && detail == null && cached != null) {
                detail = runCatching { CanonicalThread.decode(cached) }.getOrNull()
            }
        }
    }

    private fun readMemorySnapshot(host: String, harness: String, thread: String): JsonValue.Object? =
        synchronized(memorySnapshots) { memorySnapshots[snapshotMemoryKey(host, harness, thread)] }

    private fun writeMemorySnapshot(host: String, harness: String, thread: String, value: JsonValue.Object) {
        synchronized(memorySnapshots) { memorySnapshots[snapshotMemoryKey(host, harness, thread)] = value }
    }

    private fun clearMemorySnapshots(host: String) {
        val prefix = "$host\u0000"
        synchronized(memorySnapshots) {
            memorySnapshots.keys.removeIf { it.startsWith(prefix) }
        }
    }

    private fun threadUnreadKey(host: String, harness: String, thread: String) = "$host\u0000$harness\u0000$thread"
    private fun snapshotMemoryKey(host: String, harness: String, thread: String) = "$host\u0000$harness\u0000$thread"

    private fun clearHostDraftJobs(host: String) {
        val prefix = "$host\u0000"
        pendingDraftEvents.keys.removeIf { it.startsWith(prefix) }
        draftCoalesceJobs.entries.removeIf { (k, job) ->
            if (k.startsWith(prefix)) {
                job.cancel()
                true
            } else {
                false
            }
        }
    }

    private fun rebuildGlobalPending() {
        val activeTarget = target
        globalPending = pendingByHost.values.flatten().filterNot { entry ->
            activeTarget != null &&
                entry.hostKey == activeTarget.host &&
                entry.harnessId == activeTarget.harness &&
                activeTarget.thread != null &&
                entry.threadId == activeTarget.thread
        }
    }

    private fun startReader(host: HostRef, active: HostConnection) {
        readers.remove(host.key)?.cancel()
        readers[host.key] = viewModelScope.launch(Dispatchers.IO) {
            while (connections[host.key] === active) {
                try {
                    active.consumeEvents { event ->
                        if (event.method == "agent/draft") {
                            val draftThreadId = event.threadId.orEmpty()
                            val draftHarness = event.params["harnessId"]?.string.orEmpty()
                            val coalesceKey = "${host.key}\u0000$draftHarness\u0000$draftThreadId"
                            pendingDraftEvents[coalesceKey] = event
                            if (draftCoalesceJobs[coalesceKey]?.isActive != true) {
                                draftCoalesceJobs[coalesceKey] = viewModelScope.launch(Dispatchers.IO) {
                                    delay(100)
                                    val latest = pendingDraftEvents.remove(coalesceKey) ?: return@launch
                                    draftCoalesceJobs.remove(coalesceKey)
                                    viewModelScope.launch {
                                        if (connections[host.key] !== active) return@launch
                                        val current = target ?: return@launch
                                        val currentDetail = detail ?: return@launch
                                        val targetThreadId = latest.threadId
                                        val targetHarness = latest.params["harnessId"]?.string
                                        if (current.host == host.key &&
                                            (targetHarness == null || targetHarness == current.harness) &&
                                            (targetThreadId == null || targetThreadId == current.thread)
                                        ) {
                                            detail = currentDetail.applyStreamingDraft(
                                                turnId = latest.params["turnId"]?.string,
                                                itemId = latest.params["itemId"]?.string,
                                                text = latest.params["text"]?.string,
                                                reasoning = latest.params["reasoning"]?.string,
                                                clear = latest.params["clear"]?.boolean == true,
                                            )
                                        }
                                    }
                                }
                            }
                            return@consumeEvents
                        }
                        viewModelScope.launch {
                            if (connections[host.key] !== active) return@launch
                            val current = target
                            val eventThreadId = event.threadId
                            if (event.method in setOf("turn/completed", "turn/finished") &&
                                !eventThreadId.isNullOrBlank() &&
                                (current?.host != host.key || current.thread != eventThreadId)
                            ) {
                                val resolvedHarness = event.params["harnessId"]?.string
                                    ?: threads.firstOrNull { it.canonicalThreadId == eventThreadId }?.harnessId
                                    ?: ""
                                unreadCompletedKeys = unreadCompletedKeys + threadUnreadKey(host.key, resolvedHarness, eventThreadId)
                            }
                            if (current?.host == host.key &&
                                (event.params["harnessId"]?.string == null || event.params["harnessId"]?.string == current.harness) &&
                                (event.threadId == null || event.threadId == current.thread) ||
                                selectedHost?.key == host.key) scheduleEventRefresh()
                        }
                    }
                    if (connections[host.key] === active) delay(250)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (connections[host.key] !== active) return@launch
                    withContext(Dispatchers.Main) {
                        if (selectedHost?.key == host.key && connection === active) {
                            status = "连接中断，正在恢复安全通道…"
                        }
                    }
                    var recovered: HostConnection? = null
                    val backoffs = longArrayOf(1_000L, 2_000L, 4_000L, 8_000L)
                    for (waitMs in backoffs) {
                        delay(waitMs)
                        if (connections[host.key] !== active) return@launch
                        recovered = runCatching { repo.connect(host.key) }.getOrNull()
                        if (recovered != null) break
                    }
                    if (recovered != null && connections.replace(host.key, active, recovered)) {
                        runCatching { active.close() }
                        withContext(Dispatchers.Main) {
                            if (selectedHost?.key == host.key) {
                                val run = generation
                                connection = recovered
                                capabilities = recovered.capabilities
                                harnesses = recovered.capabilities.harnesses
                                status = "安全连接已恢复，正在读取设备状态…"
                                sampleTransportEvidence()
                                startEvidenceTicker(host, recovered, run)
                                listThreads()
                                refreshThread()
                                listPending()
                            }
                        }
                        startReader(host, recovered)
                        return@launch
                    }
                    recovered?.let { runCatching { it.close() } }
                    if (connections.remove(host.key, active)) {
                        runCatching { active.close() }
                        withContext(Dispatchers.Main) {
                            if (selectedHost?.key == host.key && (connection == null || connection === active)) {
                                connection = null
                                transportEvidence = null
                                loading = false
                                evidenceTicker?.cancel()
                                status = "设备连接中断，请点击刷新或等待网络恢复后重连。"
                            }
                        }
                    }
                    return@launch
                }
            }
        }
    }

    private fun scheduleEventRefresh() {
        val now = System.currentTimeMillis()
        val elapsed = now - lastEventRefreshAt
        if (elapsed >= 500L) {
            lastEventRefreshAt = now
            eventRefresh?.cancel()
            eventRefresh = viewModelScope.launch {
                listThreads()
                refreshThread()
                listPending()
            }
        } else if (eventRefresh?.isActive != true) {
            val remaining = (500L - elapsed).coerceAtLeast(150L)
            eventRefresh = viewModelScope.launch {
                delay(remaining)
                lastEventRefreshAt = System.currentTimeMillis()
                listThreads()
                refreshThread()
                listPending()
            }
        }
    }

    private fun mutate(
        method: LinkInvokeMethod,
        owner: Target,
        run: Long,
        prepare: () -> JsonValue? = { null },
        onSuccess: () -> Unit = {},
        onSuccessWithResult: ((JsonValue) -> Unit)? = null,
        operation: (String, JsonValue?) -> JsonValue,
    ): Job? {
        if (busy || unknown) return null
        val active = connection ?: return null
        if (connections[owner.host] !== active) return null
        val host = selectedHost?.takeIf { it.key == owner.host } ?: pairedHosts.singleOrNull { it.key == owner.host } ?: return null
        val requestId = UUID.randomUUID().toString()
        val ticket = Uncertain(method.name, requestId, System.currentTimeMillis())
        busy = true
        status = null
        return viewModelScope.launch {
            var recorded = false
            var preparedValue: JsonValue? = null
            try {
                val result = withContext(Dispatchers.IO) {
                    val prepared = prepare()
                    preparedValue = prepared
                    repo.putUiState(uncertainKey(owner.host), obj(
                        "method" to str(ticket.method), "requestId" to str(ticket.requestId), "createdAt" to num(ticket.at),
                    ))
                    uncertain[owner.host] = ticket
                    recorded = true
                    val out = operation(requestId, prepared)
                    repo.removeUiState(uncertainKey(owner.host))
                    uncertain.remove(owner.host)
                    out
                }
                if (run == generation) {
                    unknown = false
                    canConfirm = false
                    threadLockedConflict = false
                    if (status == null) status = "设备已确认操作。"
                    onSuccess()
                    onSuccessWithResult?.invoke(result)
                    listThreads()
                    refreshThread()
                }
            } catch (cancelled: CancellationException) {
                if (recorded) markUncertain(host, ticket)
                throw cancelled
            } catch (error: Exception) {
                val definiteClientRejection = error is HostError && error.status in 400..499 && error.code != "link_outcome_unknown"
                if (definiteClientRejection) {
                    withContext(Dispatchers.IO) {
                        repo.removeUiState(uncertainKey(owner.host))
                        uncertain.remove(owner.host)
                        active.removeUploads(preparedValue)
                    }
                    val locked = (error as HostError).code == "link_thread_locked" ||
                        error.serverMessage?.contains("already has an active writer", ignoreCase = true) == true
                    if (run == generation) {
                        if (locked && owner.thread != null) {
                            threadLockedConflict = true
                            status = null
                        } else {
                            status = error.message ?: "设备拒绝了此操作。"
                        }
                    }
                } else if (recorded) {
                    markUncertain(host, ticket)
                    if (run == generation) status = "操作结果尚未确认。刷新并核对设备状态后再清除此提示。"
                } else if (run == generation) {
                    status = "尚未提交操作。请确认设备连接后重试。"
                }
            } finally {
                busy = false
            }
        }
    }

    private fun markUncertain(host: HostRef, ticket: Uncertain) {
        uncertain[host.key] = ticket
        if (selectedHost?.key == host.key) {
            unknown = true
            canConfirm = false
        }
        viewModelScope.launch(Dispatchers.IO) {
            repo.putUiState(uncertainKey(host.key), obj(
                "method" to str(ticket.method), "requestId" to str(ticket.requestId), "createdAt" to num(ticket.at),
            ))
        }
    }

    private fun loadDraft() {
        val active = target ?: return
        val run = generation
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) { repo.uiState(draftKey(active))?.get("text")?.string.orEmpty() }
            if (run == generation && target == active) draft = text
        }
    }

    private fun saveDraft() {
        val active = target ?: return
        val text = draft
        val key = draftKey(active)
        viewModelScope.launch(Dispatchers.IO) {
            if (text.isEmpty()) repo.removeUiState(key) else repo.putUiState(key, obj("text" to str(text)))
        }
    }

    private fun scheduleDraftSave() {
        val active = target ?: return
        val text = draft
        val key = draftKey(active)
        draftsSaving[key]?.cancel()
        draftsSaving[key] = viewModelScope.launch(Dispatchers.IO) {
            delay(300)
            if (text.isEmpty()) repo.removeUiState(key) else repo.putUiState(key, obj("text" to str(text)))
            draftsSaving.remove(key)
        }
    }

    private fun payload(active: Target, threadId: String, vararg rest: Pair<String, JsonValue>) =
        obj("harnessId" to active.harness.takeUnless { capabilities?.legacyStudio == true }?.let(::str),
            "threadId" to str(threadId), *rest)

    private fun activeTurn(thread: CanonicalThread?): String? {
        val rows = arrayValues(thread?.snapshot?.get("turns"))
        val active = rows.lastOrNull {
            val status = it["status"]
            status?.string in setOf("inProgress", "running") || status?.get("type")?.string in setOf("inProgress", "running")
        }
        return active?.get("id")?.string
    }

    private fun arrayValues(value: JsonValue?): List<JsonValue> =
        (value as? JsonValue.Array)?.values ?: (value?.get("data") as? JsonValue.Array)?.values.orEmpty()

    private fun sameRequest(left: JsonValue, right: JsonValue) =
        left["id"] == right["id"] && left["harnessId"] == right["harnessId"] && left["method"] == right["method"]

    private fun cache(key: String) = caches.computeIfAbsent(key) { repo.threadCache.owner(it) }
    private fun isUncertain(host: String) = uncertain.containsKey(host)
    private fun draftKey(owner: Target) = owner.host + ":draft:" + owner.harness + ":" + (owner.thread ?: "@new")
    private fun uncertainKey(host: String) = "$host:unknown"

    fun scrollIdentity() = scrollKey

    private fun resetSelection() {
        releaseIdleThread(target)
        generation++
        connectJob?.cancel()
        evidenceTicker?.cancel()
        selectedHost = null
        selectedHarness = null
        selectedFilterId = null
        target = null
        composingNew = false
        connection = null
        capabilities = null
        harnesses = emptyList()
        threads = emptyList()
        detail = null
        pending = emptyList()
        hostPending = emptyList()
        rebuildGlobalPending()
        draft = ""
        unknown = false
        canConfirm = false
        threadLockedConflict = false
        showArchived = false
        transientListFailures = 0
        transientPendingFailures = 0
        transportEvidence = null
        loading = false
        status = null
    }

    private companion object {
        const val MAX_MEMORY_SNAPSHOTS = 24
    }

    override fun onCleared() {
        runCatching { networkObserver.close() }
        connectJob?.cancel()
        evidenceTicker?.cancel()
        draftCoalesceJobs.values.forEach(Job::cancel)
        draftCoalesceJobs.clear()
        pendingDraftEvents.clear()
        readers.values.forEach(Job::cancel)
        connections.values.forEach(Closeable::close)
        connections.clear()
        super.onCleared()
    }
}
