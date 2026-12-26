package com.dynamiccore.tracker.data.tracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackerModelsAndCatalogTest {

    // -------------------------------------------------------------------------
    // TrackerItem Tests
    // -------------------------------------------------------------------------

    @Test
    fun trackerItem_defaultValuesAndNoTargetFormatting() {
        val item = TrackerItem()
        assertEquals(TrackerItem.DEFAULT_ID, item.id)
        assertEquals("Contatore", item.label)
        assertEquals(0, item.count)
        assertEquals(1, item.step)
        assertNull(item.target)
        assertEquals("#38BDF8", item.accentColorHex)
        assertEquals(TrackerState.ICON_STAR, item.iconKey)
        assertTrue(item.pinnedToPill)

        assertFalse(item.hasTarget)
        assertFalse(item.isGoalReached)
        assertEquals("0", item.compactValueText)
        assertEquals("0", item.expandedValueText)
    }

    @Test
    fun trackerItem_targetGoalReachedAndValueTextFormatting() {
        val belowGoal = TrackerItem(id = "coffee", label = "Caffè", count = 2, step = 1, target = 3)
        assertTrue(belowGoal.hasTarget)
        assertFalse(belowGoal.isGoalReached)
        assertEquals("2/3", belowGoal.compactValueText)
        assertEquals("2 / 3", belowGoal.expandedValueText)

        val exactGoal = belowGoal.copy(count = 3)
        assertTrue(exactGoal.hasTarget)
        assertTrue(exactGoal.isGoalReached)
        assertEquals("3/3", exactGoal.compactValueText)
        assertEquals("3 / 3", exactGoal.expandedValueText)

        val overGoal = belowGoal.copy(count = 5)
        assertTrue(overGoal.isGoalReached)
        assertEquals("5/3", overGoal.compactValueText)
        assertEquals("5 / 3", overGoal.expandedValueText)

        val zeroTarget = belowGoal.copy(target = 0)
        assertFalse(zeroTarget.hasTarget)
        assertFalse(zeroTarget.isGoalReached)
        assertEquals("2", zeroTarget.compactValueText)
        assertEquals("2", zeroTarget.expandedValueText)

        val negativeTarget = belowGoal.copy(target = -4)
        assertFalse(negativeTarget.hasTarget)
        assertFalse(negativeTarget.isGoalReached)
        assertEquals("2", negativeTarget.compactValueText)
    }

    // -------------------------------------------------------------------------
    // TrackerState Tests
    // -------------------------------------------------------------------------

    @Test
    fun trackerState_activeItemResolutionAndDelegatedProperties() {
        val coffee = TrackerItem(
            id = "c1",
            label = "Caffè",
            count = 3,
            step = 1,
            target = 3,
            accentColorHex = "#F59E0B",
            iconKey = TrackerState.ICON_COFFEE
        )
        val studio = TrackerItem(
            id = "s1",
            label = "Studio",
            count = 1,
            step = 2,
            target = 4,
            accentColorHex = "#38BDF8",
            iconKey = TrackerState.ICON_BOOK
        )

        val state = TrackerState(isEnabled = true, items = listOf(coffee, studio), activeItemId = "s1")
        assertEquals(studio, state.activeItem)
        assertEquals("Studio", state.label)
        assertEquals(1, state.count)
        assertEquals(2, state.step)
        assertEquals(4, state.target)
        assertEquals("#38BDF8", state.accentColorHex)
        assertEquals(TrackerState.ICON_BOOK, state.iconKey)
        assertTrue(state.hasTarget)
        assertFalse(state.isGoalReached)
        assertEquals("1/4", state.compactValueText)
        assertEquals("1 / 4", state.expandedValueText)

        // Unknown activeItemId falls back to first item
        val missingActive = state.copy(activeItemId = "nonexistent")
        assertEquals(coffee, missingActive.activeItem)
        assertTrue(missingActive.isGoalReached)

        // Empty items list falls back safely to default TrackerItem
        val emptyState = TrackerState(isEnabled = false, items = emptyList(), activeItemId = "missing")
        assertEquals(TrackerItem.DEFAULT_ID, emptyState.activeItem.id)
        assertEquals("Contatore", emptyState.label)
        assertEquals(0, emptyState.count)
    }

    @Test
    fun trackerState_pillItemsEnforcesMaxTwoPinnedAndFallsBackWhenNonePinned() {
        val i1 = TrackerItem(id = "1", label = "A", pinnedToPill = true)
        val i2 = TrackerItem(id = "2", label = "B", pinnedToPill = false)
        val i3 = TrackerItem(id = "3", label = "C", pinnedToPill = true)
        val i4 = TrackerItem(id = "4", label = "D", pinnedToPill = true)

        // More than 2 pinned -> takes first 2 pinned in order
        val threePinned = TrackerState(items = listOf(i1, i2, i3, i4))
        assertEquals(listOf("1", "3"), threePinned.pillItems().map { it.id })
        assertEquals(TrackerState.MAX_PILL_COUNTERS, threePinned.pillItems().size)

        // Exactly 1 pinned -> returns only that 1 pinned item
        val onePinned = TrackerState(items = listOf(i2, i3.copy(pinnedToPill = true), i4.copy(pinnedToPill = false)))
        assertEquals(listOf("3"), onePinned.pillItems().map { it.id })

        // Zero pinned -> falls back to first 2 items in list
        val nonePinned = TrackerState(
            items = listOf(
                i1.copy(pinnedToPill = false),
                i2.copy(pinnedToPill = false),
                i3.copy(pinnedToPill = false)
            )
        )
        assertEquals(listOf("1", "2"), nonePinned.pillItems().map { it.id })

        // Empty list -> empty pill items
        assertTrue(TrackerState(items = emptyList()).pillItems().isEmpty())
    }

    // -------------------------------------------------------------------------
    // TrackerCatalog Tests
    // -------------------------------------------------------------------------

    @Test
    fun trackerCatalog_iconsAccentsPresetsAndStepOptionsAreValidAndConsistent() {
        // Icon keys are unique and glyphFor resolves every key plus unknown fallback
        val iconKeys = TrackerCatalog.icons.map { it.key }
        assertEquals(iconKeys.size, iconKeys.toSet().size)
        assertEquals(6, iconKeys.size)
        for (icon in TrackerCatalog.icons) {
            assertTrue(icon.title.isNotBlank())
            assertTrue(icon.glyph.isNotBlank())
            assertEquals(icon.glyph, TrackerCatalog.glyphFor(icon.key))
        }
        assertEquals("✦", TrackerCatalog.glyphFor("unknown_icon_key"))
        assertEquals("✦", TrackerCatalog.glyphFor(""))

        // Accents have unique valid #RRGGBB hex codes
        val hexRegex = Regex("^#[0-9A-Fa-f]{6}$")
        val hexes = TrackerCatalog.accents.map { it.hex }
        assertEquals(hexes.size, hexes.toSet().size)
        for (accent in TrackerCatalog.accents) {
            assertTrue(accent.name.isNotBlank())
            assertTrue("Invalid hex ${accent.hex}", hexRegex.matches(accent.hex))
        }

        // Presets reference valid icon keys, valid hex colors, and positive steps
        assertTrue(TrackerCatalog.presets.isNotEmpty())
        for (preset in TrackerCatalog.presets) {
            assertTrue(preset.name.isNotBlank())
            assertTrue(preset.label.isNotBlank())
            assertTrue("Preset ${preset.name} uses unknown icon ${preset.iconKey}", preset.iconKey in iconKeys)
            assertTrue("Preset ${preset.name} has invalid hex ${preset.accentColorHex}", hexRegex.matches(preset.accentColorHex))
            assertTrue(preset.step > 0)
            preset.target?.let { assertTrue(it > 0) }
        }

        // Step options are strictly positive and sorted ascending
        assertEquals(listOf(1, 2, 5, 10), TrackerCatalog.stepOptions)
    }
}
