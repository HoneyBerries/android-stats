package net.honeyberries.stats.core

import net.honeyberries.stats.settings.DisplayStyle
import net.honeyberries.stats.ui.ModuleUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** Tests for [foldSample] and [HISTORY_SIZE] in [SampleHub.kt]: history capping and extras. */
class SampleHubFoldTest {

    private fun emptyState() = ModuleUiState(
        id = "cpu",
        title = "CPU",
        sample = null,
        history = emptyList(),
        style = DisplayStyle.TEXT,
    )

    private fun valueSample(v: Double?, extras: Map<String, Double> = emptyMap()) =
        Sample(timestampMs = 0L, value = v, unit = "%", extras = extras)

    @Test
    fun historySizeConstantIsSixty() {
        assertEquals(60, HISTORY_SIZE)
    }

    @Test
    fun nullValueKeepsHistoryButReplacesSample() {
        val withHistory = foldSample(emptyState(), valueSample(1.0))
            .let { foldSample(it, valueSample(2.0)) }
        val nullSample = valueSample(null)

        val result = foldSample(withHistory, nullSample)

        assertEquals(listOf(1.0, 2.0), result.history)
        assertSame(nullSample, result.sample)
    }

    @Test
    fun historyIsCappedAtDefaultSizeKeepingNewestInOrder() {
        var state = emptyState()
        for (i in 0 until 70) state = foldSample(state, valueSample(i.toDouble()))

        assertEquals(HISTORY_SIZE, state.history.size)
        assertEquals((10 until 70).map { it.toDouble() }, state.history)
    }

    @Test
    fun historyCapRespectsExplicitSize() {
        var state = emptyState()
        for (i in 1..5) state = foldSample(state, valueSample(i.toDouble()), historySize = 3)

        assertEquals(listOf(3.0, 4.0, 5.0), state.history)
    }

    @Test
    fun extrasBuildPerKeyHistoryAndAreCapped() {
        var state = emptyState()
        for (i in 0 until 70) {
            state = foldSample(state, valueSample(1.0, mapOf("upload" to i.toDouble())))
        }

        assertEquals(setOf("upload"), state.extraHistory.keys)
        assertEquals((10 until 70).map { it.toDouble() }, state.extraHistory["upload"])
    }

    @Test
    fun extrasKeepSeparateSeriesPerKey() {
        var state = emptyState()
        state = foldSample(state, valueSample(1.0, mapOf("a" to 1.0, "b" to 10.0)))
        state = foldSample(state, valueSample(2.0, mapOf("a" to 2.0, "b" to 20.0)))

        assertEquals(listOf(1.0, 2.0), state.extraHistory["a"])
        assertEquals(listOf(10.0, 20.0), state.extraHistory["b"])
    }

    @Test
    fun keyMissingFromOneSampleKeepsItsOldHistory() {
        var state = emptyState()
        state = foldSample(state, valueSample(1.0, mapOf("a" to 1.0, "b" to 10.0)))
        state = foldSample(state, valueSample(2.0, mapOf("a" to 2.0)))

        assertEquals(listOf(1.0, 2.0), state.extraHistory["a"])
        assertEquals(listOf(10.0), state.extraHistory["b"])
    }

    @Test
    fun extrasAreAppendedEvenWhenValueIsNull() {
        var state = emptyState()
        state = foldSample(state, valueSample(1.0))
        state = foldSample(state, valueSample(null, mapOf("upload" to 5.0)))

        assertEquals(listOf(1.0), state.history)
        assertEquals(listOf(5.0), state.extraHistory["upload"])
    }

    @Test
    fun foldDoesNotMutateThePreviousState() {
        val before = foldSample(emptyState(), valueSample(1.0, mapOf("a" to 1.0)))
        val snapshotHistory = before.history.toList()
        val snapshotExtras = before.extraHistory.mapValues { it.value.toList() }

        foldSample(before, valueSample(2.0, mapOf("a" to 2.0)))

        assertEquals(snapshotHistory, before.history)
        assertEquals(snapshotExtras, before.extraHistory.mapValues { it.value.toList() })
    }

    @Test
    fun foldKeepsIdentityFieldsAndStyle() {
        val result = foldSample(emptyState(), valueSample(1.0))

        assertEquals("cpu", result.id)
        assertEquals("CPU", result.title)
        assertEquals(DisplayStyle.TEXT, result.style)
    }
}
