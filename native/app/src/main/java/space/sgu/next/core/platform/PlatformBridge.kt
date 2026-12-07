package space.sgu.next.core.platform

import java.io.File

/**
 * Lightweight platform callbacks wired by DesktopMain / MainActivity.
 * Keeps shared UI and data layers free of platform-specific APIs.
 */
object PlatformBridge {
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
}
