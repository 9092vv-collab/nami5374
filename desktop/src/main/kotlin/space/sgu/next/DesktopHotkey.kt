package space.sgu.next

import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinUser
import java.io.File
import kotlin.concurrent.thread

/**
 * 어디서든 눌리는 단축키 (Windows RegisterHotKey). 기본 Ctrl+Alt+A.
 * 누르면 [onHotkey] (창 숨기기/보이기).
 */
object DesktopHotkey {
    private val file get() = File(DesktopApp.dataDir, "hotkey.txt")
    @Volatile var mods = 3      // 1 Alt · 2 Ctrl · 4 Shift
        private set
    @Volatile var vk = 0x41     // A
        private set
    @Volatile private var dirty = true
    var onHotkey: () -> Unit = {}

    fun label(m: Int = mods, k: Int = vk) = buildString {
        if (m and 2 != 0) append("Ctrl+"); if (m and 1 != 0) append("Alt+"); if (m and 4 != 0) append("Shift+")
        append(java.awt.event.KeyEvent.getKeyText(k))
    }

    fun set(m: Int, k: Int) {
        if (m == 0 || k == 0) return
        mods = m; vk = k; dirty = true
        runCatching { file.writeText("$m,$k") }
        space.sgu.next.ui.DesktopHooks.hideKey = label()
    }

    fun start() {
        runCatching { file.readText().trim().split(',').let { if (it.size == 2) { mods = it[0].toInt(); vk = it[1].toInt() } } }
        space.sgu.next.ui.DesktopHooks.hideKey = label()
        space.sgu.next.ui.DesktopHooks.keyName = { java.awt.event.KeyEvent.getKeyText(it) }
        space.sgu.next.ui.DesktopHooks.setHideKey = { m, k -> set(m, k) }
        space.sgu.next.ui.DesktopHooks.vkOf = { e -> (e.nativeKeyEvent as? java.awt.event.KeyEvent)?.keyCode ?: 0 }
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return
        thread(isDaemon = true, name = "nami-hotkey") {
            val u = runCatching { User32.INSTANCE }.getOrNull() ?: return@thread
            val msg = WinUser.MSG()
            var registered = false
            while (true) {
                if (dirty) {
                    dirty = false
                    if (registered) u.UnregisterHotKey(null, 1)
                    registered = u.RegisterHotKey(null, 1, mods or 0x4000 /* MOD_NOREPEAT */, vk)
                    if (!registered) DesktopToast.show("단축키 ${label()}를 쓸 수 없어요. 다른 앱이 쓰는 중일 수 있어요. 설정에서 바꿔 주세요.", true)
                }
                while (u.PeekMessage(msg, null, 0, 0, 1 /* PM_REMOVE */)) {
                    if (msg.message == 0x0312 /* WM_HOTKEY */) javax.swing.SwingUtilities.invokeLater { onHotkey() }
                }
                Thread.sleep(25)
            }
        }
    }
}
