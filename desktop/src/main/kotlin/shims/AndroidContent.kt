// 데스크톱용 안드로이드 API 흉내(shim): 공용 소스가 그대로 컴파일되도록 쓰는 부분만 같은 이름으로 만든 것.
package android.content

import android.content.res.AssetManager
import android.database.Cursor
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.io.OutputStream

open class Context(val dataDir: File) {
    open val filesDir: File get() = File(dataDir, "files").apply { mkdirs() }
    open val cacheDir: File get() = File(dataDir, "cache").apply { mkdirs() }
    open val applicationContext: Context get() = this
    val contentResolver = ContentResolver()
    val assets = AssetManager()
    val packageName = "space.sgu.next"
    private val prefs = mutableMapOf<String, SharedPreferences>()
    fun getSharedPreferences(name: String, mode: Int): SharedPreferences = synchronized(prefs) { prefs.getOrPut(name) { SharedPreferences(File(dataDir, "shared_prefs/$name.properties")) } }
    fun getSystemService(name: String): Any? = if (name == CLIPBOARD_SERVICE) ClipboardManager() else null
    companion object {
        const val MODE_PRIVATE = 0
        const val CLIPBOARD_SERVICE = "clipboard"
    }
}

class ContentResolver {
    private fun file(u: Uri) = File(u.path ?: error("파일 경로가 없어요: $u"))
    fun openInputStream(u: Uri): InputStream? = file(u).inputStream()
    fun openOutputStream(u: Uri): OutputStream? = openOutputStream(u, "w")
    fun openOutputStream(u: Uri, mode: String): OutputStream? = file(u).also { it.parentFile?.mkdirs() }.outputStream()
    fun query(u: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor? =
        Cursor(listOf(file(u).name))
    fun getType(u: Uri): String? = when (file(u).extension.lowercase()) {
        "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "webp" -> "image/webp"; "gif" -> "image/gif"; "bmp" -> "image/bmp"; else -> null
    }
    fun takePersistableUriPermission(u: Uri, flags: Int) {}
    fun releasePersistableUriPermission(u: Uri, flags: Int) {}
}

class SharedPreferences(private val f: File) {
    private val p = java.util.Properties().apply { runCatching { f.inputStream().use { load(it) } } }
    fun getString(k: String, d: String?): String? = p.getProperty(k) ?: d
    fun getBoolean(k: String, d: Boolean): Boolean = p.getProperty(k)?.toBooleanStrictOrNull() ?: d
    fun getLong(k: String, d: Long): Long = p.getProperty(k)?.toLongOrNull() ?: d
    fun getInt(k: String, d: Int): Int = p.getProperty(k)?.toIntOrNull() ?: d
    fun getFloat(k: String, d: Float): Float = p.getProperty(k)?.toFloatOrNull() ?: d
    fun contains(k: String) = p.containsKey(k)
    val all: Map<String, *> get() = p.entries.associate { it.key.toString() to it.value }
    fun edit() = Editor()
    inner class Editor {
        private val ops = mutableListOf<() -> Unit>()
        fun putString(k: String, v: String?) = apply { ops += { if (v == null) p.remove(k) else p.setProperty(k, v) } }
        fun putBoolean(k: String, v: Boolean) = apply { ops += { p.setProperty(k, v.toString()) } }
        fun putLong(k: String, v: Long) = apply { ops += { p.setProperty(k, v.toString()) } }
        fun putInt(k: String, v: Int) = apply { ops += { p.setProperty(k, v.toString()) } }
        fun putFloat(k: String, v: Float) = apply { ops += { p.setProperty(k, v.toString()) } }
        fun remove(k: String) = apply { ops += { p.remove(k) } }
        fun clear() = apply { ops += { p.clear() } }
        fun apply() { commit() }
        fun commit(): Boolean = synchronized(p) {
            ops.forEach { it() }; ops.clear()
            runCatching { f.parentFile?.mkdirs(); f.outputStream().use { p.store(it, null) } }.isSuccess
        }
    }
}

class ClipData private constructor(val text: String, private val uri: android.net.Uri? = null) {
    class Item(val text: CharSequence?, val uri: android.net.Uri?)
    val itemCount: Int get() = 1
    fun getItemAt(i: Int) = Item(text, uri)
    companion object {
        fun newPlainText(label: CharSequence?, text: CharSequence): ClipData = ClipData(text.toString())
        fun newUri(u: android.net.Uri): ClipData = ClipData("", u)
    }
}

class ClipboardManager {
    fun setPrimaryClip(c: ClipData) {
        runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(c.text), null) }
    }
    /** 클립보드에 이미지(캡처)가 있으면 임시 PNG 파일로, 아니면 글자. */
    val primaryClip: ClipData?
        get() = runCatching {
            val cb = java.awt.Toolkit.getDefaultToolkit().systemClipboard
            if (cb.isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.imageFlavor)) {
                val img = cb.getData(java.awt.datatransfer.DataFlavor.imageFlavor) as java.awt.Image
                val bi = java.awt.image.BufferedImage(img.getWidth(null), img.getHeight(null), java.awt.image.BufferedImage.TYPE_INT_ARGB)
                bi.createGraphics().apply { drawImage(img, 0, 0, null); dispose() }
                val f = File.createTempFile("clip-", ".png").apply { deleteOnExit() }
                javax.imageio.ImageIO.write(bi, "png", f)
                ClipData.newUri(android.net.Uri.fromFile(f))
            } else if (cb.isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
                // 탐색기에서 복사한 이미지 파일
                @Suppress("UNCHECKED_CAST")
                val files = cb.getData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<File>
                files.firstOrNull()?.let { ClipData.newUri(android.net.Uri.fromFile(it)) }
            } else (cb.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as? String)?.let { ClipData.newPlainText("", it) }
        }.getOrNull()
}

open class Intent {
    companion object {
        const val FLAG_GRANT_READ_URI_PERMISSION = 1
        const val FLAG_GRANT_WRITE_URI_PERMISSION = 2
    }
}
