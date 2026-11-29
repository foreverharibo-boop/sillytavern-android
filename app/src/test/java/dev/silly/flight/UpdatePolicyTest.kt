package dev.silly.flight

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest

class UpdatePolicyTest {
    @Test fun parallelAppOnlyOffersItsOwnApkAndOriginalAppIgnoresIt() {
        val tag = "v0.1.23-test"
        fun asset(name: String) = UpdatePolicy.Asset(name,
            "https://github.com/${UpdatePolicy.REPO}/releases/download/$tag/$name", 123,
            "sha256:" + "a".repeat(64))
        val original = asset("SillyTavern-0.1.23-test.apk")
        val parallel = asset("SillyTavern-Next-0.1.23-test.apk")
        val both = listOf(UpdatePolicy.Release(tag, false, listOf(original, parallel)))
        assertEquals(original, UpdatePolicy.select(both, "0.1.22-test")?.asset)
        assertEquals(parallel, UpdatePolicy.select(both, "0.1.22-test", true)?.asset)
        assertNull(UpdatePolicy.select(listOf(UpdatePolicy.Release(tag, false, listOf(original))), "0.1.22-test", true))
        assertNull(UpdatePolicy.select(listOf(UpdatePolicy.Release(tag, false, listOf(parallel))), "0.1.22-test"))
    }

    private val bytes = "verified update bytes".toByteArray()
    private val digest = "sha256:" + UpdatePolicy.hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    private fun release(tag: String = "v0.1.22-test", draft: Boolean = false): UpdatePolicy.Release {
        val name = "SillyTavern-${tag.removePrefix("v")}.apk"
        return UpdatePolicy.Release(tag, draft, listOf(UpdatePolicy.Asset(name,
            "https://github.com/${UpdatePolicy.REPO}/releases/download/$tag/$name", bytes.size.toLong(), digest)))
    }
    @Test fun testReleasesAreEligibleAndVersionsAreNumeric() {
        assertEquals("v0.1.100-test", UpdatePolicy.select(listOf(release("v0.1.22-test"), release("v0.1.100-test")), "0.1.21-test")?.tag)
        assertNull(UpdatePolicy.select(listOf(release("v0.1.20-test"), release("v0.1.21-test")), "0.1.21-test"))
    }
    @Test fun draftAndUnsupportedTagsNeverInstall() {
        assertNull(UpdatePolicy.select(listOf(release(draft = true), release("v0.1.99-other")), "0.1.21-test"))
        listOf("0.1", "0.1.999999999999", "0.1.22-test/evil", "-1.2.3", "0.01.2").forEach { assertNull(UpdatePolicy.version(it)) }
    }
    @Test fun stableVersionCanReplaceSameTestVersion() {
        assertEquals("v0.1.21", UpdatePolicy.select(listOf(release("v0.1.21")), "0.1.21-test")?.tag)
        assertNull(UpdatePolicy.select(listOf(release("v0.1.21-test")), "0.1.21"))
    }
    @Test fun rejectWrongRepositoryFilenameDigestSizeAndUnfinishedUpload() {
        val r = release(); val a = r.assets.single()
        listOf(a.copy(url = a.url.replace("foreverharibo-boop", "attacker")), a.copy(name = "other.apk"),
            a.copy(digest = ""), a.copy(digest = "sha256:bad"), a.copy(size = 0), a.copy(size = UpdatePolicy.MAX_APK_BYTES + 1),
            a.copy(uploaded = false), a.copy(url = a.url + "?redirect=evil")).forEach {
            assertNull(UpdatePolicy.select(listOf(r.copy(assets = listOf(it))), "0.1.21-test"))
        }
    }
    @Test fun rejectDuplicateMatchingAssets() {
        val r = release(); assertNull(UpdatePolicy.select(listOf(r.copy(assets = r.assets + r.assets)), "0.1.21-test"))
    }
    @Test fun downloadRedirectsStayOnHttpsGithubAssetHosts() {
        val origin = release().assets.single().url
        assertTrue(UpdatePolicy.allowedDownload(origin, origin))
        assertTrue(UpdatePolicy.allowedDownload("https://release-assets.githubusercontent.com/asset?signature=abc", origin))
        listOf("http://release-assets.githubusercontent.com/asset", "https://evil.test/asset", "https://release-assets.githubusercontent.com.evil.test/x",
            "https://user@release-assets.githubusercontent.com/a", "https://release-assets.githubusercontent.com:444/a", "https://github.com/attacker/repo/a").forEach {
            assertFalse(UpdatePolicy.allowedDownload(it, origin))
        }
    }
    @Test fun exactSameNonemptySignerSetIsRequired() {
        assertTrue(UpdatePolicy.sameSigners(setOf("a"), setOf("a")))
        assertFalse(UpdatePolicy.sameSigners(emptySet(), emptySet()))
        assertFalse(UpdatePolicy.sameSigners(setOf("a"), setOf("b")))
        assertFalse(UpdatePolicy.sameSigners(setOf("a"), setOf("a", "b")))
    }
    @Test fun verifiedCopyPreservesBytesAndReportsCompletion() {
        val out = ByteArrayOutputStream(); val progress = mutableListOf<Int>()
        UpdatePolicy.copyVerified(ByteArrayInputStream(bytes), out, bytes.size.toLong(), digest, progress = { progress.add(it) })
        assertArrayEquals(bytes, out.toByteArray()); assertEquals(100, progress.last())
    }
    private fun rejected(data: ByteArray, size: Long = bytes.size.toLong(), hash: String = digest, cancel: () -> Boolean = { false }) {
        try { UpdatePolicy.copyVerified(ByteArrayInputStream(data), ByteArrayOutputStream(), size, hash, cancel); fail("must reject") }
        catch (_: IOException) {}
    }
    @Test fun rejectsTruncatedOrOversizedResponse() { rejected(bytes.dropLast(1).toByteArray()); rejected(bytes + byteArrayOf(1)) }
    @Test fun rejectsWrongChecksum() { rejected(bytes, hash = "sha256:" + "0".repeat(64)) }
    @Test fun cancelledCopyCannotBeInstalled() { rejected(bytes, cancel = { true }) }
    @Test fun emptyResponseCannotBeInstalled() { rejected(byteArrayOf()) }
}
