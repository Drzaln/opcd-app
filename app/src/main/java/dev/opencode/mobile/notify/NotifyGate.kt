package dev.opencode.mobile.notify

/**
 * Process-wide notification gate. `MainActivity` already reports foreground/background to
 * `AppViewModel`; the watcher service and the periodic worker consult this so they never post over
 * the screen the user is on. With notifications disabled the app does no background live work at
 * all, so this only ever suppresses alerts, never turns them on.
 */
object NotifyGate {
    @Volatile
    private var foreground = false

    fun setForeground(value: Boolean) {
        foreground = value
    }

    fun isForeground(): Boolean = foreground

    fun shouldAlert(): Boolean = NotificationActions.shouldAlert(foreground)
}
