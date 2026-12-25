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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@SuppressLint("RestrictedApi")
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpenHearWearWidgetTest {

    @Test
    fun provideWidgetData_serializesSmallAndLargeRemoteComposeDocuments() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val widget = OpenHearWearWidget()
        val cases = listOf(
            Triple(ContainerInfo.CONTAINER_TYPE_SMALL, 224f, 84f),
            Triple(ContainerInfo.CONTAINER_TYPE_LARGE, 232f, 144f),
            Triple(ContainerInfo.CONTAINER_TYPE_TILE_COMPAT, 192f, 141f),
        )
        for ((containerType, widthDp, heightDp) in cases) {
            val params = WearWidgetParams(
                instanceId = WidgetInstanceId(namespace = "test", id = containerType),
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
            assertTrue("Expected non-empty rcDocument for container $containerType", raw.rcDocument.isNotEmpty())
        }
    }

    @Test
    fun providerInfoXmlAndManifest_registerWidgetAndTileCompat() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val component = ComponentName(context, OpenHearWearWidgetService::class.java)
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
