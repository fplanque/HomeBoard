package com.evofactory.homeboard

import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

const val MIN_VISIBLE_HOME_ROWS = 1
const val MAX_VISIBLE_HOME_ROWS = 3

/** What a horizontal row at the bottom of the Home screen can display. */
enum class HomeRowKind(val key: String, val label: String, val icon: String) {
    Apps("apps", "Apps", "mdi:apps"),
    ContinueWatching("continue", "Continue Watching", "mdi:play-box-outline"),
    Clips("clips", "Clips", "mdi:cctv"),
    HomeAssistant("ha", "Home Assistant", "mdi:home-assistant");

    companion object {
        fun fromKey(key: String?): HomeRowKind? = entries.find { it.key == key }

        /** Preserves saved order, deduplicates, and appends any missing kinds at the end. */
        fun normalizeOrder(keys: Iterable<String>): List<HomeRowKind> {
            val seen = LinkedHashSet<HomeRowKind>()
            keys.mapNotNull(::fromKey).forEach(seen::add)
            entries.forEach(seen::add)
            return seen.toList()
        }
    }
}

/** Preset horizontal proportions between the Camera (left) and Home Assistant (right) panels. */
enum class PanelSplit(val key: String, val label: String, val cameraShare: Float) {
    Auto("auto", "Auto", 0f),
    Camera40("40-60", "40 / 60", 0.41f),
    Camera50("50-50", "50 / 50", 0.50f),
    Camera60("60-40", "60 / 40", 0.59f),
    Camera70("70-30", "70 / 30", 0.69f);

    companion object {
        fun fromKey(key: String?): PanelSplit = entries.find { it.key == key } ?: Auto
    }
}

/** User-configurable Home screen row layout and Camera / Home Assistant panel split. */
data class HomeLayoutConfig(
    val visibleRows: Int = 1,
    val rowOrder: List<HomeRowKind> = HomeRowKind.entries,
    val enabledRows: Set<HomeRowKind> = DEFAULT_ENABLED_ROWS,
    val panelSplit: PanelSplit = PanelSplit.Auto,
) {
    val clampedVisibleRows: Int get() = visibleRows.coerceIn(MIN_VISIBLE_HOME_ROWS, MAX_VISIBLE_HOME_ROWS)

    /** Enabled rows in top-to-bottom order. */
    val orderedEnabledRows: List<HomeRowKind>
        get() = HomeRowKind.normalizeOrder(rowOrder.map { it.key }).filter { it in enabledRows }

    /** Moves [kind] up (-1) or down (+1) in [rowOrder]. */
    fun moveRow(kind: HomeRowKind, delta: Int): HomeLayoutConfig {
        val current = HomeRowKind.normalizeOrder(rowOrder.map { it.key }).toMutableList()
        val index = current.indexOf(kind)
        if (index < 0) return this
        val target = (index + delta).coerceIn(0, current.lastIndex)
        if (target == index) return this
        current.removeAt(index)
        current.add(target, kind)
        return copy(rowOrder = current)
    }

    /** Toggles [kind] enabled or disabled. */
    fun toggleRow(kind: HomeRowKind): HomeLayoutConfig {
        val updated = if (kind in enabledRows) enabledRows - kind else enabledRows + kind
        return copy(enabledRows = updated)
    }

    /** Human-readable placement description for [kind] in the Appearance settings list. */
    fun placementLabel(kind: HomeRowKind): String {
        if (kind !in enabledRows) return "Off"
        val enabledIndex = orderedEnabledRows.indexOf(kind)
        return if (enabledIndex in 0 until clampedVisibleRows) {
            "Row ${enabledIndex + 1} · On screen"
        } else {
            "Hidden below (scroll down)"
        }
    }

    companion object {
        val DEFAULT_ENABLED_ROWS: Set<HomeRowKind> = setOf(
            HomeRowKind.Apps,
            HomeRowKind.ContinueWatching,
            HomeRowKind.Clips,
        )
    }
}

/** Shared card sizing across all bottom row types so multiple visible/sliding rows match heights. */
data class HomeRowMetrics(
    val visibleTiles: Float = 5.5f,
    val tileSpacing: Dp = EdgePadding,
    val tileGrowRoom: Dp = 12.dp,
    val focusSlot: Int = 2,
    val lastFocusSlot: Int = 3,
    val outerVerticalMargin: Dp = 12.dp,
) {
    fun tileWidth(maxWidth: Dp): Dp =
        (maxWidth - EdgePadding - tileSpacing * visibleTiles.toInt()) / visibleTiles

    fun rowHeight(maxWidth: Dp): Dp =
        tileWidth(maxWidth) * 9f / 16f + tileGrowRoom * 2

    /** 0-based tile slot where the side panel begins above the bottom rows. */
    fun firstSlotUnderPanel(maxWidth: Dp, cameraWidth: Dp): Int {
        val step = tileWidth(maxWidth) + tileSpacing
        if (step <= 0.dp) return 3
        return ((cameraWidth + EdgePadding / 2) / step).roundToInt().coerceAtLeast(1)
    }
}

val LocalHomeRowMetrics = compositionLocalOf { HomeRowMetrics() }

/**
 * Computes card sizing for [visibleRowCount] visible rows and [panelSplit], compacting tiles when
 * 2 or 3 rows are shown simultaneously so the 16:9 camera panel above retains vertical room.
 */
fun rowMetricsFor(visibleRowCount: Int, panelSplit: PanelSplit): HomeRowMetrics = when {
    visibleRowCount <= 1 -> HomeRowMetrics(
        visibleTiles = if (panelSplit == PanelSplit.Camera70) 6.2f else 5.5f,
        tileSpacing = EdgePadding,
        tileGrowRoom = 12.dp,
        focusSlot = 2,
        lastFocusSlot = 3,
        outerVerticalMargin = 12.dp,
    )
    visibleRowCount == 2 -> HomeRowMetrics(
        visibleTiles = if (panelSplit == PanelSplit.Camera70) 8.3f else 7.3f,
        tileSpacing = 16.dp,
        tileGrowRoom = 8.dp,
        focusSlot = 2,
        lastFocusSlot = if (panelSplit == PanelSplit.Camera70) 5 else 4,
        outerVerticalMargin = 8.dp,
    )
    else -> HomeRowMetrics(
        visibleTiles = if (panelSplit == PanelSplit.Camera70) 9.8f else 9.2f,
        tileSpacing = 14.dp,
        tileGrowRoom = 6.dp,
        focusSlot = 2,
        lastFocusSlot = 6,
        outerVerticalMargin = 6.dp,
    )
}

/**
 * Pure helper computing which first row index is at the top of the viewport when [activeRowIndex]
 * is focused (-1 when focus is outside the bottom rows).
 */
fun viewportFirstVisibleRow(totalRows: Int, visibleCount: Int, activeRowIndex: Int): Int {
    if (totalRows <= 0 || visibleCount <= 0 || totalRows <= visibleCount || activeRowIndex < visibleCount) {
        return 0
    }
    return (activeRowIndex - visibleCount + 1).coerceIn(0, totalRows - visibleCount)
}

/**
 * Displays up to [visibleCount] rows simultaneously and slides smoothly when focus moves down into
 * additional hidden-below rows, keeping everything above the viewport stationary.
 */
@Composable
fun HomeRowsViewport(
    rowCount: Int,
    visibleCount: Int,
    activeRowIndex: Int,
    metrics: HomeRowMetrics,
    expectedRowHeight: Dp,
    rowContent: @Composable (index: Int) -> Unit,
) {
    if (rowCount <= 0) return
    val shownCount = visibleCount.coerceIn(1, rowCount)
    val density = LocalDensity.current
    val fallbackRowPx = with(density) { expectedRowHeight.roundToPx() }
    var measuredRowPx by remember(rowCount, metrics) { mutableIntStateOf(0) }
    val rowPx = if (measuredRowPx > 0) measuredRowPx else fallbackRowPx

    val scrollRowIndex = viewportFirstVisibleRow(rowCount, shownCount, activeRowIndex)
    val shiftPx by animateIntAsState(scrollRowIndex * rowPx, label = "HomeRowsViewport")
    val viewportHeight = with(density) { (rowPx * shownCount).toDp() }

    CompositionLocalProvider(LocalHomeRowMetrics provides metrics) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(viewportHeight)
                .clipToBounds(),
        ) {
            for (index in 0 until rowCount) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (index == 0) {
                                Modifier.onSizeChanged { if (it.height > 0) measuredRowPx = it.height }
                            } else {
                                Modifier
                            },
                        )
                        .offset { IntOffset(0, index * rowPx - shiftPx) },
                ) {
                    rowContent(index)
                }
            }
        }
    }
}
