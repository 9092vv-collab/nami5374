package space.sgu.next.core.platform

import androidx.compose.ui.input.key.KeyEvent
import java.io.File

/**
 * Lightweight platform callbacks wired by DesktopMain / MainActivity.
 * Keeps shared UI and data layers free of platform-specific APIs.
 */
object PlatformBridge {
    /** True when running on the Windows/Desktop JVM target. */
    var isDesktop: Boolean = false

    /** Returns true while the main window/activity is visible in the foreground. */
    var isAppVisible: (() -> Boolean)? = null

    /** Triggers an OS/tray notification when background work finishes while hidden. */
    var notifyWorkCompleted: ((title: String, body: String) -> Unit)? = null

    /** Desktop-only: current global hide/show hotkey label (e.g. "Ctrl+Alt+A"). */
    var hideHotkeyLabel: (() -> String)? = null

    /** Desktop-only: updates the global hide/show hotkey modifiers and virtual-key code. */
    var setHideHotkey: ((mods: Int, vk: Int) -> Unit)? = null

    /** Desktop-only: toggles window visibility (hide to system tray / restore). */
    var toggleWindowVisible: (() -> Unit)? = null

    /** Desktop-only: extracts Win32/AWT virtual-key code from a Compose KeyEvent. */
    var vkOfKeyEvent: ((KeyEvent) -> Int)? = null

    /** Desktop-only: human-readable key name for a virtual-key code. */
    var keyNameOf: ((Int) -> String)? = null

    /** Opens an external URL in the system web browser. Returns true if launched. */
    var openBrowser: ((String) -> Boolean)? = null

    /** Opens a file picker to read a UTF-8 JSON file (e.g. client_secret.json or backup.json). */
    var pickJsonFileToRead: ((title: String, onResult: (String?) -> Unit) -> Unit)? = null

    /** Opens a file save dialog to choose a destination .json file. */
    var pickJsonFileToSave: ((title: String, defaultFileName: String, onResult: (File?) -> Unit) -> Unit)? = null

    /** Opens a native file chooser for arbitrary files (e.g. .charx, .png, .json, .risup). */
    var pickFileToOpen: ((title: String, filePattern: String, onResult: (File?) -> Unit) -> Unit)? = null

    /** Opens a native file save dialog for arbitrary extensions (e.g. .risup, .json). */
    var pickFileToSave: ((title: String, defaultFileName: String, onResult: (File?) -> Unit) -> Unit)? = null

    /** Copies plain text into the OS clipboard. */
    var copyTextToClipboard: ((String) -> Unit)? = null

    /** Reads an image from the OS clipboard (e.g. screenshot capture) as (mimeType, pngBytes), or null if none. */
    var readClipboardImage: (() -> Pair<String, ByteArray>?)? = null

    /** Reads a UTF-8 bundled asset file (e.g. "default_template.json") from assets/. */
    var readBundledAssetText: ((String) -> String?)? = null
}
