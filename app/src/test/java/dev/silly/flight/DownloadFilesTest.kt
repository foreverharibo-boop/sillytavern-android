package dev.silly.flight

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DownloadFilesTest {
    private fun fixture(run: (File, File) -> Unit) {
        val directory = Files.createTempDirectory("export-test").toFile()
        val source = File(directory, "source").apply { writeBytes(byteArrayOf(0, 127, -1, 13, 10)) }
        try { run(source, File(directory, "downloads")) } finally { directory.deleteRecursively() }
    }
    @Test fun duplicateExportsKeepBothOriginalBytesAndExtensions() = fixture { source, folder ->
        val first = DownloadFiles.copyUnique(source, folder, "신 대화.jsonl")
        val original = first.readBytes()
        source.writeText("{\"mes\":\"새 대화 💗\"}\n")
        val second = DownloadFiles.copyUnique(source, folder, "신 대화.jsonl")
        assertEquals("신 대화 (1).jsonl", second.name)
        assertArrayEquals(original, first.readBytes())
        assertArrayEquals(source.readBytes(), second.readBytes())
    }
    @Test fun failedCopyRemovesPartialDestinationButKeepsEarlierFile() = fixture { source, folder ->
        val first = DownloadFiles.copyUnique(source, folder, "로어북.json")
        source.delete()
        try { DownloadFiles.copyUnique(source, folder, "로어북.json"); fail("should fail") } catch (_: java.io.IOException) { }
        assertEquals(listOf(first.name), folder.listFiles()!!.map { it.name })
    }
    @Test fun unsafeNamesCannotWriteOutsideDestination() = fixture { source, folder ->
        for (name in listOf("../escape.json", "..", ".", "C:\\escape.json")) {
            try { DownloadFiles.copyUnique(source, folder, name); fail("should reject") } catch (_: IllegalArgumentException) { }
        }
        assertFalse(folder.exists())
    }
    @Test fun editedNamesKeepOriginalJsonlExtensionAndFitUnicodeByteLimit() {
        assertEquals("신 새 대화.jsonl", DownloadTransfer.renamed("신 새 대화", "chat.jsonl", "application/octet-stream"))
        assertEquals("lore.json", DownloadTransfer.renamed("  ", "lore.json", "application/json"))
        assertEquals("안전.json", DownloadTransfer.renamed("../../안전", "lore.json", "application/json"))
        val name = DownloadTransfer.renamed("가".repeat(100), "chat.jsonl", "text/plain")
        assertTrue(name.endsWith(".jsonl")); assertTrue(name.toByteArray(Charsets.UTF_8).size <= 220)
    }
}
