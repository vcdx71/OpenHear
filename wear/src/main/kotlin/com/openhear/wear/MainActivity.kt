package com.openhear.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.foundation.rememberAmbientModeManager
import com.openhear.wear.data.WearStateStore
import com.openhear.wear.ui.OpenHearWearApp
import com.openhear.wear.ui.OpenHearWearTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WearStateStore.currentOrCached(this)
        setContent {
            val ambientManager = rememberAmbientModeManager()
            CompositionLocalProvider(LocalAmbientModeManager provides ambientManager) {
                OpenHearWearTheme {
                    val snapshot by WearStateStore.snapshot.collectAsState()
                    val reachable by WearStateStore.phoneReachable.collectAsState()
                    OpenHearWearApp(
                        snapshot = snapshot,
                        phoneReachable = reachable,
                        onCommand = { cmd -> WearStateStore.sendCommand(this, cmd) },
                        onRefresh = { WearStateStore.refreshFromPhone(this) },
                        onEnablePreview = { WearStateStore.enableLocalPreview(this) },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        WearStateStore.refreshFromPhone(this)
    }
}
