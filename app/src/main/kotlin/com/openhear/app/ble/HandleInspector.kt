package com.openhear.app.ble

import com.openhear.protocol.Crypto
import com.openhear.protocol.Handles

enum class HandleReadStatus {
    VALUE,
    ERROR,
    TIMEOUT,
    BLOCKED,
}

data class HandleReadEntry(
    val handle: Int,
    val status: HandleReadStatus,
    val hex: String? = null,
    val ascii: String? = null,
    val detail: String? = null,
    val byteCount: Int = 0,
) {
    val isReadable: Boolean get() = status == HandleReadStatus.VALUE && hex != null

    fun displayValue(): String = when (status) {
        HandleReadStatus.VALUE -> {
            val h = hex.orEmpty()
            if (ascii != null) "$h  (\"$ascii\")" else h
        }
        HandleReadStatus.ERROR -> "ERR: ${detail ?: "failed"}"
        HandleReadStatus.TIMEOUT -> "TIMEOUT"
        HandleReadStatus.BLOCKED -> "BLOCKED (safety)"
    }
}

data class HandleSnapshot(
    val label: String,
    val address: String,
    val capturedAtLabel: String,
    val entries: Map<Int, HandleReadEntry>,
)

enum class HandleDiffKind {
    CHANGED,
    ADDED,
    REMOVED,
}

data class HandleDiff(
    val handle: Int,
    val kind: HandleDiffKind,
    val before: HandleReadEntry?,
    val after: HandleReadEntry?,
    val changedByteIndices: List<Int> = emptyList(),
)

/**
 * Pure-JVM helpers for the read-only Diagnostics Handle Inspector (formatting, safety blocklist,
 * and baseline snapshot diffing).
 */
object HandleInspector {

    /** Handles skipped during range scans so DFU / button / Auracast / fitting triggers are never probed. */
    val BLOCKED_HANDLES: Set<Int> = setOf(
        Handles.START_DFU,
        Handles.PUSH_BUTTON,
        Handles.AURACAST_CONTROL,
        Handles.START_FITTING_AUTH_WINDOW,
    )

    /** Curated list of known & notable mid-range GN 5.x handles for fast targeted reads. */
    val KNOWN_MID_HANDLES: List<Int> = listOf(
        35, 36, 37, 38, 39, 42, 48, 50, 51, 60, 66, 67, 68, 69, 70, 72,
    )

    fun fromBytes(handle: Int, bytes: ByteArray): HandleReadEntry {
        val hex = Crypto.toSpacedHex(bytes)
        val ascii = bytes
            .dropLastWhile { it.toInt() == 0 }
            .takeIf { it.isNotEmpty() && it.all { b -> val x = b.toInt() and 0xff; x in 0x20..0x7e } }
            ?.let { String(it.toByteArray(), Charsets.UTF_8) }
            ?.takeIf { it.any(Char::isLetter) }
        return HandleReadEntry(
            handle = handle,
            status = HandleReadStatus.VALUE,
            hex = hex,
            ascii = ascii,
            byteCount = bytes.size,
        )
    }

    fun fromError(handle: Int, detail: String): HandleReadEntry =
        HandleReadEntry(handle = handle, status = HandleReadStatus.ERROR, detail = detail)

    fun fromTimeout(handle: Int): HandleReadEntry =
        HandleReadEntry(handle = handle, status = HandleReadStatus.TIMEOUT)

    fun fromBlocked(handle: Int): HandleReadEntry =
        HandleReadEntry(handle = handle, status = HandleReadStatus.BLOCKED)

    fun handleLabel(handle: Int): String = "H$handle (${Handles.names[handle] ?: "unknown"})"

    fun changedByteIndices(beforeHex: String?, afterHex: String?): List<Int> {
        val a = beforeHex?.trim()?.takeIf { it.isNotEmpty() }?.split(' ').orEmpty()
        val b = afterHex?.trim()?.takeIf { it.isNotEmpty() }?.split(' ').orEmpty()
        val maxLen = maxOf(a.size, b.size)
        val out = ArrayList<Int>()
        for (i in 0 until maxLen) {
            if (a.getOrNull(i) != b.getOrNull(i)) out += i
        }
        return out
    }

    /** Formats a sorted list of byte offsets compactly (e.g. `[0, 2..4, 16]`). */
    fun formatByteRanges(indices: List<Int>): String {
        if (indices.isEmpty()) return ""
        val sorted = indices.distinct().sorted()
        val ranges = mutableListOf<String>()
        var start = sorted[0]
        var prev = sorted[0]
        for (i in 1 until sorted.size) {
            val cur = sorted[i]
            if (cur == prev + 1) {
                prev = cur
            } else {
                ranges += if (start == prev) "$start" else "$start..$prev"
                start = cur
                prev = cur
            }
        }
        ranges += if (start == prev) "$start" else "$start..$prev"
        return ranges.joinToString(", ")
    }

    /**
     * Compares readable handle values between [baseline] and [current], returning every handle
     * that changed, was added, or was absent in one snapshot. Any handle with a non-readable entry
     * (timeout/error/blocked) in either snapshot is skipped so transient read failures do not
     * create false `ADDED` or `REMOVED` diffs.
     */
    fun diff(
        baseline: Map<Int, HandleReadEntry>,
        current: Map<Int, HandleReadEntry>,
    ): List<HandleDiff> {
        val allHandles = (baseline.keys + current.keys).sorted()
        val out = ArrayList<HandleDiff>()
        for (h in allHandles) {
            val b = baseline[h]
            val c = current[h]
            if ((b != null && !b.isReadable) || (c != null && !c.isReadable)) continue
            when {
                b == null && c != null -> out += HandleDiff(h, HandleDiffKind.ADDED, null, c)
                b != null && c == null -> out += HandleDiff(h, HandleDiffKind.REMOVED, b, null)
                b != null && c != null && b.hex != c.hex -> {
                    out += HandleDiff(
                        handle = h,
                        kind = HandleDiffKind.CHANGED,
                        before = b,
                        after = c,
                        changedByteIndices = changedByteIndices(b.hex, c.hex),
                    )
                }
            }
        }
        return out
    }

    fun formatDump(
        header: String,
        entries: Map<Int, HandleReadEntry>,
        includeNonValues: Boolean = false,
    ): String {
        val rows = entries.entries
            .sortedBy { it.key }
            .filter { includeNonValues || it.value.isReadable }
            .map { (h, e) -> "${handleLabel(h)}: ${e.displayValue()}" }
        return buildString {
            if (header.isNotBlank()) appendLine("# $header")
            rows.forEachIndexed { idx, line ->
                if (idx > 0) append('\n')
                append(line)
            }
        }
    }

    fun formatDiff(
        baselineLabel: String,
        currentLabel: String,
        diffs: List<HandleDiff>,
    ): String = buildString {
        appendLine("# Diff: $baselineLabel -> $currentLabel (${diffs.size} change${if (diffs.size == 1) "" else "s"})")
        if (diffs.isEmpty()) {
            append("(no differences in readable handles)")
            return@buildString
        }
        diffs.forEachIndexed { idx, d ->
            if (idx > 0) append('\n')
            when (d.kind) {
                HandleDiffKind.CHANGED -> {
                    val rangeTag = formatByteRanges(d.changedByteIndices).takeIf { it.isNotEmpty() }?.let { " @[bytes $it]" }.orEmpty()
                    appendLine("${handleLabel(d.handle)}$rangeTag")
                    appendLine("  - ${d.before?.displayValue()}")
                    append("  + ${d.after?.displayValue()}")
                }
                HandleDiffKind.ADDED -> {
                    append("${handleLabel(d.handle)}: + ${d.after?.displayValue()}")
                }
                HandleDiffKind.REMOVED -> {
                    append("${handleLabel(d.handle)}: - ${d.before?.displayValue()}")
                }
            }
        }
    }
}
