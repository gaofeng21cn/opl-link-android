package cn.onepersonlab.opl.link.runtime

import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.RemoteWire
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale

data class RuntimeOnlineCandidate(
    val tag: String,
    val manifest: AndroidRuntimeArtifactVerifier.Manifest,
    val manifestBytes: ByteArray,
    val signatureBytes: ByteArray,
    val archiveUrl: String,
    val alreadyInstalled: Boolean,
)

/**
 * Discovers, cryptographically authenticates (pinned Ed25519 SSHSIG), and installs or upgrades
 * the Linux ARM64 Studio runtime directly from GitHub Releases without needing USB.
 */
object RuntimeOnlineUpdater {
    private val RELEASE_APIS = listOf(
        "https://api.github.com/repos/gaofeng21cn/opl-link-android/releases?per_page=10",
        "https://api.github.com/repos/gaofeng21cn/opl-studio/releases?per_page=10",
        "https://api.github.com/repos/gaofeng21cn/opl-link/releases?per_page=10",
    )
    private val ALLOWED_HOSTS = setOf(
        "api.github.com",
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
    )
    private const val MAX_API_BYTES = 2 * 1024 * 1024
    private const val MAX_MANIFEST_BYTES = 64 * 1024
    private const val MAX_SIGNATURE_BYTES = 16 * 1024

    fun checkLatest(currentActive: AndroidRuntimeArtifactVerifier.Manifest?): RuntimeOnlineCandidate? {
        var best: RuntimeOnlineCandidate? = null
        for (apiUrl in RELEASE_APIS) {
            val releases = runCatching { fetchJsonArray(apiUrl) }.getOrNull() ?: continue
            for (release in releases) {
                if (release["draft"]?.boolean == true) continue
                val tag = release["tag_name"]?.string?.trim().orEmpty()
                val assets = (release["assets"] as? JsonValue.Array)?.values.orEmpty()
                val archiveAsset = assets.firstOrNull { asset ->
                    val name = asset["name"]?.string.orEmpty()
                    name.startsWith("opl-studio-android-") && name.endsWith("-linux-arm64.tar.gz")
                } ?: continue
                val archiveName = archiveAsset["name"]?.string.orEmpty()
                val manifestAsset = assets.firstOrNull { it["name"]?.string == "$archiveName.json" } ?: continue
                val sigAsset = assets.firstOrNull { it["name"]?.string == "$archiveName.json.sig" } ?: continue

                val archiveUrl = archiveAsset["browser_download_url"]?.string.orEmpty()
                val manifestUrl = manifestAsset["browser_download_url"]?.string.orEmpty()
                val sigUrl = sigAsset["browser_download_url"]?.string.orEmpty()
                if (!isAllowlistedUrl(archiveUrl) || !isAllowlistedUrl(manifestUrl) || !isAllowlistedUrl(sigUrl)) {
                    continue
                }

                val candidate = runCatching {
                    val manifestBytes = fetchBytes(manifestUrl, MAX_MANIFEST_BYTES)
                    val sigBytes = fetchBytes(sigUrl, MAX_SIGNATURE_BYTES)
                    val parsed = AndroidRuntimeArtifactVerifier.verifySignedManifest(manifestBytes, sigBytes)
                    val installedSame = currentActive != null &&
                        currentActive.artifactSha256 == parsed.artifactSha256
                    RuntimeOnlineCandidate(
                        tag = tag,
                        manifest = parsed,
                        manifestBytes = manifestBytes,
                        signatureBytes = sigBytes,
                        archiveUrl = archiveUrl,
                        alreadyInstalled = installedSame,
                    )
                }.getOrNull() ?: continue

                if (best == null || compareStudioVersion(candidate.manifest.studioVersion, best.manifest.studioVersion) > 0) {
                    best = candidate
                }
            }
        }
        return best
    }

    fun downloadAndInstall(
        manager: AndroidLocalRuntimeManager,
        cacheDir: File,
        candidate: RuntimeOnlineCandidate,
        onProgress: (stage: String, downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): LocalRuntimeSnapshot {
        require(isAllowlistedUrl(candidate.archiveUrl)) { "未授权的运行时下载地址" }
        val stagingDir = File(cacheDir, "runtime-download").apply { mkdirs() }
        val tempFile = File.createTempFile("opl-runtime-", ".tar.gz", stagingDir)
        try {
            val expectedBytes = candidate.manifest.artifactBytes
            openAllowlistedGet(candidate.archiveUrl, accept = "application/octet-stream", timeoutMs = 120_000) { conn ->
                val contentLength = conn.contentLengthLong.takeIf { it > 0L } ?: expectedBytes
                require(contentLength == expectedBytes) {
                    "远端运行时长度（$contentLength）与已签名 manifest（$expectedBytes）不匹配"
                }
                conn.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(128 * 1024)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= expectedBytes) { "下载运行时大小超出 manifest 声明" }
                            output.write(buffer, 0, count)
                            onProgress("downloading", total, expectedBytes)
                        }
                        output.fd.sync()
                        require(total == expectedBytes) { "下载运行时不完整（$total / $expectedBytes）" }
                    }
                }
            }
            onProgress("verifying", expectedBytes, expectedBytes)
            return manager.install(candidate.manifestBytes, candidate.signatureBytes, tempFile)
        } finally {
            tempFile.delete()
        }
    }

    internal fun compareStudioVersion(left: String, right: String): Int {
        val l = left.split('-', limit = 2)
        val r = right.split('-', limit = 2)
        val lp = l[0].split('.').map { it.toIntOrNull() ?: 0 }
        val rp = r[0].split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(lp.size, rp.size)) {
            val diff = lp.getOrElse(i) { 0 }.compareTo(rp.getOrElse(i) { 0 })
            if (diff != 0) return diff
        }
        val lPre = l.getOrNull(1)
        val rPre = r.getOrNull(1)
        if (lPre == null && rPre == null) return 0
        if (lPre == null) return 1
        if (rPre == null) return -1
        return lPre.compareTo(rPre)
    }

    internal fun isAllowlistedUrl(raw: String): Boolean = runCatching {
        val uri = URI(raw)
        uri.scheme?.equals("https", ignoreCase = true) == true &&
            uri.host?.lowercase(Locale.ROOT) in ALLOWED_HOSTS
    }.getOrDefault(false)

    private fun fetchJsonArray(url: String): List<JsonValue> {
        val bytes = fetchBytes(url, MAX_API_BYTES, accept = "application/vnd.github+json")
        return (RemoteWire.decode(bytes, MAX_API_BYTES) as? JsonValue.Array)?.values
            ?: throw IOException("Releases response is not an array")
    }

    private fun fetchBytes(url: String, limit: Int, accept: String = "application/octet-stream"): ByteArray =
        openAllowlistedGet(url, accept = accept, timeoutMs = 20_000) { conn ->
            conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val count = input.read(buf)
                    if (count < 0) break
                    require(count <= limit - out.size()) { "Response exceeds limit" }
                    out.write(buf, 0, count)
                }
                out.toByteArray()
            }
        }

    private fun <T> openAllowlistedGet(
        initialUrl: String,
        accept: String,
        timeoutMs: Int,
        block: (HttpURLConnection) -> T,
    ): T {
        var current = initialUrl
        repeat(6) {
            require(isAllowlistedUrl(current)) { "拒绝访问未授权域名：$current" }
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = timeoutMs
                requestMethod = "GET"
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", "opl-link-android")
            }
            val code = conn.responseCode
            if (code in setOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                require(!location.isNullOrBlank()) { "Redirect missing Location" }
                current = URI(current).resolve(location).toString()
                return@repeat
            }
            try {
                if (code !in 200..299) throw IOException("下载运行时失败（HTTP $code）")
                return block(conn)
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("Too many redirects while fetching runtime")
    }
}
