package dev.opencode.mobile

import dev.opencode.mobile.ui.common.AppTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutesTest {

    @Test
    fun tabRoutesAreClassifiedForCrossfade() {
        assertTrue(Routes.isTab(Routes.sessions("srv")))
        assertTrue(Routes.isTab(Routes.code("srv")))
        assertTrue(Routes.isTab(Routes.beads("srv")))
        assertTrue(Routes.isTab(Routes.terminal("srv")))
        assertTrue(Routes.isTab(Routes.settings("srv")))
    }

    @Test
    fun pushedRoutesUseSlideTransitions() {
        assertFalse(Routes.isTab(Routes.SERVERS))
        assertFalse(Routes.isTab(Routes.chat("srv", "ses")))
        assertFalse(Routes.isTab(Routes.diff("srv", "ses")))
        assertFalse(Routes.isTab(Routes.files("srv", "src")))
        assertFalse(Routes.isTab(Routes.file("srv", "a.kt")))
        assertFalse(Routes.isTab(Routes.editor("srv", "a.kt")))
        assertFalse(Routes.isTab(Routes.git("srv", "a.kt")))
        assertFalse(Routes.isTab(null))
    }

    @Test
    fun everyDestinationPatternIsDistinct() {
        val patterns = setOf(
            Routes.SERVERS, Routes.SETTINGS, Routes.TERMINAL, Routes.SESSIONS, Routes.CHAT,
            Routes.FILES, Routes.FILE, Routes.DIFF, Routes.GIT, Routes.CODE, Routes.EDITOR, Routes.BEADS,
        )
        assertEquals(12, patterns.size)
        assertTrue(Routes.CHAT.contains("{serverId}") && Routes.CHAT.contains("{sessionId}"))
        assertTrue(Routes.FILE.contains("{path}") && Routes.FILE.contains("{line}"))
    }

    @Test
    fun settingsKnowsWhetherItIsATab() {
        assertTrue(Routes.settings("srv").contains("tab=true"))
        assertFalse(Routes.settings(null).contains("tab=true"))
        assertTrue(Routes.settings(null).startsWith("settings?"))
    }

    @Test
    fun argumentsAreUrlEncoded() {
        assertTrue(Routes.files("srv", "a b&c").contains("dir=a+b%26c"))
        assertTrue(Routes.file("srv", "/src/a+b.kt").contains("path=%2Fsrc%2Fa%2Bb.kt"))
        assertTrue(Routes.settings("s+1").contains("serverId=s%2B1"))
        assertTrue(Routes.editor("srv", "a b/c.kt", 42).contains("path=a+b%2Fc.kt"))
        assertTrue(Routes.editor("srv", "a b/c.kt", 42).contains("line=42"))
        assertTrue(Routes.file("srv", "a.kt").contains("line=-1"))
        assertTrue(Routes.diff("srv", "ses").contains("messageID="))
        assertTrue(Routes.git("srv", "a b/c.kt").contains("path=a+b%2Fc.kt"))
        assertTrue(Routes.git("srv").contains("path="))
    }

    @Test
    fun routeContractMapsPatternsToTabs() {
        assertEquals(AppTab.SESSIONS, RouteContract.tabFor(Routes.SESSIONS))
        assertEquals(AppTab.CODE, RouteContract.tabFor(Routes.CODE))
        assertEquals(AppTab.CODE, RouteContract.tabFor(Routes.EDITOR))
        assertEquals(AppTab.BEADS, RouteContract.tabFor(Routes.BEADS))
        assertEquals(AppTab.TERMINAL, RouteContract.tabFor(Routes.TERMINAL))
        assertNull(RouteContract.tabFor(Routes.SETTINGS))
        assertEquals(AppTab.SETTINGS, RouteContract.tabFor(Routes.SETTINGS, settingsAsTab = true))
        assertNull(RouteContract.tabFor(Routes.CHAT))
        assertNull(RouteContract.tabFor(null))
    }

    @Test
    fun routeContractBuildsTabRoutes() {
        assertEquals(Routes.sessions("srv"), RouteContract.tabRoute(AppTab.SESSIONS, "srv"))
        assertEquals(Routes.code("srv"), RouteContract.tabRoute(AppTab.CODE, "srv"))
        assertEquals(Routes.beads("srv"), RouteContract.tabRoute(AppTab.BEADS, "srv"))
        assertEquals(Routes.terminal("srv"), RouteContract.tabRoute(AppTab.TERMINAL, "srv"))
        assertEquals(Routes.settings("srv"), RouteContract.tabRoute(AppTab.SETTINGS, "srv"))
    }
}
