package dev.opencode.mobile.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ToasterTest {

    @Test
    fun showPublishesAndDismissClears() {
        val toaster = Toaster()
        assertNull(toaster.message.value)
        toaster.show("Saved")
        val message = toaster.message.value
        assertEquals("Saved", message?.text)
        assertEquals(1L, message?.id)
        toaster.dismiss()
        assertNull(toaster.message.value)
    }

    @Test
    fun newerMessagesReplaceOlderAndKeepTheSequence() {
        val toaster = Toaster()
        toaster.show("First")
        val first = toaster.message.value!!.id
        toaster.show("Second")
        val second = toaster.message.value!!
        assertEquals("Second", second.text)
        assertEquals(first + 1, second.id)
        // A late timer from the old toast must not clear the new one.
        toaster.dismiss(first)
        assertEquals("Second", toaster.message.value?.text)
        toaster.dismiss(second.id)
        assertNull(toaster.message.value)
    }

    @Test
    fun actionsAreKeptWithTheMessage() {
        val toaster = Toaster()
        var tapped = false
        toaster.show("Retry?", actionLabel = "Retry", action = { tapped = true })
        val message = toaster.message.value!!
        assertEquals("Retry", message.actionLabel)
        message.action?.invoke()
        assertEquals(true, tapped)
    }
}
