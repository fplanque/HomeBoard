package com.evofactory.homeboard

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    @Test
    fun normalizeOrderPreservesSavedAndAppendsMissing() {
        val normalized = HomeRowKind.normalizeOrder(listOf("ha", "unknown", "apps", "ha"))
        assertEquals(
            listOf(
                HomeRowKind.HomeAssistant,
                HomeRowKind.Apps,
                HomeRowKind.ContinueWatching,
                HomeRowKind.Clips,
            ),
            normalized,
        )
    }

    @Test
    fun moveRowReordersWithinBounds() {
        var config = HomeLayoutConfig(
            visibleRows = 2,
            rowOrder = listOf(
                HomeRowKind.Apps,
                HomeRowKind.ContinueWatching,
                HomeRowKind.Clips,
                HomeRowKind.HomeAssistant,
            ),
        )
        // Moving first row up is a no-op
        assertEquals(config, config.moveRow(HomeRowKind.Apps, -1))
        // Move HomeAssistant up twice
        config = config.moveRow(HomeRowKind.HomeAssistant, -1).moveRow(HomeRowKind.HomeAssistant, -1)
        assertEquals(
            listOf(
                HomeRowKind.Apps,
                HomeRowKind.HomeAssistant,
                HomeRowKind.ContinueWatching,
                HomeRowKind.Clips,
            ),
            config.rowOrder,
        )
    }

    @Test
    fun placementLabelsReflectVisibleCountAndEnabledRows() {
        val config = HomeLayoutConfig(
            visibleRows = 2,
            rowOrder = listOf(
                HomeRowKind.Clips,
                HomeRowKind.Apps,
                HomeRowKind.HomeAssistant,
                HomeRowKind.ContinueWatching,
            ),
            enabledRows = setOf(
                HomeRowKind.Apps,
                HomeRowKind.HomeAssistant,
                HomeRowKind.ContinueWatching,
            ),
        )
        assertEquals("Off", config.placementLabel(HomeRowKind.Clips))
        assertEquals("Row 1 · On screen", config.placementLabel(HomeRowKind.Apps))
        assertEquals("Row 2 · On screen", config.placementLabel(HomeRowKind.HomeAssistant))
        assertEquals("Hidden below (scroll down)", config.placementLabel(HomeRowKind.ContinueWatching))
    }

    @Test
    fun viewportFirstVisibleRowSlidesOnlyWhenEnteringHiddenBelowRows() {
        // 4 total rows, 2 visible on screen: rows 0 and 1 stay at scroll 0; row 2 shifts to 1; row 3 shifts to 2
        assertEquals(0, viewportFirstVisibleRow(totalRows = 4, visibleCount = 2, activeRowIndex = -1))
        assertEquals(0, viewportFirstVisibleRow(totalRows = 4, visibleCount = 2, activeRowIndex = 0))
        assertEquals(0, viewportFirstVisibleRow(totalRows = 4, visibleCount = 2, activeRowIndex = 1))
        assertEquals(1, viewportFirstVisibleRow(totalRows = 4, visibleCount = 2, activeRowIndex = 2))
        assertEquals(2, viewportFirstVisibleRow(totalRows = 4, visibleCount = 2, activeRowIndex = 3))
    }

    @Test
    fun rowMetricsCompactAsVisibleRowCountGrows() {
        val screenWidth = 960.dp
        val m1 = rowMetricsFor(1, PanelSplit.Camera60)
        val m2 = rowMetricsFor(2, PanelSplit.Camera60)
        val m3 = rowMetricsFor(3, PanelSplit.Camera60)
        assertTrue(m2.rowHeight(screenWidth) < m1.rowHeight(screenWidth))
        assertTrue(m3.rowHeight(screenWidth) < m2.rowHeight(screenWidth))
    }

    @Test
    fun firstSlotUnderPanelTracksCameraWidth() {
        val metrics = rowMetricsFor(2, PanelSplit.Camera60)
        val narrowSlot = metrics.firstSlotUnderPanel(maxWidth = 960.dp, cameraWidth = 360.dp)
        val wideSlot = metrics.firstSlotUnderPanel(maxWidth = 960.dp, cameraWidth = 540.dp)
        assertTrue(wideSlot > narrowSlot)
    }

    @Test
    fun typographyScalesAndColorPresetsProduceDistinctSchemes() {
        val base = appTypography(FontScalePreset.Default.scale)
        val large = appTypography(FontScalePreset.Large.scale)
        assertTrue(large.bodyMedium.fontSize.value > base.bodyMedium.fontSize.value)
        assertTrue(large.titleMedium.fontSize.value > base.titleMedium.fontSize.value)

        val defaultColors = appColorScheme(FontColorPreset.SoftGray)
        val amberColors = appColorScheme(FontColorPreset.Amber)
        assertNotEquals(defaultColors.onSurface, amberColors.onSurface)
        assertEquals(FontColorPreset.Amber.color, amberColors.onSurface)
        FontColorPreset.entries.forEach { preset ->
            val colors = appColorScheme(preset)
            assertEquals(preset.color, colors.onSurface)
            assertEquals(preset.color, colors.onBackground)
        }
    }

    @Test
    fun upgradeDefaultsMatchStockAppearance() {
        val defaults = HomeLayoutConfig()
        assertEquals(1, defaults.clampedVisibleRows)
        assertEquals(PanelSplit.Auto, defaults.panelSplit)
        assertEquals(HomeRowKind.Apps, defaults.orderedEnabledRows.first())
    }
}
