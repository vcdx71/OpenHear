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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.HomeRepairService
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.openhear.app.data.PreferencesStore
import com.openhear.app.service.AidCapabilities
import com.openhear.app.service.AudioRoutingController
import com.openhear.app.service.OpenHearService
import com.openhear.app.ui.screens.AidDetailSheet
import com.openhear.app.ui.screens.NowScreen
import com.openhear.app.ui.screens.ScenesScreen
import com.openhear.app.ui.screens.SetupScreen
import com.openhear.app.ui.screens.SoundScreen
import com.openhear.app.ui.screens.ToolsScreen
import com.openhear.app.ui.theme.LocalBottomBarInset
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
        AudioRoutingController.ensureStarted(this)
        enableEdgeToEdge()
        setContent { OpenHearApp() }
    }

    override fun onResume() {
        super.onResume()
        AudioRoutingController.refresh(this)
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
        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val floatingClearance = navBarBottom + 94.dp

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalBottomBarInset provides floatingClearance) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding(),
                    ) {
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

                // Subtle bottom edge fade behind the floating navigation dock
                val bg = MaterialTheme.colorScheme.background
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(floatingClearance)
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.Transparent,
                                    0.52f to bg.copy(alpha = 0.65f),
                                    1.0f to bg.copy(alpha = 0.94f),
                                ),
                            ),
                        ),
                )

                FloatingNavigationBar(
                    tabs = tabs,
                    selectedTab = selectedTab,
                    onSelect = { selectedTab = it },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }

        inspectAddress?.let { addr ->
            AidDetailSheet(address = addr, onDismiss = { inspectAddress = null })
        }
    }
}

@Composable
private fun FloatingNavigationBar(
    tabs: List<AppTab>,
    selectedTab: AppTab,
    onSelect: (AppTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val isLight = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val dockColor = if (isLight) {
        MaterialTheme.colorScheme.surfaceContainerLowest
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isLight) 0.9f else 0.75f)

    Surface(
        modifier = modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth(),
        shape = RoundedCornerShape(32.dp),
        color = dockColor,
        shadowElevation = if (isLight) 10.dp else 12.dp,
        tonalElevation = 0.dp,
        border = BorderStroke(0.8.dp, borderColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                val isSelected = tab == selectedTab
                val pillColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    animationSpec = tween(180),
                    label = "navPill",
                )
                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = tween(180),
                    label = "navContent",
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(26.dp))
                        .background(pillColor)
                        .semantics { selected = isSelected }
                        .clickable(role = Role.Tab) {
                            if (!isSelected) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(tab)
                            }
                        }
                        .padding(vertical = 7.dp, horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = contentColor,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = contentColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
