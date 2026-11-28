package dev.silly.flight

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.util.Base64

class DownloadTransferTest {
    private fun fixture(run: (DownloadTransfer, java.io.File) -> Unit) {
        val dir = Files.createTempDirectory("file-transfer").toFile()
        try { run(DownloadTransfer(dir),dir) } finally { dir.deleteRecursively() }
    }
    private fun rejected(run: () -> Unit) { try { run(); fail("expected rejection") } catch (_: IllegalArgumentException) {} }
    @Test fun preservesBinaryAcrossChunksAndRetainsName() = fixture { transfer, _ ->
        val bytes = ByteArray(70000) { (it % 256).toByte() }
        transfer.begin("one",bytes.size.toLong(),"캐릭터.png","image/png")
        bytes.asList().chunked(DownloadTransfer.CHUNK_BYTES).forEachIndexed { i, chunk -> transfer.append("one",i,Base64.getEncoder().encodeToString(chunk.toByteArray())) }
        val result=transfer.finish("one")
        assertArrayEquals(bytes,result.file.readBytes()); assertEquals("캐릭터.png",result.name); assertNull(transfer.id)
        assertEquals("image/png",result.mime)
    }
    @Test fun incompleteAndOutOfOrderNeverFinish() = fixture { t, dir ->
        t.begin("one",4,"x","image/png")
        rejected { t.append("one",1,"YWJj") }; rejected { t.append("other",0,"YWJj") }
        t.append("one",0,"YWJj"); rejected { t.finish("one") }; rejected { t.append("one",0,"ZA==") }
        t.cancel(); assertEquals(0,dir.listFiles()!!.size)
    }
    @Test fun boundsInvalidBase64AndSize() = fixture { t, _ ->
        rejected { t.begin("one",DownloadTransfer.MAX_BYTES+1,"x","") }
        rejected { t.begin("one",0,"x","") }
        t.begin("one",1,"x","")
        rejected { t.append("one",0,"????") }; rejected { t.append("one",0,"YWJj") }
        rejected { t.append("one",0,"A".repeat(65540)) }
    }
    @Test fun busyAndCancelAllowNextTransfer() = fixture { t, dir ->
        t.begin("one",1,"x",""); rejected { t.begin("two",1,"y","") }
        t.cancel(); assertEquals(0,dir.listFiles()!!.size)
        t.begin("two",1,"y",""); t.append("two",0,"eA=="); assertEquals("x",t.finish("two").file.readText())
    }
    @Test fun namesCannotEscapeAndMimeIsNormalized() {
        assertEquals("evil.png",DownloadTransfer.filename("../../evil.png","image/png"))
        assertEquals("card.png",DownloadTransfer.filename("C:\\private\\card","image/png"))
        assertEquals("image/png",DownloadTransfer.mime("IMAGE/PNG; charset=utf-8"))
        assertEquals("application/octet-stream",DownloadTransfer.mime("text/\r\nbad"))
        assertFalse(DownloadTransfer.filename("...","image/png").startsWith('.'))
        assertFalse(DownloadTransfer.filename("ab\u202Eexe.png","image/png").contains('\u202E'))
    }
}
