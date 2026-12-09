package cn.onepersonlab.opl.link.transport

import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.RemoteWire
import java.io.IOException

/** The UI keeps one account controller per repository and calls it from an IO worker. */
class GatewayAccount(private val repo: LinkRepository) {
    private val api = GatewayApi(repo.ok)
    private var challenge: String? = null
    private var grant: IssuedGrant? = null
    private var directory = emptyList<GatewayHost>()

    @get:Synchronized val verificationPending: Boolean get() = challenge != null

    @Synchronized fun cancelVerification() { challenge = null }

    @Synchronized fun profile(): GatewayProfile? = stored()?.profile

    @Synchronized fun refreshAccountSummary(): Pair<GatewayProfile, GatewayUsageSummary>? {
        val active = stored() ?: return null
        val freshSession = if (active.expiresAt in 1..(System.currentTimeMillis() + 60_000)) {
            refresh(active)
        } else active
        val isOidc = freshSession.authKind == "oidc"
        val (profile, usage) = try {
            api.accountSummary(freshSession.access, isOidc = isOidc)
        } catch (error: GatewayHttpError) {
            if (error.status != 401) throw error
            val renewed = refresh(freshSession)
            api.accountSummary(renewed.access, isOidc = renewed.authKind == "oidc")
        }
        val latest = stored() ?: freshSession
        val resolvedProfile = if (profile.id.isBlank() || profile.email.isBlank()) latest.profile else profile
        save(Session(resolvedProfile, latest.access, latest.refresh, latest.expiresAt, latest.scope, latest.authKind))
        return resolvedProfile to usage
    }

    @Synchronized fun beginOidc(): GatewayOidcAuthRequest {
        check(stored() == null) { "请先退出当前 OPL Cloud 账号。" }
        challenge = null
        return GatewayApi.beginOidcAuthorization()
    }

    @Synchronized fun completeOidc(callbackUri: String, authReq: GatewayOidcAuthRequest): GatewayProfile {
        check(stored() == null) { "请先退出当前 OPL Cloud 账号。" }
        val parsed = java.net.URI(callbackUri)
        val params = parsed.rawQuery.orEmpty().split('&').mapNotNull { entry ->
            val idx = entry.indexOf('=')
            if (idx <= 0) null else java.net.URLDecoder.decode(entry.substring(0, idx), "UTF-8") to
                java.net.URLDecoder.decode(entry.substring(idx + 1), "UTF-8")
        }.toMap()
        if (!params["error"].isNullOrBlank()) {
            throw GatewayError("已取消 OPL Cloud 登录授权。")
        }
        val code = params["code"]?.trim().orEmpty()
        val state = params["state"]?.trim().orEmpty()
        if (code.isEmpty() || state != authReq.state) {
            throw GatewayError("登录请求状态校验未通过，请重新登录。")
        }
        val tokenValue = api.exchangeOidcCode(code, authReq.codeVerifier, authReq.redirectUri, authReq.clientId)
        val access = GatewayApi.token(tokenValue, "access_token")
        val refreshToken = runCatching { GatewayApi.token(tokenValue, "refresh_token") }.getOrDefault("")
        val expiresAt = tokenValue["expires_in"]?.let {
            val seconds = RemoteWire.integer(it, 1, (Long.MAX_VALUE - System.currentTimeMillis()) / 1000)
            System.currentTimeMillis() + seconds * 1000
        } ?: 0L
        val profile = api.oidcIdentity(access)
        save(Session(profile, access, refreshToken, expiresAt, null, "oidc"))
        challenge = null
        grant = null
        directory = emptyList()
        return profile
    }

    @Synchronized fun login(email: String, password: String): GatewayLoginResult {
        check(stored() == null) { "请先退出当前 OPL 账号。" }
        require(email.isNotBlank() && password.isNotEmpty()) { "请输入邮箱和密码。" }
        challenge = null
        val value = try {
            api.login(email, password)
        } catch (error: GatewayHttpError) {
            if (error.status == 401 || error.status == 400) throw GatewayError("登录失败，请核对邮箱和密码。")
            throw error
        }
        if (value["requires_2fa"]?.boolean == true) {
            challenge = GatewayApi.token(value, "temp_token", 1)
            return GatewayLoginResult.VerificationRequired
        }
        return GatewayLoginResult.SignedIn(finishLogin(value))
    }

    @Synchronized fun verify(code: String): GatewayProfile {
        check(stored() == null) { "请先退出当前 OPL 账号。" }
        val pending = challenge ?: throw GatewayError("请先输入邮箱和密码。")
        val value = try {
            api.verify(pending, code)
        } catch (error: GatewayHttpError) {
            if (error.status == 401 || error.status == 400) throw GatewayError("验证码无效，请核对后重试。")
            throw error
        }
        return finishLogin(value)
    }

    private fun finishLogin(value: JsonValue): GatewayProfile {
        val profile = api.identity(GatewayApi.token(value, "access_token"))
        save(credentials(value, profile, null))
        challenge = null
        grant = null
        directory = emptyList()
        return profile
    }

    @Synchronized fun hosts(): List<GatewayHost> {
        directory = emptyList()
        val active = requireSession()
        val issued = relayGrant(active)
        val result = try {
            api.directory(issued)
        } catch (error: GatewayHttpError) {
            if (error.status != 401) throw error
            grant = null
            val renewed = requireSession()
            api.directory(relayGrant(renewed))
        }
        val (scope, entries) = result
        val renewed = requireSession()
        check(renewed.scope == null || renewed.scope == scope) { "当前账号的设备目录身份发生变化，请重新登录。" }
        if (renewed.scope == null) save(renewed.withScope(scope))
        directory = entries
        return entries
    }

    @Synchronized fun lastDirectory(): List<GatewayHost> = directory

    @Synchronized fun syncDiscoveredHosts(discovered: List<GatewayHost> = directory): List<HostRef> {
        val active = stored() ?: return repo.hosts()
        if (discovered.isEmpty()) return repo.hosts()
        val existingKeys = repo.hosts().map { it.key }.toSet()
        for (host in discovered) {
            if (!host.online) continue
            if (active.scope != null && active.scope != host.scope) continue
            val discoveredKey = PairedHost.keyFor(host.scope, host.hostId, true)
            val qrKey = PairedHost.keyFor(host.scope, host.hostId, false)
            if (discoveredKey in existingKeys || qrKey in existingKeys) continue
            runCatching { enroll(host) }
        }
        return repo.hosts()
    }

    @Synchronized fun enroll(host: GatewayHost): HostRef {
        val active = requireSession()
        check(active.scope == host.scope && host.online && host in directory) { "请刷新设备目录后重试。" }
        return repo.enrollDiscovered(host.scope, host.hostId, host.pinnedKey, relayGrant(active).value, host.platform.orEmpty())
    }

    @Synchronized fun signOut() {
        val active = stored()
        challenge = null
        grant = null
        directory = emptyList()
        if (active == null) return
        var revocationFailed = false
        try {
            active.scope?.let { repo.endDiscoveredSessions(it) }
        } catch (_: Exception) {
            revocationFailed = true
        }
        repo.vault.remove(SESSION_KEY)
        if (active.authKind != "oidc" && active.refresh.isNotEmpty()) {
            try {
                api.logout(active.access, active.refresh)
            } catch (_: Exception) {
                revocationFailed = true
            }
        }
        if (revocationFailed) throw GatewayError("已退出本机账号，部分远程会话的撤销结果待确认。")
    }

    private fun relayGrant(session: Session): IssuedGrant {
        val now = System.currentTimeMillis()
        grant?.takeIf { it.expiresAt > now + 30_000 }?.let { return it }
        val active = if (session.expiresAt in 1..(now + 60_000)) refresh(session) else session
        api.grant(active.profile.id, active.access)?.let {
            grant = it
            return it
        }
        val fallbackUntil = if (active.expiresAt > now) minOf(active.expiresAt, now + 60_000L) else now + 60_000L
        return IssuedGrant(active.access, fallbackUntil)
    }

    private fun refresh(session: Session): Session {
        val next = if (session.authKind == "oidc") {
            if (session.refresh.isEmpty()) throw GatewayError("OPL Cloud 登录已过期，请重新登录。")
            val refreshed = api.refreshOidc(session.refresh)
            val access = GatewayApi.token(refreshed, "access_token")
            val rotatedRefresh = runCatching { GatewayApi.token(refreshed, "refresh_token") }.getOrDefault(session.refresh)
            val expiresAt = refreshed["expires_in"]?.let {
                val seconds = RemoteWire.integer(it, 1, (Long.MAX_VALUE - System.currentTimeMillis()) / 1000)
                System.currentTimeMillis() + seconds * 1000
            } ?: 0L
            Session(session.profile, access, rotatedRefresh, expiresAt, session.scope, "oidc")
        } else {
            credentials(api.refresh(session.refresh), session.profile, session.scope, session.authKind)
        }
        save(next)
        return next
    }

    private class Session(
        val profile: GatewayProfile,
        val access: String,
        val refresh: String,
        val expiresAt: Long,
        val scope: String?,
        val authKind: String? = null,
    ) {
        fun withScope(value: String) = Session(profile, access, refresh, expiresAt, value, authKind)
    }

    private fun credentials(value: JsonValue, profile: GatewayProfile, scope: String?, authKind: String? = null): Session {
        val expiresAt = value["expires_in"]?.let {
            val seconds = RemoteWire.integer(it, 1, (Long.MAX_VALUE - System.currentTimeMillis()) / 1000)
            System.currentTimeMillis() + seconds * 1000
        } ?: 0L
        return Session(profile, GatewayApi.token(value, "access_token"), GatewayApi.token(value, "refresh_token"), expiresAt, scope, authKind)
    }

    private fun save(session: Session) {
        repo.vault.put(SESSION_KEY, obj(
            "id" to str(session.profile.id),
            "email" to str(session.profile.email),
            "displayName" to session.profile.displayName.takeIf { it.isNotBlank() }?.let(::str),
            "balance" to session.profile.balance?.let { JsonValue.Number(java.math.BigDecimal.valueOf(it)) },
            "currency" to str(session.profile.currency),
            "access" to str(session.access),
            "refresh" to str(session.refresh),
            "expiresAt" to num(session.expiresAt),
            "scope" to session.scope?.let(::str),
            "authKind" to session.authKind?.let(::str),
        ))
    }

    private fun stored(): Session? = repo.vault.get(SESSION_KEY)?.let {
        val profile = GatewayProfile(
            id = it.text("id"),
            email = it.text("email"),
            displayName = it["displayName"]?.string?.trim().orEmpty(),
            balance = (it["balance"] as? JsonValue.Number)?.value?.toDouble(),
            currency = it["currency"]?.string?.trim()?.takeIf { c -> c.isNotEmpty() } ?: "USD",
        )
        val authKind = it["authKind"]?.string?.trim()?.takeIf { k -> k.isNotEmpty() }
        val refreshTok = if (authKind == "oidc") it["refresh"]?.string.orEmpty() else GatewayApi.token(it, "refresh")
        Session(
            profile = profile,
            access = GatewayApi.token(it, "access"),
            refresh = refreshTok,
            expiresAt = RemoteWire.integer(it["expiresAt"]),
            scope = it["scope"]?.string,
            authKind = authKind,
        )
    }

    private fun requireSession(): Session = stored() ?: throw GatewayError("请先登录 OPL 账号。")

    companion object {
        private const val SESSION_KEY = "gateway:current"
    }
}
