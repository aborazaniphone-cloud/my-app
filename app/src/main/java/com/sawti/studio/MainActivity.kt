package com.sawti.studio

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.sawti.studio.ui.AppFonts
import com.sawti.studio.ui.MainScreen
import com.sawti.studio.ui.SawtiTheme

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppFonts.init(applicationContext)
        if (savedInstanceState == null) handleShare(intent)
        com.sawti.studio.wa.WaInbox.init(applicationContext)
        if (com.sawti.studio.wa.WaInbox.enabled && android.provider.Settings.canDrawOverlays(this)) {
            try { com.sawti.studio.wa.BubbleService.start(this) } catch (_: Exception) { }
        }
        setContent {
            SawtiTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    MainScreen(vm)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(intent: Intent?) {
        if (intent == null) return
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_SEND -> streamOf(intent)
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val list = if (Build.VERSION.SDK_INT >= 33)
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                list?.firstOrNull()
            }
            Intent.ACTION_VIEW -> intent.data
            else -> null
        } ?: intent.clipData?.takeIf { it.itemCount > 0 && intent.action != Intent.ACTION_MAIN }?.getItemAt(0)?.uri
        if (uri != null) vm.receiveShared(uri)
    }

    private fun streamOf(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vm.stopRecording()
    }
}
