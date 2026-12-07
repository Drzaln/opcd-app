package dev.opencode.mobile.ui.editor

import org.junit.Assert.assertEquals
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
}
