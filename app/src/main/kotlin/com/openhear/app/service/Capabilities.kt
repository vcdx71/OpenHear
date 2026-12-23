package com.openhear.app.service

import com.openhear.protocol.Frames
import com.openhear.protocol.Side

/**
 * Derived hardware & fitting capabilities for the currently connected hearing aids.
 * When no aids are connected yet, defaults stay permissive so the user can inspect
 * available features before pairing; once aids connect, unsupported controls hide cleanly.
 */
data class AidCapabilities(
    val hasConnectedAid: Boolean,
    val hasDualAids: Boolean,
    val availableSides: Set<Side>,
    val supportsSound: Boolean,
    val supportsTinnitus: Boolean,
    val supportsAuracast: Boolean,
    val supportsPushButton: Boolean,
    val supportsChirp: Boolean,
    val supportsTapControls: Boolean,
    val supportsReceiverCheck: Boolean,
    val readOnly: Boolean,
) {
    companion object {
        fun resolve(
            uiMap: Map<String, AidUiState>,
            infoMap: Map<String, AidDeviceInfo>,
            sidesMap: Map<String, Side>,
            savedSideOf: (String) -> Side?,
            demoMode: Boolean,
        ): AidCapabilities {
            val connected = uiMap.isNotEmpty()
            val resolvedSides = uiMap.keys.mapNotNull { sidesMap[it] ?: savedSideOf(it) }.toSet()
            val hasDual = resolvedSides.contains(Side.LEFT) && resolvedSides.contains(Side.RIGHT)
            val readOnly = infoMap.values.any { it.readOnly }

            val supportsSound = !connected ||
                uiMap.values.any { it.sound != null } ||
                infoMap.values.any { it.supportsSound }

            val supportsTinnitus = uiMap.values.any { st ->
                val p = st.program
                p != null && st.tinnitusPrograms?.contains(p) == true && st.sound?.tinnitus != null
            }

            // Keep Auracast visible until BASS service probing finishes (hasBass == null) or when supported.
            val supportsAuracast = demoMode || !connected || uiMap.values.any { it.hasBass != false }

            val supportsPushButton = demoMode || !connected || infoMap.values.any { it.supportsPushButton }

            val supportsChirp = demoMode || !connected || infoMap.values.any { it.supportsChirp && !it.readOnly }

            val supportsTapControls = uiMap.values.any { st ->
                st.tap?.let { v -> Frames.tapAllowCalls(v) || Frames.tapAllowProgram(v) } == true
            }

            val supportsReceiverCheck = demoMode || !connected || uiMap.values.any { it.receiver != null }

            return AidCapabilities(
                hasConnectedAid = connected,
                hasDualAids = hasDual,
                availableSides = if (resolvedSides.isEmpty()) setOf(Side.LEFT, Side.RIGHT) else resolvedSides,
                supportsSound = supportsSound,
                supportsTinnitus = supportsTinnitus,
                supportsAuracast = supportsAuracast,
                supportsPushButton = supportsPushButton,
                supportsChirp = supportsChirp,
                supportsTapControls = supportsTapControls,
                supportsReceiverCheck = supportsReceiverCheck,
                readOnly = readOnly,
            )
        }
    }
}
