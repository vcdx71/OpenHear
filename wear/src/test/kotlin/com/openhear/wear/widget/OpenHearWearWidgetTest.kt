package com.openhear.wear.widget

import android.annotation.SuppressLint
import android.content.Context
import androidx.glance.wear.core.ContainerInfo
import androidx.glance.wear.core.WearWidgetParams
import androidx.glance.wear.core.WidgetInstanceId
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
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
}
