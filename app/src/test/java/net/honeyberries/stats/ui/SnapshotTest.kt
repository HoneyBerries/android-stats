package net.honeyberries.stats.ui

import net.honeyberries.stats.core.Sample
import net.honeyberries.stats.settings.DisplayStyle
import net.honeyberries.stats.settings.moduleTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotTest {

    private fun state(details: Map<String, String>) = ModuleUiState(
        id = "cpu",
        title = moduleTitle("cpu"),
        sample = Sample(timestampMs = 0L, value = 43.0, unit = "%", details = details),
        history = listOf(40.0, 43.0, 46.0),
        style = DisplayStyle.LINE,
    )

    @Test
    fun startsWithTitleAndIncludesValue() {
        val text = snapshotText(state(emptyMap()))
        val lines = text.lines()

        assertEquals(moduleTitle("cpu"), lines.first())
        assertTrue(text.contains("Current: 43%"))
        assertTrue(text.contains("Average: 43%"))
    }

    @Test
    fun includesDetailRowsButNotStatus() {
        val text = snapshotText(
            state(mapOf("status" to "Not readable", "governor" to "schedutil")),
        )

        assertTrue(text.contains("Governor: schedutil"))
        assertFalse(text.contains("Not readable"))
        assertFalse(text.contains("Status"))
    }

    @Test
    fun missingValueWithoutStatusReadsMeasuring() {
        val s = state(emptyMap()).copy(
            sample = Sample(timestampMs = 0L, value = null, unit = "%"),
            history = emptyList(),
        )
        assertTrue(snapshotText(s).contains("Current: measuring"))
    }
}
