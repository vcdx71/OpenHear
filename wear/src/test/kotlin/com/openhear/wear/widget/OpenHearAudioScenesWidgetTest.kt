package com.openhear.wear.widget

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.glance.wear.core.ContainerInfo
import androidx.glance.wear.core.WearWidgetParams
import androidx.glance.wear.core.WearWidgetProviderInfo
import androidx.glance.wear.core.WidgetInstanceId
import androidx.test.core.app.ApplicationProvider
import com.openhear.sync.FavoriteSyncItem
import com.openhear.sync.ProgramSyncItem
import com.openhear.sync.WearStateSnapshot
import com.openhear.wear.data.WearStateStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@SuppressLint("RestrictedApi")
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpenHearAudioScenesWidgetTest {

    @Test
    fun buildBottomSlots_handlesAllSceneAndProgramCounts() {
        // Offline / null
        val offline = AudioScenesWidgetModel.buildBottomSlots(null)
        assertEquals(1, offline.size)
        assertTrue(offline[0] is AudioScenesWidgetModel.BottomSlot.OpenApp)

        // 1..3 quick scenes -> all direct buttons
        val threeScenes = WearStateSnapshot.sampleDemo().copy(
            quickSceneIds = listOf("fav-office", "fav-dinner", "fav-music"),
            activeSceneId = "fav-dinner",
        )
        val slots3 = AudioScenesWidgetModel.buildBottomSlots(threeScenes)
        assertEquals(3, slots3.size)
        assertTrue(slots3.all { it is AudioScenesWidgetModel.BottomSlot.DirectScene })
        assertTrue((slots3[1] as AudioScenesWidgetModel.BottomSlot.DirectScene).active)
        assertFalse((slots3[0] as AudioScenesWidgetModel.BottomSlot.DirectScene).active)

        // 4+ quick scenes with active at index 3 -> active scene promoted into visible pair + Next slot
        val fourFavs = listOf(
            FavoriteSyncItem("s1", "Office", "work"),
            FavoriteSyncItem("s2", "Dinner", "restaurant"),
            FavoriteSyncItem("s3", "Music", "music"),
            FavoriteSyncItem("s4", "TV", "tv"),
        )
        val fourSnap = WearStateSnapshot.sampleDemo().copy(
            favorites = fourFavs,
            quickSceneIds = listOf("s1", "s2", "s3", "s4"),
            activeSceneId = "s4",
        )
        val slots4 = AudioScenesWidgetModel.buildBottomSlots(fourSnap)
        assertEquals(3, slots4.size)
        assertEquals("s4", (slots4[0] as AudioScenesWidgetModel.BottomSlot.DirectScene).scene.id)
        assertTrue((slots4[0] as AudioScenesWidgetModel.BottomSlot.DirectScene).active)
        assertEquals("s1", (slots4[1] as AudioScenesWidgetModel.BottomSlot.DirectScene).scene.id)
        val cycle = slots4[2] as AudioScenesWidgetModel.BottomSlot.CycleScene
        assertEquals("4/4", cycle.positionTag)

        // 0 saved scenes -> falls back to hardware programs
        val progsOnly = WearStateSnapshot.sampleDemo().copy(
            favorites = emptyList(),
            quickSceneIds = emptyList(),
            activeSceneId = null,
            activeProgramIndex = 1,
            programs = listOf(
                ProgramSyncItem(0, "All-Around"),
                ProgramSyncItem(1, "Noise"),
                ProgramSyncItem(2, "Music"),
                ProgramSyncItem(3, "Outdoor"),
            ),
        )
        val progSlots = AudioScenesWidgetModel.buildBottomSlots(progsOnly)
        assertEquals(3, progSlots.size)
        assertTrue(progSlots.all { it is AudioScenesWidgetModel.BottomSlot.DirectProgram })
        assertTrue((progSlots[1] as AudioScenesWidgetModel.BottomSlot.DirectProgram).active)
    }

    @Test
    fun routingSubtitlesAndCompactSummaryReflectState() {
        val active = WearStateSnapshot.sampleDemo().copy(
            mediaRoutingToAids = true,
            callRoutingToAids = false,
            routingControlAvailable = true,
            demoMode = false,
        )
        assertTrue(AudioScenesWidgetModel.canDirectToggle(active))
        assertEquals("Aids", AudioScenesWidgetModel.routingSubtitle(active, true, "Phone"))
        assertEquals("Phone", AudioScenesWidgetModel.routingSubtitle(active, false, "Phone"))
        assertEquals("Quiet Office", AudioScenesWidgetModel.compactSceneHeadline(active))
        assertEquals("1/2", AudioScenesWidgetModel.compactSceneSubline(active))

        val noShizuku = active.copy(routingControlAvailable = false, demoMode = false)
        assertFalse(AudioScenesWidgetModel.canDirectToggle(noShizuku))
        assertEquals("Setup", AudioScenesWidgetModel.routingSubtitle(noShizuku, true, "Phone"))
        assertEquals("Offline", AudioScenesWidgetModel.routingSubtitle(null, true, "Phone"))
    }

    @Test
    fun provideWidgetData_serializesSmallAndLargeAcrossSnapshots() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val widget = OpenHearAudioScenesWidget()
        val snapshots = listOf(
            null,
            WearStateSnapshot.sampleDemo(),
            WearStateSnapshot.sampleDemo().copy(
                mediaRoutingToAids = false,
                callRoutingToAids = false,
                favorites = listOf(
                    FavoriteSyncItem("s1", "Office", "work"),
                    FavoriteSyncItem("s2", "Dinner", "restaurant"),
                    FavoriteSyncItem("s3", "Music", "music"),
                    FavoriteSyncItem("s4", "TV", "tv"),
                ),
                quickSceneIds = listOf("s1", "s2", "s3", "s4"),
                activeSceneId = "s3",
            ),
            WearStateSnapshot.sampleDemo().copy(
                favorites = emptyList(),
                quickSceneIds = emptyList(),
                activeSceneId = null,
                routingControlAvailable = false,
                demoMode = false,
            ),
        )
        val containers = listOf(
            Triple(ContainerInfo.CONTAINER_TYPE_SMALL, 224f, 84f),
            Triple(ContainerInfo.CONTAINER_TYPE_LARGE, 232f, 144f),
            Triple(ContainerInfo.CONTAINER_TYPE_TILE_COMPAT, 192f, 141f),
        )

        for ((snapIdx, snap) in snapshots.withIndex()) {
            if (snap != null) {
                WearStateStore.saveSnapshot(context, snap)
            }
            for ((containerType, widthDp, heightDp) in containers) {
                val params = WearWidgetParams(
                    instanceId = WidgetInstanceId(namespace = "test", id = snapIdx * 10 + containerType),
                    containerType = containerType,
                    widthDp = widthDp,
                    heightDp = heightDp,
                    horizontalPaddingDp = 8f,
                    verticalPaddingDp = 8f,
                    cornerRadiusDp = 16f,
                )
                val data = widget.provideWidgetData(context, params)
                val raw = data.captureRawContent(context, params)
                assertNotNull(raw.rcDocument)
                assertTrue(
                    "Expected non-empty rcDocument for snapshot=$snapIdx container=$containerType",
                    raw.rcDocument.isNotEmpty(),
                )
            }
        }
    }

    @Test
    fun providerInfoXmlAndManifest_registerWidgetAndTileCompat() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val component = ComponentName(context, OpenHearAudioScenesWidgetService::class.java)
        val info = WearWidgetProviderInfo.parseFromService(context, component)

        assertTrue("Expected non-blank label", info.label.isNotBlank())
        assertTrue("Expected non-blank description", info.description.isNotBlank())
        assertTrue("Expected valid icon res", info.icon != 0)
        assertEquals(ContainerInfo.CONTAINER_TYPE_LARGE, info.preferredContainerType)
        assertEquals(
            setOf(ContainerInfo.CONTAINER_TYPE_SMALL, ContainerInfo.CONTAINER_TYPE_LARGE),
            info.containers.map { it.type }.toSet(),
        )
        assertTrue(
            "Unexpected unrecognised XML attributes: ${info.unrecognisedAttributes}",
            info.unrecognisedAttributes.isEmpty(),
        )

        val pm = context.packageManager
        val tileMatches = pm.queryIntentServices(
            Intent("androidx.wear.tiles.action.BIND_TILE_PROVIDER").setPackage(context.packageName),
            PackageManager.GET_META_DATA,
        )
        val widgetMatches = pm.queryIntentServices(
            Intent(WearWidgetProviderInfo.ACTION_BIND_WIDGET_PROVIDER).setPackage(context.packageName),
            PackageManager.GET_META_DATA,
        )
        val tileMatch = tileMatches.firstOrNull { it.serviceInfo.name == component.className }
        assertNotNull("Service must match BIND_TILE_PROVIDER for Wear tile/widget pickers", tileMatch)
        assertTrue(
            "Service must match BIND_WIDGET_PROVIDER",
            widgetMatches.any { it.serviceInfo.name == component.className },
        )
        val previewRes = tileMatch!!.serviceInfo.metaData?.getInt("androidx.wear.tiles.PREVIEW", 0) ?: 0
        assertTrue("Expected non-zero androidx.wear.tiles.PREVIEW drawable", previewRes != 0)
    }
}
