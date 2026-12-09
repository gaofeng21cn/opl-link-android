package cn.onepersonlab.opl.link.transport

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.RemoteWire
import okhttp3.Authenticator
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

data class AppReleaseInfo(
    val tag: String,
    val version: String,
    val assetName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val expectedSha256: String?,
    val notes: String,
    val prerelease: Boolean,
    val fallbackDownloadUrl: String? = null,
    val sourceLabel: String = AppUpdater.sourceLabelForUrl(downloadUrl),
)

sealed interface AppUpdateCheckResult {
    data class UpdateAvailable(val currentVersion: String, val release: AppReleaseInfo) : AppUpdateCheckResult
    data class UpToDate(val currentVersion: String, val latestTag: String?) : AppUpdateCheckResult
}

sealed interface AppInstallLaunchResult {
    data object LaunchedInstaller : AppInstallLaunchResult
    data class NeedsInstallPermission(val settingsIntent: Intent) : AppInstallLaunchResult
}

internal data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preTag: String?,
    val preNumber: Int?,
) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int {
        compareValues(major, other.major).let { if (it != 0) return it }
        compareValues(minor, other.minor).let { if (it != 0) return it }
        compareValues(patch, other.patch).let { if (it != 0) return it }
        val thisPre = preTag
        val otherPre = other.preTag
        if (thisPre == null && otherPre == null) return 0
        if (thisPre == null) return 1
        if (otherPre == null) return -1
        thisPre.compareTo(otherPre).let { if (it != 0) return it }
        return compareValues(preNumber ?: 0, other.preNumber ?: 0)
    }

    companion object {
        private val PATTERN = Regex("^(?:android-)?v?(\\d+)\\.(\\d+)\\.(\\d+)(?:-([A-Za-z]+)(?:\\.(\\d+))?)?$")

        fun parse(raw: String): SemVer? {
            val match = PATTERN.matchEntire(raw.trim()) ?: return null
            return SemVer(
                major = match.groupValues[1].toIntOrNull() ?: return null,
                minor = match.groupValues[2].toIntOrNull() ?: return null,
                patch = match.groupValues[3].toIntOrNull() ?: return null,
                preTag = match.groupValues[4].takeIf { it.isNotEmpty() }?.lowercase(Locale.ROOT),
                preNumber = match.groupValues[5].toIntOrNull(),
            )
        }
    }
}

/**
 * Self-contained APK OTA updater for GitHub Releases (`base` remote companion APK).
 * Enforces an HTTPS-only GitHub host allowlist, optional SHA-256 verification, and
 * strict signing-certificate pinning before handing off to Android's package installer.
 */
class AppUpdater internal constructor(
    private val context: Context,
    private val distributionFlavor: String,
    private val currentVersionName: String,
    private val currentVersionCode: Long,
    private val debugBuild: Boolean,
    private val apkUriProvider: (File) -> Uri,
    client: OkHttpClient,
) {
    constructor(
        context: Context,
        distributionFlavor: String,
        currentVersionName: String,
        currentVersionCode: Long,
        debugBuild: Boolean,
        apkUriProvider: (File) -> Uri,
    ) : this(
        context,
        distributionFlavor,
        currentVersionName,
        currentVersionCode,
        debugBuild,
        apkUriProvider,
        defaultClient(),
    )
    private val appContext = context.applicationContext
    private val http = client.newBuilder()
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .authenticator(Authenticator.NONE)
        .callTimeout(10, TimeUnit.MINUTES)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            requireAllowlistedHttpsUrl(request.url.toString())
            chain.proceed(request)
        }
        .build()

    fun cleanupCache() {
        val dir = updatesDir()
        if (!dir.isDirectory) return
        dir.listFiles().orEmpty().forEach { file ->
            if (file.isFile && (file.name.endsWith(".part") || file.name.endsWith(".apk"))) {
                file.delete()
            }
        }
    }

    fun checkForUpdate(includePrereleases: Boolean = true): AppUpdateCheckResult {
        val expectedAsset = expectedAssetName(distributionFlavor)
        val currentSemVer = SemVer.parse(currentVersionName)
        var best: Pair<SemVer, AppReleaseInfo>? = null
        var latestTagSeen: String? = null
        var succeededAny = false
        var lastError: Throwable? = null

        val mirrorResult = runCatching {
            checkRepoViaFeeds(
                repo = PRIMARY_REPO,
                atomUrl = "$MIRROR_BASE_URL/feeds/opl-link-android/releases.atom",
                expandedAssetsBaseUrl = "$MIRROR_BASE_URL/feeds/opl-link-android/expanded_assets",
                downloadBaseUrl = "$MIRROR_BASE_URL/link-android-releases",
                fallbackDownloadBaseUrl = "https://github.com/$PRIMARY_REPO/releases/download",
                sourceLabel = SOURCE_MIRROR,
                includePrereleases = includePrereleases,
                expectedAsset = expectedAsset,
            )
        }
        if (mirrorResult.isSuccess) {
            val (seenTag, candidatePair) = mirrorResult.getOrThrow()
            if (seenTag != null) latestTagSeen = seenTag
            if (candidatePair != null) {
                succeededAny = true
                best = candidatePair
            }
        } else {
            lastError = mirrorResult.exceptionOrNull()
        }

        if (best == null) {
            for (repo in REPOS) {
                val apiUrl = "https://api.github.com/repos/$repo/releases?per_page=15"
                val apiResult = runCatching {
                    val body = fetchAllowlistedBytes(
                        url = apiUrl,
                        accept = "application/vnd.github+json",
                        apiHeaders = true,
                        limitBytes = MAX_API_BYTES,
                        errorPrefix = "检查更新失败",
                    )
                    val decoded = RemoteWire.decode(body, MAX_API_BYTES)
                    (decoded as? JsonValue.Array)?.values ?: throw IOException("更新目录格式无效。")
                }
                if (apiResult.isSuccess) {
                    succeededAny = true
                    for (entry in apiResult.getOrThrow()) {
                        if (entry["draft"]?.boolean == true) continue
                        val prerelease = entry["prerelease"]?.boolean == true
                        if (!includePrereleases && prerelease) continue
                        val tag = entry["tag_name"]?.string?.trim().orEmpty()
                        val semVer = SemVer.parse(tag) ?: continue
                        if (latestTagSeen == null) latestTagSeen = tag
                        val assetList = (entry["assets"] as? JsonValue.Array)?.values.orEmpty()
                        val targetAsset = assetList.firstOrNull { it["name"]?.string == expectedAsset } ?: continue
                        val downloadUrl = targetAsset["browser_download_url"]?.string.orEmpty()
                        if (runCatching { requireAllowlistedHttpsUrl(downloadUrl) }.isFailure) continue
                        val size = (targetAsset["size"] as? JsonValue.Number)?.value?.toLong() ?: 0L
                        if (size <= 0L || size > MAX_APK_BYTES) continue
                        val digest = parseSha256Digest(targetAsset["digest"]?.string)
                            ?: findChecksumFromAssetList(http, assetList, expectedAsset)
                        val mirrorFallback = if (repo == PRIMARY_REPO && tag.isNotBlank()) {
                            "$MIRROR_BASE_URL/link-android-releases/$tag/$expectedAsset".takeIf { it != downloadUrl }
                        } else null
                        val info = AppReleaseInfo(
                            tag = tag,
                            version = formatVersion(semVer),
                            assetName = expectedAsset,
                            downloadUrl = downloadUrl,
                            sizeBytes = size,
                            expectedSha256 = digest,
                            notes = entry["body"]?.string.orEmpty().trim(),
                            prerelease = prerelease,
                            fallbackDownloadUrl = mirrorFallback,
                            sourceLabel = SOURCE_GITHUB,
                        )
                        if (best == null || semVer > best.first) {
                            best = semVer to info
                        }
                    }
                } else {
                    lastError = apiResult.exceptionOrNull()
                    val atomResult = runCatching {
                        checkRepoViaAtom(repo, includePrereleases, expectedAsset)
                    }
                    if (atomResult.isSuccess) {
                        succeededAny = true
                        val (seenTag, candidatePair) = atomResult.getOrThrow()
                        if (latestTagSeen == null && seenTag != null) latestTagSeen = seenTag
                        if (candidatePair != null && (best == null || candidatePair.first > best.first)) {
                            best = candidatePair
                        }
                    } else if (lastError == null) {
                        lastError = atomResult.exceptionOrNull()
                    }
                }
            }
        }
        if (!succeededAny && lastError != null) throw lastError
        val candidate = best ?: return AppUpdateCheckResult.UpToDate(currentVersionName, latestTagSeen)
        val isNewer = isCandidateNewer(currentSemVer, currentVersionName, candidate.first, candidate.second.tag)
        return if (isNewer) {
            AppUpdateCheckResult.UpdateAvailable(currentVersionName, candidate.second)
        } else {
            AppUpdateCheckResult.UpToDate(currentVersionName, candidate.second.tag)
        }
    }

    private fun checkRepoViaAtom(
        repo: String,
        includePrereleases: Boolean,
        expectedAsset: String,
    ): Pair<String?, Pair<SemVer, AppReleaseInfo>?> = checkRepoViaFeeds(
        repo = repo,
        atomUrl = "https://github.com/$repo/releases.atom",
        expandedAssetsBaseUrl = "https://github.com/$repo/releases/expanded_assets",
        downloadBaseUrl = "https://github.com/$repo/releases/download",
        fallbackDownloadBaseUrl = if (repo == PRIMARY_REPO) "$MIRROR_BASE_URL/link-android-releases" else null,
        sourceLabel = SOURCE_GITHUB,
        includePrereleases = includePrereleases,
        expectedAsset = expectedAsset,
    )

    private fun checkRepoViaFeeds(
        repo: String,
        atomUrl: String,
        expandedAssetsBaseUrl: String,
        downloadBaseUrl: String,
        fallbackDownloadBaseUrl: String?,
        sourceLabel: String,
        includePrereleases: Boolean,
        expectedAsset: String,
    ): Pair<String?, Pair<SemVer, AppReleaseInfo>?> {
        val atomXml = fetchAllowlistedBytes(
            url = atomUrl,
            accept = "application/atom+xml, application/xml, text/xml",
            apiHeaders = false,
            limitBytes = MAX_CHECKSUMS_BYTES,
            errorPrefix = "检查更新失败",
        ).toString(Charsets.UTF_8)
        val tags = parseAtomReleaseTags(atomXml, repo)
        val parsed = tags.mapNotNull { tag ->
            val semVer = SemVer.parse(tag) ?: return@mapNotNull null
            if (!includePrereleases && semVer.preTag != null) return@mapNotNull null
            semVer to tag
        }.sortedByDescending { it.first }
        val latestSeen = parsed.firstOrNull()?.second
        for ((semVer, tag) in parsed.take(6)) {
            val expandedUrl = "$expandedAssetsBaseUrl/$tag"
            val html = runCatching {
                fetchAllowlistedBytes(
                    url = expandedUrl,
                    accept = "text/html",
                    apiHeaders = false,
                    limitBytes = MAX_CHECKSUMS_BYTES,
                    errorPrefix = "读取发行资产失败",
                ).toString(Charsets.UTF_8)
            }.getOrNull() ?: continue
            val names = parseExpandedAssetNames(html, repo, tag)
            if (expectedAsset !in names) continue
            val downloadUrl = "$downloadBaseUrl/$tag/$expectedAsset"
            if (runCatching { requireAllowlistedHttpsUrl(downloadUrl) }.isFailure) continue
            val fallbackUrl = fallbackDownloadBaseUrl?.let { "$it/$tag/$expectedAsset" }
                ?.takeIf { it != downloadUrl && runCatching { requireAllowlistedHttpsUrl(it) }.isSuccess }
            val sha = if ("SHA256SUMS.txt" in names) {
                val sumsUrl = "$downloadBaseUrl/$tag/SHA256SUMS.txt"
                runCatching {
                    val text = fetchAllowlistedBytes(
                        url = sumsUrl,
                        accept = "text/plain",
                        apiHeaders = false,
                        limitBytes = MAX_CHECKSUMS_BYTES,
                        errorPrefix = "读取校验摘要失败",
                    ).toString(Charsets.UTF_8)
                    parseChecksumFromText(text, expectedAsset)
                }.getOrNull()
            } else null
            val info = AppReleaseInfo(
                tag = tag,
                version = formatVersion(semVer),
                assetName = expectedAsset,
                downloadUrl = downloadUrl,
                sizeBytes = 0L,
                expectedSha256 = sha,
                notes = "",
                prerelease = semVer.preTag != null,
                fallbackDownloadUrl = fallbackUrl,
                sourceLabel = sourceLabel,
            )
            return latestSeen to (semVer to info)
        }
        return latestSeen to null
    }

    private fun fetchAllowlistedBytes(
        url: String,
        accept: String,
        apiHeaders: Boolean,
        limitBytes: Int,
        errorPrefix: String,
    ): ByteArray {
        requireAllowlistedHttpsUrl(url)
        val builder = Request.Builder()
            .url(url)
            .header("Accept", accept)
            .header("User-Agent", "opl-link-android/$currentVersionName")
        if (apiHeaders) builder.header("X-GitHub-Api-Version", "2022-11-28")
        return http.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("$errorPrefix（HTTP ${response.code}）。")
            val source = response.body?.source() ?: throw IOException("更新服务响应为空。")
            if (source.request(limitBytes + 1L)) throw IOException("更新元数据超出大小限制。")
            source.readByteArray()
        }
    }

    fun downloadAndVerify(
        release: AppReleaseInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): File {
        requireAllowlistedHttpsUrl(release.downloadUrl)
        require(release.assetName == expectedAssetName(distributionFlavor)) { "安装包变体不匹配。" }
        val dir = updatesDir().apply { mkdirs() }
        val safeTag = release.tag.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(dir, "$safeTag-${release.assetName}")
        val part = File(dir, "$safeTag-${release.assetName}.part")
        dir.listFiles().orEmpty().forEach { file ->
            if (file.isFile && file.name != part.name && file.name != target.name) {
                file.delete()
            }
        }
        val expectedSha = release.expectedSha256
        if (expectedSha == null) {
            part.delete()
        }
        val urls = listOfNotNull(release.downloadUrl, release.fallbackDownloadUrl).distinct()
        var actualSha: String? = null
        var lastError: Throwable? = null
        for (url in urls) {
            val attempt = runCatching {
                downloadApkWithResume(url, part, release, expectedSha != null, onProgress)
            }
            if (attempt.isSuccess) {
                actualSha = attempt.getOrThrow()
                break
            }
            lastError = attempt.exceptionOrNull()
        }
        val resolvedSha = actualSha ?: throw (lastError ?: IOException("下载更新失败。"))
        try {
            expectedSha?.let { expected ->
                require(resolvedSha.equals(expected, ignoreCase = true)) { "更新包 SHA-256 校验失败。" }
            }
            verifyDownloadedApkArchive(part)
            if (target.exists()) target.delete()
            check(part.renameTo(target)) { "保存已验证的安装包失败。" }
            return target
        } catch (error: Throwable) {
            part.delete()
            throw error
        }
    }

    private fun downloadApkWithResume(
        url: String,
        part: File,
        release: AppReleaseInfo,
        allowResume: Boolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        repeat(2) { attempt ->
            digest.reset()
            val offset = if (allowResume && part.isFile && part.length() in 1L until MAX_APK_BYTES) {
                if (release.sizeBytes > 0L && part.length() >= release.sizeBytes) 0L else part.length()
            } else 0L
            val builder = Request.Builder()
                .url(url)
                .header("Accept", "application/octet-stream")
                .header("Accept-Encoding", "identity")
                .header("User-Agent", "opl-link-android/$currentVersionName")
            if (offset > 0L) {
                builder.header("Range", "bytes=$offset-")
            }
            var retryWithoutRange = false
            var resultSha: String? = null
            http.newCall(builder.build()).execute().use { response ->
                val code = response.code
                if (code == 416 && attempt == 0) {
                    part.delete()
                    retryWithoutRange = true
                    return@use
                }
                if (code != 200 && code != 206) throw IOException("下载更新失败（HTTP $code）。")
                val body = response.body ?: throw IOException("更新安装包内容为空。")
                val isResumed = offset > 0L && code == 206
                val contentLength: Long
                if (isResumed) {
                    contentLength = parseContentRangeTotal(response.header("Content-Range"), offset)
                        ?: throw IOException("断点续传响应范围异常。")
                    hashFileIntoDigest(part, digest)
                } else {
                    contentLength = body.contentLength().takeIf { it > 0L } ?: release.sizeBytes
                    require(contentLength in 1L..MAX_APK_BYTES) { "更新包体积异常。" }
                }

                body.byteStream().use { input ->
                    FileOutputStream(part, isResumed).use { output ->
                        val buffer = ByteArray(128 * 1024)
                        var total = if (isResumed) offset else 0L
                        var lastEmitNs = System.nanoTime()
                        onProgress(total, contentLength)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            require(total <= MAX_APK_BYTES) { "更新包超过允许大小。" }
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                            val nowNs = System.nanoTime()
                            if (nowNs - lastEmitNs >= 100_000_000L || total == contentLength) {
                                onProgress(total, contentLength)
                                lastEmitNs = nowNs
                            }
                        }
                        output.fd.sync()
                        require(release.sizeBytes <= 0L || total == release.sizeBytes) {
                            "下载大小不匹配（已下载 $total，预期 ${release.sizeBytes}）。"
                        }
                    }
                }
                resultSha = digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
            }
            if (!retryWithoutRange) return requireNotNull(resultSha)
        }
        throw IOException("应用更新断点续传失败（HTTP 416）。")
    }

    private fun hashFileIntoDigest(file: File, digest: MessageDigest) {
        val buffer = ByteArray(128 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
    }

    fun launchInstaller(apkFile: File): AppInstallLaunchResult {
        require(apkFile.isFile) { "安装包不存在。" }
        verifyDownloadedApkArchive(apkFile)
        if (!appContext.packageManager.canRequestPackageInstalls()) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${appContext.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return AppInstallLaunchResult.NeedsInstallPermission(intent)
        }
        val uri = apkUriProvider(apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        appContext.startActivity(installIntent)
        return AppInstallLaunchResult.LaunchedInstaller
    }

    private fun verifyDownloadedApkArchive(apkFile: File) {
        val pm = appContext.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            ?: throw SecurityException("无法解析下载的安装包。")
        require(archiveInfo.packageName == appContext.packageName) {
            "更新包标识不匹配：${archiveInfo.packageName}"
        }
        val nextCode = archiveInfo.longVersionCode
        require(nextCode >= currentVersionCode) {
            "拒绝降级安装包（versionCode $nextCode < 当前 $currentVersionCode）。"
        }
        val archiveSigners = extractSignerSha256(archiveInfo)
        require(archiveSigners.isNotEmpty()) { "更新包缺少签名证书。" }
        val installedSigners = extractInstalledSignerSha256()
        require(archiveSigners == installedSigners) {
            "更新包签名证书与当前已安装应用不一致。"
        }
        if (!debugBuild) {
            require(archiveSigners == setOf(PINNED_RELEASE_CERT_SHA256)) {
                "正式版更新包未通过固定签名证书校验。"
            }
        }
    }

    private fun extractInstalledSignerSha256(): Set<String> {
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.packageManager.getPackageInfo(
                appContext.packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageInfo(appContext.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        }
        return extractSignerSha256(pkgInfo)
    }

    private fun extractSignerSha256(info: android.content.pm.PackageInfo): Set<String> {
        val signingInfo = info.signingInfo ?: return emptySet()
        val signatures = if (signingInfo.hasMultipleSigners()) {
            signingInfo.apkContentsSigners
        } else {
            signingInfo.signingCertificateHistory
        }.orEmpty()
        return signatures.map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                .joinToString("") { "%02x".format(Locale.ROOT, it) }
        }.toSet()
    }

    private fun updatesDir(): File = File(appContext.cacheDir, "updates")

    companion object {
        internal const val PRIMARY_REPO = "gaofeng21cn/opl-link-android"
        internal const val MIRROR_BASE_URL = "https://dl.medopl.com"
        private const val SOURCE_MIRROR = "dl.medopl.com (香港边缘加速)"
        private const val SOURCE_GITHUB = "GitHub Releases"
        internal val REPOS = listOf(
            PRIMARY_REPO,
            "gaofeng21cn/opl-link-ios",
        )
        internal val RELEASES_API_URLS = REPOS.map {
            "https://api.github.com/repos/$it/releases?per_page=15"
        }
        internal const val PINNED_RELEASE_CERT_SHA256 =
            "06656ff9f6f32d4e42670b3128391a8f6d5d350057ad816e049114b41923e814"
        private const val MAX_API_BYTES = 2 * 1024 * 1024
        private const val MAX_CHECKSUMS_BYTES = 256 * 1024
        private const val MAX_APK_BYTES = 256L * 1024 * 1024
        internal val ALLOWED_GITHUB_HOSTS = setOf(
            "api.github.com",
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "dl.medopl.com",
        )

        internal fun expectedAssetName(@Suppress("UNUSED_PARAMETER") flavor: String): String =
            "app-base-release.apk"

        private fun formatVersion(semVer: SemVer): String =
            "${semVer.major}.${semVer.minor}.${semVer.patch}" +
                (semVer.preTag?.let { "-$it" + (semVer.preNumber?.let { n -> ".$n" } ?: "") } ?: "")

        internal fun parseAtomReleaseTags(xml: String, repo: String): List<String> {
            val pattern = Regex("/${Regex.escape(repo)}/releases/tag/([^\"<\\s?#]+)")
            return pattern.findAll(xml).mapNotNull { match ->
                runCatching { URLDecoder.decode(match.groupValues[1], "UTF-8").trim() }.getOrNull()
                    ?.takeIf { it.isNotEmpty() }
            }.distinct().toList()
        }

        internal fun parseExpandedAssetNames(html: String, repo: String, tag: String): Set<String> {
            val encodedTag = java.net.URLEncoder.encode(tag, "UTF-8").replace("+", "%20")
            val tagPattern = "(?:${Regex.escape(tag)}|${Regex.escape(encodedTag)})"
            val pattern = Regex("/${Regex.escape(repo)}/releases/download/$tagPattern/([^\"<\\s?#]+)")
            return pattern.findAll(html).mapNotNull { match ->
                runCatching { URLDecoder.decode(match.groupValues[1], "UTF-8").trim() }.getOrNull()
                    ?.takeIf { it.isNotEmpty() }
            }.toSet()
        }

        internal fun sourceLabelForUrl(rawUrl: String): String =
            if (runCatching { java.net.URI(rawUrl).host?.equals("dl.medopl.com", ignoreCase = true) }.getOrNull() == true) {
                SOURCE_MIRROR
            } else {
                SOURCE_GITHUB
            }

        internal fun parseContentRangeTotal(header: String?, expectedStart: Long): Long? {
            val trimmed = header?.trim() ?: return null
            val match = Regex("^bytes\\s+(\\d+)-(\\d+)/(\\d+)$", RegexOption.IGNORE_CASE).matchEntire(trimmed)
                ?: return null
            val start = match.groupValues[1].toLongOrNull() ?: return null
            val end = match.groupValues[2].toLongOrNull() ?: return null
            val total = match.groupValues[3].toLongOrNull() ?: return null
            if (start != expectedStart || end < start || total !in 1L..MAX_APK_BYTES) return null
            return total
        }

        internal fun requireAllowlistedHttpsUrl(rawUrl: String) {
            val uri = java.net.URI(rawUrl)
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            val host = uri.host?.lowercase(Locale.ROOT)
            require(scheme == "https" && uri.rawUserInfo == null && host in ALLOWED_GITHUB_HOSTS) {
                "拒绝访问未授权的更新域名：$host"
            }
        }

        internal fun parseSha256Digest(raw: String?): String? {
            val trimmed = raw?.trim()?.lowercase(Locale.ROOT) ?: return null
            val hex = if (trimmed.startsWith("sha256:")) trimmed.removePrefix("sha256:") else trimmed
            return hex.takeIf { it.matches(Regex("^[0-9a-f]{64}$")) }
        }

        internal fun parseChecksumFromText(text: String, assetName: String): String? {
            for (line in text.lineSequence()) {
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                val parts = trimmed.split(Regex("\\s+"), limit = 2)
                if (parts.size != 2) continue
                val digest = parseSha256Digest(parts[0]) ?: continue
                val file = parts[1].removePrefix("*").substringAfterLast('/')
                if (file == assetName) return digest
            }
            return null
        }

        internal fun isCandidateNewer(
            currentSemVer: SemVer?,
            currentVersionName: String,
            candidateSemVer: SemVer,
            candidateTag: String,
        ): Boolean {
            if (currentSemVer == null) {
                return candidateTag.removePrefix("android-").removePrefix("v") != currentVersionName
            }
            if (candidateSemVer > currentSemVer) return true
            // Allow upgrading from 0.3.0-beta.1 to 0.3.0-beta.2, or matching tag with a higher build metadata
            return false
        }

        private fun findChecksumFromAssetList(
            http: OkHttpClient,
            assets: List<JsonValue>,
            targetAssetName: String,
        ): String? {
            val sums = assets.firstOrNull { it["name"]?.string == "SHA256SUMS.txt" } ?: return null
            val url = sums["browser_download_url"]?.string ?: return null
            if (runCatching { requireAllowlistedHttpsUrl(url) }.isFailure) return null
            return runCatching {
                val req = Request.Builder().url(url).build()
                http.newCall(req).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val source = response.body?.source() ?: return@use null
                    if (source.request(MAX_CHECKSUMS_BYTES + 1L)) return@use null
                    parseChecksumFromText(source.readByteArray().toString(Charsets.UTF_8), targetAssetName)
                }
            }.getOrNull()
        }

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder().build()
    }
}
