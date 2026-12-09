package space.sgu.next

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.delay
import space.sgu.next.ui.main.MainShell
import space.sgu.next.ui.theme.NamiTheme
import java.io.File

object DesktopApp {
    val dataDir: File = (System.getenv("APPDATA")?.let { File(it, "Nami next") }
        ?: File(System.getProperty("user.home"), ".nami-next")).apply { mkdirs() }
    val ctx = android.content.Context(dataDir)
    var frame: java.awt.Frame? = null

    /** 창 보이기 (false면 작업표시줄에서도 사라지고 백그라운드로 계속 동작). */
    var visible by mutableStateOf(true)

    fun toggle() {
        visible = !visible
    }

    /** 숨겼다가 다시 보일 때 맨 앞으로. */
    fun bringToFront() {
        val f = frame ?: return
        if (f.extendedState and java.awt.Frame.ICONIFIED != 0) {
            f.extendedState = f.extendedState and java.awt.Frame.ICONIFIED.inv()
        }
        f.isAlwaysOnTop = true
        f.toFront()
        f.requestFocus()
        f.isAlwaysOnTop = false
    }
}

/** 안드로이드 Toast 대신 창 아래에 잠깐 뜨는 알림. */
object DesktopToast {
    var text by mutableStateOf<String?>(null)
    private var seq by mutableStateOf(0)
    private var long = false

    fun show(t: String, isLong: Boolean) {
        javax.swing.SwingUtilities.invokeLater {
            text = t
            long = isLong
            seq++
        }
    }

    @androidx.compose.runtime.Composable
    fun Host() {
        val s = seq
        LaunchedEffect(s) {
            if (text != null) {
                delay(if (long) 3500 else 2000)
                if (seq == s) text = null
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 96.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            AnimatedVisibility(text != null, enter = fadeIn(), exit = fadeOut()) {
                Text(
                    text = text ?: "",
                    color = Color.White,
                    modifier = Modifier
                        .widthIn(max = 520.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xE6222222))
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }
        }
    }
}

/** 뒤로 가기 처리기 목록 (Esc 키). */
object DesktopBack {
    class Handler(val enabled: () -> Boolean, val onBack: () -> Unit)
    private val list = mutableListOf<Handler>()
    fun add(h: Handler) { list.add(h) }
    fun remove(h: Handler) { list.remove(h) }
    fun back(): Boolean {
        val h = list.lastOrNull { it.enabled() } ?: return false
        h.onBack()
        return true
    }
}

fun main() {
    var notifyTray: ((String, String) -> Unit)? = null
    space.sgu.next.core.platform.PlatformBridge.isDesktop = true
    space.sgu.next.core.platform.PlatformBridge.isAppVisible = {
        DesktopApp.visible && (DesktopApp.frame?.isActive == true)
    }
    space.sgu.next.core.platform.PlatformBridge.notifyWorkCompleted = { title, body ->
        notifyTray?.invoke(title, body)
        DesktopToast.show("$title · $body", true)
    }
    space.sgu.next.core.platform.PlatformBridge.hideHotkeyLabel = { DesktopHotkey.label() }
    space.sgu.next.core.platform.PlatformBridge.setHideHotkey = { mods, vk -> DesktopHotkey.set(mods, vk) }
    space.sgu.next.core.platform.PlatformBridge.toggleWindowVisible = { DesktopApp.toggle() }
    space.sgu.next.core.platform.PlatformBridge.vkOfKeyEvent = { e ->
        (e.nativeKeyEvent as? java.awt.event.KeyEvent)?.keyCode ?: 0
    }
    space.sgu.next.core.platform.PlatformBridge.keyNameOf = { vk ->
        java.awt.event.KeyEvent.getKeyText(vk)
    }
    space.sgu.next.core.platform.PlatformBridge.openBrowser = { url ->
        runCatching {
            val uri = java.net.URI(url)
            if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                java.awt.Desktop.getDesktop().browse(uri)
                true
            } else if (System.getProperty("os.name").orEmpty().startsWith("Windows")) {
                ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start()
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }
    space.sgu.next.core.platform.PlatformBridge.pickJsonFileToRead = { title, onResult ->
        javax.swing.SwingUtilities.invokeLater {
            val dialog = java.awt.FileDialog(DesktopApp.frame, title, java.awt.FileDialog.LOAD).apply {
                file = "*.json"
                isVisible = true
            }
            val selected = if (dialog.directory != null && dialog.file != null) File(dialog.directory, dialog.file) else null
            val text = selected?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
            onResult(text)
        }
    }
    space.sgu.next.core.platform.PlatformBridge.pickJsonFileToSave = { title, defaultName, onResult ->
        javax.swing.SwingUtilities.invokeLater {
            val dialog = java.awt.FileDialog(DesktopApp.frame, title, java.awt.FileDialog.SAVE).apply {
                file = defaultName
                isVisible = true
            }
            val selected = if (dialog.directory != null && dialog.file != null) File(dialog.directory, dialog.file) else null
            onResult(selected)
        }
    }
    space.sgu.next.core.platform.PlatformBridge.pickFileToOpen = { title, pattern, onResult ->
        javax.swing.SwingUtilities.invokeLater {
            val dialog = java.awt.FileDialog(DesktopApp.frame, title, java.awt.FileDialog.LOAD).apply {
                if (pattern.isNotBlank()) file = pattern
                isVisible = true
            }
            val selected = if (dialog.directory != null && dialog.file != null) File(dialog.directory, dialog.file) else null
            onResult(selected)
        }
    }
    space.sgu.next.core.platform.PlatformBridge.pickFileToSave = { title, defaultName, onResult ->
        javax.swing.SwingUtilities.invokeLater {
            val dialog = java.awt.FileDialog(DesktopApp.frame, title, java.awt.FileDialog.SAVE).apply {
                file = defaultName
                isVisible = true
            }
            val selected = if (dialog.directory != null && dialog.file != null) File(dialog.directory, dialog.file) else null
            onResult(selected)
        }
    }
    space.sgu.next.core.platform.PlatformBridge.copyTextToClipboard = { text ->
        runCatching {
            val sel = java.awt.datatransfer.StringSelection(text)
            java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(sel, sel)
            DesktopToast.show("복사했어요", false)
        }
    }
    space.sgu.next.core.platform.PlatformBridge.readClipboardImage = {
        runCatching {
            val cb = java.awt.Toolkit.getDefaultToolkit().systemClipboard
            if (!cb.isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.imageFlavor)) {
                null
            } else {
                val img = cb.getData(java.awt.datatransfer.DataFlavor.imageFlavor) as? java.awt.Image
                if (img == null) {
                    null
                } else {
                    val w = img.getWidth(null)
                    val h = img.getHeight(null)
                    if (w <= 0 || h <= 0) {
                        null
                    } else {
                        val buffered = if (img is java.awt.image.BufferedImage) {
                            img
                        } else {
                            java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB).also { bi ->
                                val g = bi.createGraphics()
                                g.drawImage(img, 0, 0, null)
                                g.dispose()
                            }
                        }
                        val baos = java.io.ByteArrayOutputStream()
                        javax.imageio.ImageIO.write(buffered, "png", baos)
                        "image/png" to baos.toByteArray()
                    }
                }
            }
        }.getOrNull()
    }
    space.sgu.next.core.platform.PlatformBridge.readBundledAssetText = { assetName ->
        runCatching {
            val cl = DesktopApp::class.java.classLoader
            cl?.getResourceAsStream("assets/$assetName")?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        }.getOrNull()
    }

    val container = AppContainer(DesktopApp.ctx.filesDir)
    container.preloadReadOnly()
    DesktopHotkey.onHotkey = { DesktopApp.toggle() }
    DesktopHotkey.start()

    application {
        val state = rememberWindowState(width = 1280.dp, height = 860.dp)
        val trayState = androidx.compose.ui.window.rememberTrayState()
        val fallbackIcon = rememberVectorPainter(Icons.Filled.AutoAwesome)
        val appIcon = androidx.compose.runtime.remember {
            runCatching {
                val bytes = (
                    DesktopApp::class.java.getResourceAsStream("/icon/app_icon.png")
                        ?: DesktopApp::class.java.getResourceAsStream("/app_icon.png")
                    )?.use { it.readBytes() }
                if (bytes != null) {
                    val img = org.jetbrains.skia.Image.makeFromEncoded(bytes)
                    androidx.compose.ui.graphics.painter.BitmapPainter(img.toComposeImageBitmap())
                } else null
            }.getOrNull()
        } ?: fallbackIcon
        notifyTray = { title, body ->
            runCatching {
                trayState.sendNotification(androidx.compose.ui.window.Notification(title, body))
            }
        }
        Tray(
            state = trayState,
            icon = appIcon,
            tooltip = "Nami next (${DesktopHotkey.label()})",
            onAction = { DesktopApp.toggle() },
            menu = {
                Item(if (DesktopApp.visible) "숨기기" else "보이기", onClick = { DesktopApp.toggle() })
                Item("종료", onClick = ::exitApplication)
            },
        )
        Window(
            onCloseRequest = ::exitApplication,
            state = state,
            title = "Nami next",
            icon = appIcon,
            visible = DesktopApp.visible,
            onPreviewKeyEvent = { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) DesktopBack.back() else false
            },
        ) {
            DesktopApp.frame = window
            LaunchedEffect(DesktopApp.visible) {
                if (DesktopApp.visible) {
                    delay(60)
                    DesktopApp.bringToFront()
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                CompositionLocalProvider(
                    LocalConfiguration provides Configuration(maxWidth.value.toInt(), maxHeight.value.toInt()),
                ) {
                    NamiTheme { MainShell(container = container) }
                    DesktopToast.Host()
                }
            }
        }
    }
}
