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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.HomeRepairService
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.openhear.app.data.PreferencesStore
import com.openhear.app.service.AidCapabilities
import com.openhear.app.service.OpenHearService
import com.openhear.app.ui.components.HairlineDivider
import com.openhear.app.ui.screens.AidDetailSheet
import com.openhear.app.ui.screens.NowScreen
import com.openhear.app.ui.screens.ScenesScreen
import com.openhear.app.ui.screens.SetupScreen
import com.openhear.app.ui.screens.SoundScreen
import com.openhear.app.ui.screens.ToolsScreen
import com.openhear.app.ui.theme.OpenHearTheme

private enum class AppTab(val label: String, val icon: ImageVector) {
    NOW("Now", Icons.Rounded.Hearing),
    SOUND("Sound", Icons.Rounded.Equalizer),
    SCENES("Scenes", Icons.Rounded.Bookmarks),
    TOOLS("Tools", Icons.Rounded.HomeRepairService),
    SETUP("Setup", Icons.Rounded.Settings),
}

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
    val uiMap by OpenHearService.ui.collectAsState()
    val infoMap by OpenHearService.info.collectAsState()
    val sidesMap by OpenHearService.sides.collectAsState()

    val caps = remember(uiMap, infoMap, sidesMap, settings.demoMode) {
        AidCapabilities.resolve(uiMap, infoMap, sidesMap, prefs::sideOf, settings.demoMode)
    }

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

    val tabs = remember(caps.supportsSound) {
        buildList {
            add(AppTab.NOW)
            if (caps.supportsSound) add(AppTab.SOUND)
            add(AppTab.SCENES)
            add(AppTab.TOOLS)
            add(AppTab.SETUP)
        }
    }
    var selectedTab by remember { mutableStateOf(AppTab.NOW) }
    if (selectedTab !in tabs) selectedTab = AppTab.NOW
    var inspectAddress by remember { mutableStateOf<String?>(null) }

    OpenHearTheme(
        mode = settings.theme(),
        palette = settings.palette(),
        surfaceStyle = settings.surfaceStyle(),
        dynamicColor = settings.dynamicColor,
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                Column {
                    HairlineDivider()
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                    ) {
                        tabs.forEach { tab ->
                            NavigationBarItem(
                                selected = selectedTab == tab,
                                onClick = { selectedTab = tab },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                when (selectedTab) {
                    AppTab.NOW -> NowScreen(
                        hasBluetoothPermission = hasBt,
                        onRequestPermissions = ::requestCorePermissions,
                        onOpenSoundStudio = { if (caps.supportsSound) selectedTab = AppTab.SOUND },
                        onOpenSetup = { selectedTab = AppTab.SETUP },
                        onInspectAid = { inspectAddress = it },
                    )
                    AppTab.SOUND -> SoundScreen(
                        onRequestMicPermission = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    )
                    AppTab.SCENES -> ScenesScreen(
                        onRequestLocationPermission = {
                            locLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                ),
                            )
                        },
                    )
                    AppTab.TOOLS -> ToolsScreen()
                    AppTab.SETUP -> SetupScreen(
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
