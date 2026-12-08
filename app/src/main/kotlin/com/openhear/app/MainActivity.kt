package com.openhear.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.openhear.app.data.PreferencesStore
import com.openhear.app.service.OpenHearService
import com.openhear.app.ui.screens.AidDetailSheet
import com.openhear.app.ui.screens.NowScreen
import com.openhear.app.ui.screens.ScenesScreen
import com.openhear.app.ui.screens.SetupScreen
import com.openhear.app.ui.screens.SoundScreen
import com.openhear.app.ui.screens.ToolsScreen
import com.openhear.app.ui.theme.OpenHearTheme

private data class NavTab(val label: String, val icon: ImageVector)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { OpenHearApp() }
    }

    override fun onResume() {
        super.onResume()
        if (hasBtConnect()) {
            OpenHearService.start(this)
            OpenHearService.kickReconnect()
        }
    }

    private fun hasBtConnect(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
}

@Composable
private fun OpenHearApp() {
    val context = LocalContext.current
    val prefs = remember { PreferencesStore.get(context) }
    val settings by prefs.settings.collectAsState()

    var hasBt by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }

    val btLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        hasBt = res[Manifest.permission.BLUETOOTH_CONNECT] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        if (hasBt) OpenHearService.start(context)
    }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    fun requestCorePermissions() {
        val perms = buildList {
            add(Manifest.permission.BLUETOOTH_CONNECT)
            add(Manifest.permission.BLUETOOTH_SCAN)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        btLauncher.launch(perms.toTypedArray())
    }

    LaunchedEffect(hasBt, settings.demoMode) {
        if (hasBt) {
            OpenHearService.start(context)
        } else if (settings.demoMode) {
            com.openhear.app.service.DemoController.activate()
        }
    }

    val tabs = remember {
        listOf(
            NavTab("Now", Icons.Rounded.Hearing),
            NavTab("Sound", Icons.Rounded.Equalizer),
            NavTab("Scenes", Icons.Rounded.AutoAwesome),
            NavTab("Tools", Icons.Rounded.Build),
            NavTab("Setup", Icons.Rounded.Settings),
        )
    }
    var selectedTab by remember { mutableIntStateOf(0) }
    var inspectAddress by remember { mutableStateOf<String?>(null) }

    OpenHearTheme(mode = settings.theme(), dynamicColor = settings.dynamicColor) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    tabs.forEachIndexed { idx, tab ->
                        NavigationBarItem(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label, maxLines = 1) },
                        )
                    }
                }
            },
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                when (selectedTab) {
                    0 -> NowScreen(
                        hasBluetoothPermission = hasBt,
                        onRequestPermissions = ::requestCorePermissions,
                        onOpenSoundStudio = { selectedTab = 1 },
                        onOpenSetup = { selectedTab = 4 },
                        onInspectAid = { inspectAddress = it },
                    )
                    1 -> SoundScreen(
                        onRequestMicPermission = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    )
                    2 -> ScenesScreen(
                        onRequestLocationPermission = {
                            locLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                ),
                            )
                        },
                    )
                    3 -> ToolsScreen()
                    else -> SetupScreen(
                        hasBluetoothPermission = hasBt,
                        onRequestPermissions = ::requestCorePermissions,
                    )
                }
            }
        }

        inspectAddress?.let { addr ->
            AidDetailSheet(address = addr, onDismiss = { inspectAddress = null })
        }
    }
}
