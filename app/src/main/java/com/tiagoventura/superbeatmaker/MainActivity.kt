package com.tiagoventura.superbeatmaker

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tiagoventura.superbeatmaker.ui.*

class MainActivity : ComponentActivity() {
    private val vm: Studio by viewModels()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        if (b == null) handle(intent)
        setContent {
            Theme {
                val snack = remember { SnackbarHostState() }
                LaunchedEffect(vm.message) { vm.message?.let { m -> vm.message = null; snack.showSnackbar(m) } }
                LaunchedEffect(vm.playing) { if (vm.playing) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    when (vm.screen) { Screen.STUDIO -> StudioScreen(vm); Screen.SEARCH -> SearchScreen(vm); Screen.TRIM -> TrimScreen(vm) }
                    SnackbarHost(snack, Modifier.align(Alignment.TopCenter).padding(top = 60.dp))
                }
            }
        }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); handle(i) }
    private fun handle(i: Intent?) { if (i?.action == Intent.ACTION_SEND) i.getStringExtra(Intent.EXTRA_TEXT)?.let { vm.shared(it) } }
    override fun onStart() { super.onStart(); com.tiagoventura.superbeatmaker.net.Updater.auto() }
    override fun onStop() { super.onStop(); if (!isChangingConfigurations) { vm.mic.pause(); vm.quiet(); vm.flush() } }
}
