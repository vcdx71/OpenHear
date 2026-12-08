package com.openhear.wear.complication

import androidx.core.graphics.PathParser
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import com.openhear.sync.FavoriteSyncItem
import com.openhear.sync.WearStateSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SceneComplicationTest {

    @Test
    fun allSceneIconsParseAndRender() {
        val keys = listOf(
            "all_around", "noise", "restaurant", "music", "outdoor",
            "work", "home", "tv", "car", "lecture", "phone",
            "waves", "telecoil", "auto", "star", "muted", null,
        )
        keys.forEachIndexed { idx, key ->
            val path = PathParser.createPathFromPathData(SceneIconRenderer.pathDataFor(key))
            assertNotNull("path failed for $key", path)
            val color = SceneIconRenderer.resolveColor(null, idx)
            val badge = SceneIconRenderer.coloredBadgeBitmap(key, color)
            assertEquals(96, badge.width)
            assertEquals(96, badge.height)
            val mono = SceneIconRenderer.monochromeGlyphBitmap(key)
            assertEquals(96, mono.width)
        }
    }

    @Test
    fun quickScenesOrderAndFallback() {
        val favs = listOf(
            FavoriteSyncItem("a", "Home", "home", pinned = false),
            FavoriteSyncItem("b", "Office", "work", pinned = true),
            FavoriteSyncItem("c", "Dinner", "restaurant", pinned = true),
        )
        val custom = WearStateSnapshot(favorites = favs, quickSceneIds = listOf("c", "a"))
        assertEquals(listOf("c", "a"), custom.quickScenes().map { it.id })

        val pinnedFallback = WearStateSnapshot(favorites = favs, quickSceneIds = emptyList())
        assertEquals(listOf("b", "c"), pinnedFallback.quickScenes().map { it.id })
    }

    @Test
    fun previewDataCoversAllFourSupportedTypes() {
        val svc = Robolectric.setupService(HearingAidSceneComplicationService::class.java)
        val shortData = svc.getPreviewData(ComplicationType.SHORT_TEXT) as? ShortTextComplicationData
        assertNotNull(shortData)
        assertNotNull(shortData!!.smallImage)
        assertNotNull(shortData.smallImage!!.ambientImage)
        assertNotNull(shortData.tapAction)

        val longData = svc.getPreviewData(ComplicationType.LONG_TEXT) as? LongTextComplicationData
        assertNotNull(longData)
        assertNotNull(longData!!.smallImage)

        val smallImg = svc.getPreviewData(ComplicationType.SMALL_IMAGE) as? SmallImageComplicationData
        assertNotNull(smallImg)
        assertNotNull(smallImg!!.smallImage.ambientImage)

        val monoImg = svc.getPreviewData(ComplicationType.MONOCHROMATIC_IMAGE) as? MonochromaticImageComplicationData
        assertNotNull(monoImg)
        assertTrue(monoImg!!.tapAction != null)
    }
}
