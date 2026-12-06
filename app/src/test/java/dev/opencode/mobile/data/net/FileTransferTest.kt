package dev.opencode.mobile.data.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FileTransferTest {
    @Test
    fun targetKeepsOnlyTheFileName() {
        assertEquals("a.txt", FileTransfer.targetPath("", "a.txt"))
        assertEquals("src/a.txt", FileTransfer.targetPath("src", "a.txt"))
        assertEquals("src/a.txt", FileTransfer.targetPath("src", "../a.txt"))
        assertEquals("src/a.txt", FileTransfer.targetPath("src", "C:\\tmp\\a.txt"))
    }

    @Test
    fun rejectsUnsafeNames() {
        assertNull(FileTransfer.targetPath("", ""))
        assertNull(FileTransfer.targetPath("", ".."))
        assertNull(FileTransfer.targetPath("", "a\nb"))
        assertNull(FileTransfer.targetPath("", "a\u0000b"))
    }

    @Test
    fun labelsSizes() {
        assertEquals("12 B", FileTransfer.sizeLabel(12))
        assertEquals("2 KB", FileTransfer.sizeLabel(2048))
        assertEquals("1.5 MB", FileTransfer.sizeLabel(1024L * 1024 + 512 * 1024))
    }
}
