package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.model.Message
import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.MessageTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatPaginationTest {

    private fun message(id: String, created: Long) =
        MessageData(info = Message(id = id, role = "user", time = MessageTime(created = created)))

    @Test
    fun `loading older prepends without duplicates or reordering`() {
        val existing = listOf(message("m3", 3), message("m4", 4))
        val older = listOf(message("m1", 1), message("m2", 2), message("m3", 3))

        val merged = mergeOlderMessages(existing, older)

        assertEquals(listOf("m1", "m2", "m3", "m4"), merged.map { it.info.id })
    }

    @Test
    fun `a newest page keeps previously loaded older messages`() {
        val existing = (1..5).map { message("m$it", it.toLong()) }
        val page = listOf(message("m4", 4), message("m5", 5), message("m6", 6))

        val merged = mergeNewestMessages(existing, page)

        assertEquals(listOf("m1", "m2", "m3", "m4", "m5", "m6"), merged.map { it.info.id })
    }

    @Test
    fun `a newest page replaces a message patched live with the same id`() {
        val existing = listOf(message("m1", 1), message("m2", 2))
        val page = listOf(message("m2", 2))
        assertEquals(listOf("m1", "m2"), mergeNewestMessages(existing, page).map { it.info.id })
    }

    @Test
    fun `auto load older waits for a user scroll and a free page slot`() {
        assertFalse(shouldAutoLoadOlder(firstVisibleIndex = 0, hasMore = true, loadingOlder = false, userHasScrolled = false))
        assertFalse(shouldAutoLoadOlder(firstVisibleIndex = 0, hasMore = true, loadingOlder = true, userHasScrolled = true))
        assertFalse(shouldAutoLoadOlder(firstVisibleIndex = 0, hasMore = false, loadingOlder = false, userHasScrolled = true))
        assertFalse(shouldAutoLoadOlder(firstVisibleIndex = 3, hasMore = true, loadingOlder = false, userHasScrolled = true))
        assertTrue(shouldAutoLoadOlder(firstVisibleIndex = 1, hasMore = true, loadingOlder = false, userHasScrolled = true))
    }

    @Test
    fun `an older page anchor is found by key after the prepend`() {
        val entries = groupChatTurns(
            listOf(
                message("u0", 0),
                message("u1", 1),
                message("u2", 2),
            ),
        )

        assertEquals(1, indexOfEntry(entries, "user:u1"))
        assertEquals(-1, indexOfEntry(entries, "user:missing"))
        assertEquals(-1, indexOfEntry(entries, null))
        assertEquals(2, lazyItemIndex(1, hasLoadOlderHeader = true))
        assertEquals(1, lazyItemIndex(1, hasLoadOlderHeader = false))
        assertEquals(-1, lazyItemIndex(-1, hasLoadOlderHeader = true))
    }

    @Test
    fun `refresh asks for just the live tail but never less than the minimum`() {
        assertEquals(50, refreshLimit(tail = false, liveParts = 30, pageSize = 50, tailSize = 6))
        assertEquals(6, refreshLimit(tail = true, liveParts = 0, pageSize = 50, tailSize = 6))
        assertEquals(10, refreshLimit(tail = true, liveParts = 6, pageSize = 50, tailSize = 6))
        assertEquals(50, refreshLimit(tail = true, liveParts = 80, pageSize = 50, tailSize = 6))
    }

    @Test
    fun `a tail with no overlap is treated as a gap`() {
        val existing = setOf("m4", "m5", "m6")
        assertTrue(tailHasGap(tail = true, pageCount = 6, limit = 6, pageFirstId = "m1", existingIds = existing))
        assertFalse(tailHasGap(tail = true, pageCount = 6, limit = 6, pageFirstId = "m4", existingIds = existing))
        assertFalse(tailHasGap(tail = false, pageCount = 6, limit = 6, pageFirstId = "m1", existingIds = existing))
        assertFalse(tailHasGap(tail = true, pageCount = 3, limit = 6, pageFirstId = "m1", existingIds = existing))
    }
}
