package space.sgu.next

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import space.sgu.next.core.platform.PlatformBridge
import space.sgu.next.ui.main.MainShell
import space.sgu.next.ui.theme.NamiTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val bars = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        super.onCreate(savedInstanceState)

        PlatformBridge.isDesktop = false
        PlatformBridge.openBrowser = { url ->
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                true
            }.getOrDefault(false)
        }
        PlatformBridge.copyTextToClipboard = { text ->
            runCatching {
                val cm = getSystemService(android.content.ClipboardManager::class.java)
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("Nami next", text))
            }
        }
        PlatformBridge.readBundledAssetText = { assetName ->
            runCatching {
                assets.open(assetName).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrNull()
        }

        val container = (application as NamiApplication).container
        setContent {
            NamiTheme {
                MainShell(container = container)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        AndroidKeepAlive.appVisible = true
    }

    override fun onStop() {
        AndroidKeepAlive.appVisible = false
        super.onStop()
    }
}
