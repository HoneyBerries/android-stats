package net.honeyberries.stats.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests for [encodeHistory] and [decodeHistory] in [HistoryStore.kt]. */
class HistoryStoreTest {

    private val hourMs = 60 * 60 * 1000L

    @Test
    fun roundTripKeepsValuesAndExtras() {
        val entries = mapOf(
            "cpu" to Pair(listOf(1.0, 2.5), mapOf("upload" to listOf(3.0, 4.0))),
            "ram" to Pair(listOf(42.0), emptyMap()),
        )
        val text = encodeHistory(entries, 1000L)

        assertEquals(entries, decodeHistory(text, 1000L))
    }

    @Test
    fun emptyExtrasEncodeAsEmptyThirdField() {
        val text = encodeHistory(mapOf("ram" to Pair(listOf(4.0), emptyMap())), 1000L)

        assertEquals("1000\nram|4.0|\n", text)
        assertEquals(mapOf("ram" to Pair(listOf(4.0), emptyMap<String, List<Double>>())), decodeHistory(text, 1000L))
    }

    @Test
    fun tooOldReturnsEmpty() {
        val text = encodeHistory(mapOf("cpu" to Pair(listOf(1.0), emptyMap())), 0L)

        assertTrue(decodeHistory(text, hourMs + 1).isEmpty())
    }

    @Test
    fun ageExactlyAtLimitIsStillAccepted() {
        val text = encodeHistory(mapOf("cpu" to Pair(listOf(1.0), emptyMap())), 0L)

        assertEquals(1, decodeHistory(text, hourMs).size)
    }

    @Test
    fun futureSavedAtReturnsEmpty() {
        val text = encodeHistory(mapOf("cpu" to Pair(listOf(1.0), emptyMap())), 5000L)

        assertTrue(decodeHistory(text, 4000L).isEmpty())
    }

    @Test
    fun malformedInputReturnsEmpty() {
        assertTrue(decodeHistory("", 1000L).isEmpty())
        assertTrue(decodeHistory("garbage", 1000L).isEmpty())
        assertTrue(decodeHistory("1000\ncpu|abc|", 1000L).isEmpty())
    }

    @Test
    fun headerOnlyReturnsEmpty() {
        assertTrue(decodeHistory("1000\n", 1000L).isEmpty())
    }

    @Test
    fun malformedLinesAreSkippedAndGoodLinesKept() {
        val text = "1000\nnot a line\ncpu|1.0,x|\nram|2.0|\n|1.0|\n"

        assertEquals(mapOf("ram" to Pair(listOf(2.0), emptyMap<String, List<Double>>())), decodeHistory(text, 1000L))
    }

    @Test
    fun nanAndInfiniteValuesAreDropped() {
        val text = "1000\ncpu|1.0,NaN,Infinity,-Infinity,2.0|\n"

        assertEquals(listOf(1.0, 2.0), decodeHistory(text, 1000L)["cpu"]!!.first)
    }

    @Test
    fun listsAreCappedToHistorySizeKeepingNewest() {
        val values = (0 until 70).map { it.toDouble() }
        val text = encodeHistory(mapOf("cpu" to Pair(values, emptyMap())), 1000L)

        val decoded = decodeHistory(text, 1000L)["cpu"]!!.first
        assertEquals(HISTORY_SIZE, decoded.size)
        assertEquals((70 - HISTORY_SIZE until 70).map { it.toDouble() }, decoded)
    }
}
