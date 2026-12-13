package dev.opencode.mobile.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownImagesTest {
    @Test
    fun dataImageUrlsAreAllowed() {
        assertTrue(MarkdownImages.classify("data:image/png;base64,AA", null) is MarkdownImageSource.Data)
        assertTrue(MarkdownImages.classify("DATA:IMAGE/JPEG;base64,AA", null) is MarkdownImageSource.Data)
    }

    @Test
    fun nonImageDataAndUnsafeSchemesAreRejected() {
        assertNull(MarkdownImages.classify("data:text/html;base64,PHNjcmlwdD4=", null))
        assertNull(MarkdownImages.classify("javascript:alert(1)", null))
        assertNull(MarkdownImages.classify("JAVASCRIPT:alert(1)", null))
        assertNull(MarkdownImages.classify("file:///etc/passwd", null))
        assertNull(MarkdownImages.classify("content://media/external/images/1", null))
        assertNull(MarkdownImages.classify("//example.com/a.png", null))
        assertNull(MarkdownImages.classify("", null))
    }

    @Test
    fun onlyHttpSourcesAreRemote() {
        assertTrue(MarkdownImages.classify("https://example.com/a.png", null) is MarkdownImageSource.Remote)
        assertTrue(MarkdownImages.classify("http://example.com/a.png", null) is MarkdownImageSource.Remote)
        // A message URL must never carry credentials to the image loader.
        assertNull(MarkdownImages.classify("https://user:pass@example.com/a.png", null))
    }

    @Test
    fun relativePathsNeedADocumentBase() {
        assertNull(MarkdownImages.classify("images/a.png", null))
        assertEquals(
            MarkdownImageSource.Project("docs/images/a.png"),
            MarkdownImages.classify("images/a.png", "docs/readme.md"),
        )
        assertEquals(
            MarkdownImageSource.Project("docs/images/a.png"),
            MarkdownImages.classify("./images/a.png", "docs/readme.md"),
        )
        assertEquals(
            MarkdownImageSource.Project("logo.png"),
            MarkdownImages.classify("../logo.png", "docs/readme.md"),
        )
        assertNull(MarkdownImages.classify("../../etc/passwd", "docs/readme.md"))
        // Percent-encoded names decode; query/fragment are dropped for project files.
        assertEquals(
            MarkdownImageSource.Project("docs/my image.png"),
            MarkdownImages.classify("my%20image.png?raw=1#x", "docs/readme.md"),
        )
    }

    @Test
    fun absoluteBasesAndRootRelativeRefs() {
        assertEquals(
            MarkdownImageSource.Project("/Users/proj/img/a.png"),
            MarkdownImages.classify("../img/a.png", "/Users/proj/docs/readme.md"),
        )
        assertEquals(
            MarkdownImageSource.Project("/img/a.png"),
            MarkdownImages.classify("/img/a.png", "/Users/proj/docs/readme.md"),
        )
        // A root-relative ref from a project-relative document stays project-relative.
        assertEquals(
            MarkdownImageSource.Project("assets/a.png"),
            MarkdownImages.classify("/assets/a.png", "docs/readme.md"),
        )
    }

    @Test
    fun parserEmitsImageBlocksInStreamOrder() {
        val blocks = parseBlocks("before ![alt](https://example.com/a.png) after")
        assertEquals(3, blocks.size)
        assertEquals("before ", (blocks[0] as Block.Paragraph).lines.single())
        assertEquals(Block.Image("alt", "https://example.com/a.png"), blocks[1])
        assertEquals(" after", (blocks[2] as Block.Paragraph).lines.single())
    }

    @Test
    fun standaloneImageBecomesABlock() {
        val blocks = parseBlocks("![shot](data:image/png;base64,AA)\n\nNext")
        assertEquals(Block.Image("shot", "data:image/png;base64,AA"), blocks[0])
        assertEquals("Next", (blocks[1] as Block.Paragraph).lines.single())
    }

    @Test
    fun imagesInsideCodeFencesStayLiteral() {
        val blocks = parseBlocks("```\n![shot](https://example.com/a.png)\n```")
        assertTrue(blocks.single() is Block.Code)
        assertTrue((blocks.single() as Block.Code).code.contains("![shot]"))
    }

    @Test
    fun listsAndMalformedImagesKeepTheirText() {
        val list = parseBlocks("- ![alt](https://example.com/a.png)")
        assertEquals("![alt](https://example.com/a.png)", (list.single() as Block.ListRow).text)

        val malformed = parseBlocks("![alt](\n![alt](not a url)\nplain")
        assertEquals(3, (malformed.single() as Block.Paragraph).lines.size)
    }

    @Test
    fun tablesKeepImageSyntaxInTheirCells() {
        val blocks = parseBlocks("| a | b |\n|---|---|\n| ![alt](https://example.com/a.png) | text |")
        val table = blocks.single() as Block.Table
        assertEquals(listOf("![alt](https://example.com/a.png)", "text"), table.rows.single())
    }

    @Test
    fun imageCountIsCappedPerMessage() {
        val markdown = (1..10).joinToString("\n") { i -> "![i$i](https://example.com/$i.png)" }
        val blocks = parseBlocks(markdown)
        assertEquals(MarkdownImages.MAX_PER_MESSAGE, blocks.count { it is Block.Image })
        assertEquals(Block.ImageOverflow(2), blocks.last())
    }
}
