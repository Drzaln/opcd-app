package dev.opencode.mobile.ui.common

/**
 * Stable `oc.*` test tags for device automation. Debug builds turn them into accessibility
 * `resource-id`s (`testTagsAsResourceId` on the app root), so `uiautomator dump` and Appium can
 * find the flow-critical controls by name. Only tag what a flow needs, and keep the names here
 * so scripts and the app cannot drift apart.
 */
object OcTags {
    const val SESSIONS_LIST = "oc.sessions.list"
    const val SESSION_ROW = "oc.session.row"
    const val SESSIONS_NEW = "oc.sessions.new"
    const val SESSIONS_SEARCH = "oc.sessions.search"

    const val CHAT_LIST = "oc.chat.list"
    const val CHAT_INPUT = "oc.chat.input"
    const val CHAT_SEND = "oc.chat.send"
    const val CHAT_STOP = "oc.chat.stop"
    const val CHAT_MEDIA = "oc.chat.media"
    /** Find-in-conversation field; the same overlay is opened by Ctrl+F and the top-bar action. */
    const val CHAT_SEARCH = "oc.chat.search"
    const val MEDIA_GRID = "oc.media.grid"
    const val MEDIA_ACTION_MENU = "oc.media.action.menu"
    const val MEDIA_ACTION_SAVE = "oc.media.action.save"
    const val MEDIA_ACTION_SHARE = "oc.media.action.share"
    const val MEDIA_ACTION_OPEN = "oc.media.action.open"
    const val MEDIA_TARGET = "oc.media.target"
    /** Adds the viewed image to the chat composer; never sends. */
    const val MEDIA_ASK = "oc.media.ask"
    /** The full-screen pager surface: swipe down here to close it at 1x. */
    const val MEDIA_DISMISS = "oc.media.dismiss"
    const val MEDIA_STRIP = "oc.media.strip"
    /** `oc.media.strip.item.<index>` per thumbnail in the pager strip. */
    const val MEDIA_STRIP_ITEM = "oc.media.strip.item"

    const val CODE_TREE = "oc.code.tree"
    const val CODE_EDITOR = "oc.code.editor"
    const val CODE_IMAGE = "oc.code.image"
    const val CODE_PANEL = "oc.code.panel"
    const val CODE_SAVE = "oc.code.save"
    const val CODE_GOTO_FILE = "oc.code.gotofile"
    const val EDITOR_TABS = "oc.editor.tabs"
    /** The docked agent chat (side column at ≥ 1000 dp, bottom-panel Chat tab below it). */
    const val CODE_CHAT = "oc.code.chat"
    const val CODE_CHAT_TOGGLE = "oc.code.chat.toggle"
    const val CODE_CHAT_TAB = "oc.code.chat.tab"

    const val FILES_LIST = "oc.files.list"
    const val FILES_SEARCH = "oc.files.search"
    const val FILE_DOWNLOAD_PROGRESS = "oc.file.download.progress"

    const val SETTINGS_MCP = "oc.settings.mcp"

    const val BEADS_BOARD = "oc.beads.board"
    const val BEADS_SEARCH = "oc.beads.search"
    const val BEADS_NEW = "oc.beads.new"

    /** One kanban card; [id] is the beads issue id (e.g. `bd-1a2b`). */
    fun beadCard(id: String): String = "oc.beads.card.$id"

    /** A status chip in the ticket sheet; [status] is the wire status (`in_progress`, …). */
    fun beadStatus(status: String): String = "oc.beads.status.$status"

    const val PALETTE = "oc.palette"
    const val PALETTE_SEARCH = "oc.palette.search"
    const val PALETTE_ROW = "oc.palette.row"

    const val SEARCH = "oc.search"

    /** `oc.tab.code` / `oc.tab.sessions` / … — the same tag on the bottom bar and the rail. */
    fun tab(tab: AppTab): String = "oc.tab." + tab.name.lowercase()
}
