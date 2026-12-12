package com.acrodraw.pdf.data.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class FileSyncTest {
    private val root = File("/data/user/0/com.acrodraw.pdf/files")

    @Test
    fun relativePathInsideAppFolder() {
        assertEquals("pdfs/abc.pdf", FileSync.relativePath(root, File(root, "pdfs/abc.pdf")))
        assertNull(FileSync.relativePath(root, File("/sdcard/otro.pdf")))
    }

    @Test
    fun localizesPathsFromAnotherPhone() {
        val other = "/data/user/10/com.acrodraw.pdf/files/photos/thumbs/x.jpg"
        assertEquals(File(root, "photos/thumbs/x.jpg").absolutePath, FileSync.localize(root, other))
        assertEquals("/sdcard/otro.pdf", FileSync.localize(root, "/sdcard/otro.pdf"))
    }

    @Test
    fun storageKeyKeepsOnlySafeCharacters() {
        assertEquals("attachments/123/Informe_t_cnico_v2.pdf", FileSync.storageKey("attachments/123/Informe técnico v2.pdf"))
        assertEquals("pdfs/abc-1.pdf", FileSync.storageKey("pdfs/abc-1.pdf"))
    }

    @Test
    fun contentTypes() {
        assertEquals("application/pdf", FileSync.contentType("a.PDF"))
        assertEquals("image/jpeg", FileSync.contentType("a.jpg"))
    }
}
