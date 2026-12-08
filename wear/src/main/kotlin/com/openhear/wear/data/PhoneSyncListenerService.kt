package com.openhear.wear.data

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import com.openhear.sync.RssiUpdate
import com.openhear.sync.SyncPaths
import com.openhear.sync.WearStateSnapshot

class PhoneSyncListenerService : WearableListenerService() {

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        try {
            for (event in dataEvents) {
                if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == SyncPaths.STATE_ITEM) {
                    val json = DataMapItem.fromDataItem(event.dataItem).dataMap.getString(SyncPaths.STATE_KEY)
                    json?.let { WearStateSnapshot.decode(it) }?.let { snap ->
                        WearStateStore.saveSnapshot(applicationContext, snap)
                    }
                }
            }
        } finally {
            dataEvents.release()
        }
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        when (messageEvent.path) {
            SyncPaths.RSSI_MESSAGE -> {
                RssiUpdate.decode(messageEvent.data)?.let { WearStateStore.updateRssi(it) }
            }
            SyncPaths.PING -> {
                runCatching {
                    Wearable.getMessageClient(applicationContext)
                        .sendMessage(messageEvent.sourceNodeId, SyncPaths.PONG, "pong".toByteArray())
                }
            }
        }
    }
}
