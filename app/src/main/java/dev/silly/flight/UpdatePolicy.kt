package dev.silly.flight

import java.io.InputStream
import java.io.OutputStream
import java.io.IOException
import java.net.URI
import java.security.MessageDigest

/** Only this app's published GitHub assets are eligible, including our -test releases. */
object UpdatePolicy {
    const val REPO = "foreverharibo-boop/sillytavern-android"
    const val API = "https://api.github.com/repos/$REPO/releases?per_page=100"
    const val MAX_APK_BYTES = 100L * 1024 * 1024
    data class Version(val major: Int, val minor: Int, val patch: Int, val test: Boolean) : Comparable<Version> {
        override fun compareTo(other: Version): Int = compareValuesBy(this, other,
            { it.major }, { it.minor }, { it.patch }, { if (it.test) 0 else 1 })
    }
    data class Asset(val name: String, val url: String, val size: Long, val digest: String, val uploaded: Boolean = true)
    data class Release(val tag: String, val draft: Boolean, val assets: List<Asset>)
    data class Candidate(val tag: String, val version: Version, val asset: Asset)
    fun version(value: String): Version? {
        val m = Regex("^v?(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})(-test)?$").matchEntire(value) ?: return null
        return Version(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt(), m.groupValues[4].isNotEmpty())
    }
    fun select(releases: List<Release>, installed: String, parallelInstall: Boolean = false): Candidate? {
        val current = version(installed) ?: throw IOException("현재 앱 버전을 확인하지 못했습니다.")
        return releases.mapNotNull { release ->
            val v = version(release.tag) ?: return@mapNotNull null
            if (release.draft || v <= current) return@mapNotNull null
            val prefix = if (parallelInstall) "SillyTavern-Next" else "SillyTavern"
            val name = "$prefix-${release.tag.removePrefix("v")}.apk"
            val expected = "https://github.com/$REPO/releases/download/${release.tag}/$name"
            val asset = release.assets.singleOrNull { it.name == name && it.uploaded && it.url == expected &&
                it.size in 1..MAX_APK_BYTES && Regex("sha256:[0-9a-fA-F]{64}").matches(it.digest) } ?: return@mapNotNull null
            Candidate(release.tag, v, asset)
        }.maxByOrNull { it.version }
    }
    fun allowedDownload(url: String, original: String): Boolean = try {
        val uri = URI(url)
        uri.scheme == "https" && uri.userInfo == null && uri.fragment == null && uri.port in listOf(-1, 443) &&
            ((url == original && uri.host == "github.com" && uri.rawPath.startsWith("/$REPO/releases/download/")) || uri.host in setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com"))
    } catch (_: Exception) { false }
    fun sameSigners(installed: Set<String>, incoming: Set<String>) = installed.isNotEmpty() && installed == incoming
    fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
    /** Refuse truncation, oversized bodies and checksum mismatches before the installer sees a byte. */
    fun copyVerified(input: InputStream, output: OutputStream, size: Long, digest: String,
                     cancelled: () -> Boolean = { false }, progress: (Int) -> Unit = {}) {
        require(size in 1..MAX_APK_BYTES)
        require(Regex("sha256:[0-9a-fA-F]{64}").matches(digest))
        val sha = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var total = 0L; var lastPercent = -1
        while (true) {
            if (cancelled()) throw IOException("업데이트를 취소했습니다.")
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > size) throw IOException("설치 파일 크기가 일치하지 않습니다.")
            output.write(buffer, 0, count); sha.update(buffer, 0, count)
            val percent = (total * 100 / size).toInt()
            if (percent != lastPercent) { lastPercent = percent; progress(percent) }
        }
        if (cancelled()) throw IOException("업데이트를 취소했습니다.")
        if (total != size || !MessageDigest.isEqual(hex(sha.digest()).toByteArray(), digest.substring(7).lowercase().toByteArray()))
            throw IOException("설치 파일 확인에 실패했습니다. 다시 받아 주세요.")
    }
}
