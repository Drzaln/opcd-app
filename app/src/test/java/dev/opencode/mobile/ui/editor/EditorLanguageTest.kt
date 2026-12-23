package dev.opencode.mobile.ui.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorLanguageTest {
    @Test
    fun detectsDotenvFiles() {
        assertEquals(EditorLanguage.DOTENV, EditorLanguage.forPath(".env"))
        assertEquals(EditorLanguage.DOTENV, EditorLanguage.forPath("config/.env.local"))
        assertEquals(EditorLanguage.DOTENV, EditorLanguage.forPath(".env.production"))
        assertEquals(EditorLanguage.DOTENV, EditorLanguage.forPath("prod.env"))
    }

    @Test
    fun doesNotTreatOtherNamesAsDotenv() {
        assertEquals(EditorLanguage.PLAIN, EditorLanguage.forPath("environment.txt"))
        assertEquals(EditorLanguage.PLAIN, EditorLanguage.forPath("env"))
    }

    @Test
    fun detectsTheLanguagesTheEditorBundles() {
        val expected = mapOf(
            "src/main.ts" to EditorLanguage.TYPESCRIPT,
            "src/App.tsx" to EditorLanguage.TSX,
            "src/index.js" to EditorLanguage.JAVASCRIPT,
            "src/Button.jsx" to EditorLanguage.JSX,
            "package.json" to EditorLanguage.JSON,
            "tsconfig.jsonc" to EditorLanguage.JSON,
            "Main.kt" to EditorLanguage.KOTLIN,
            "build.gradle.kts" to EditorLanguage.KOTLIN,
            "README.md" to EditorLanguage.MARKDOWN,
            "theme.css" to EditorLanguage.CSS,
            "variables.scss" to EditorLanguage.CSS,
            "docker-compose.yml" to EditorLanguage.YAML,
            "AndroidManifest.xml" to EditorLanguage.XML,
            "icon.svg" to EditorLanguage.XML,
            ".env.local" to EditorLanguage.DOTENV,
            "notes.txt" to EditorLanguage.PLAIN,
            "assets/01-home.png" to EditorLanguage.IMAGE,
            "photo.JPG" to EditorLanguage.IMAGE,
            "anim.webp" to EditorLanguage.IMAGE,
            "icon.ico" to EditorLanguage.IMAGE,
        )
        for ((path, language) in expected) {
            assertEquals(path, language, EditorLanguage.forPath(path))
        }
    }

    @Test
    fun commentSyntaxMatchesTheLanguageFamilies() {
        assertEquals(CommentSyntax.SLASH, EditorLanguage.TYPESCRIPT.comment)
        assertEquals(CommentSyntax.SLASH, EditorLanguage.JSX.comment)
        assertEquals(CommentSyntax.SLASH, EditorLanguage.KOTLIN.comment)
        assertEquals(CommentSyntax.HASH, EditorLanguage.YAML.comment)
        assertEquals(CommentSyntax.HASH, EditorLanguage.DOTENV.comment)
        assertEquals(CommentSyntax.BLOCK, EditorLanguage.CSS.comment)
        assertEquals(CommentSyntax.HTML, EditorLanguage.XML.comment)
        assertEquals(CommentSyntax.HTML, EditorLanguage.MARKDOWN.comment)
    }

    @Test
    fun jsonAndPlainFilesHaveNoCommentToggle() {
        assertFalse(EditorLanguage.JSON.comment.supported)
        assertFalse(EditorLanguage.PLAIN.comment.supported)
        assertEquals("", EditorLanguage.JSON.comment.label)
    }

    @Test
    fun supportedCommentSyntaxCarriesTokens() {
        assertTrue(EditorLanguage.TYPESCRIPT.comment.supported)
        assertEquals("//", EditorLanguage.TYPESCRIPT.comment.line)
        assertEquals("/*", EditorLanguage.CSS.comment.blockOpen)
        assertEquals("*/", EditorLanguage.CSS.comment.blockClose)
        assertEquals("<!--", EditorLanguage.MARKDOWN.comment.blockOpen)
        assertEquals("-->", EditorLanguage.MARKDOWN.comment.blockClose)
        assertEquals("#", EditorLanguage.DOTENV.comment.line)
    }
}
