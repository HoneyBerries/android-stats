package net.honeyberries.stats.core

/*
 * Pure text format for the persisted graph history. This file has no android.* imports so the
 * round trip can be unit tested on the plain JVM. [SampleHub] does the actual file reads and writes.
 *
 * Format, one record per line:
 *   line 1:       savedAtMs (epoch milliseconds, as a plain integer)
 *   other lines:  id|v1,v2,...|key=v1,v2;key2=v1,v2
 * The value list may be empty. The third field is empty when the module has no extra series.
 * Numbers use Kotlin/JVM Double.toString and toDoubleOrNull, which do not depend on the locale.
 */

/**
 * Serialises the histories to the text format described at the top of this file.
 *
 * @param entries Map of module id to a pair of (value history, extra series keyed by name).
 * @param savedAtMs Time of the save, written on the first line so [decodeHistory] can reject old data.
 * @return The encoded text. Each record ends with a newline.
 */
internal fun encodeHistory(
    entries: Map<String, Pair<List<Double>, Map<String, List<Double>>>>,
    savedAtMs: Long,
): String {
    val out = StringBuilder()
    out.append(savedAtMs).append('\n')
    for ((id, pair) in entries) {
        val (history, extras) = pair
        // Each extra series becomes "key=v1,v2" and the series are joined with ';'.
        val extraField = extras.entries.joinToString(";") { (key, values) ->
            key + "=" + values.joinToString(",")
        }
        out.append(id).append('|')
            .append(history.joinToString(",")).append('|')
            .append(extraField).append('\n')
    }
    return out.toString()
}

/**
 * Parses text written by [encodeHistory].
 *
 * Returns an empty map when the text is empty or malformed, when savedAt is in the future,
 * or when savedAt is older than [maxAgeMs]. Malformed module lines are skipped, not fatal.
 * NaN and infinite values are dropped. Each series is capped to the newest HISTORY_SIZE values.
 *
 * @param text The whole file contents.
 * @param nowMs The current time in epoch milliseconds.
 * @param maxAgeMs How old the saved data may be before it is ignored. Defaults to one hour.
 * @return Map of module id to (value history, extra series keyed by name).
 */
internal fun decodeHistory(
    text: String,
    nowMs: Long,
    maxAgeMs: Long = 60 * 60 * 1000L,
): Map<String, Pair<List<Double>, Map<String, List<Double>>>> {
    val lines = text.lines()
    val savedAt = lines.firstOrNull()?.trim()?.toLongOrNull() ?: return emptyMap()
    // Written as a subtraction-free comparison so a huge or negative savedAt cannot overflow.
    if (savedAt > nowMs || savedAt < nowMs - maxAgeMs) return emptyMap()

    val result = LinkedHashMap<String, Pair<List<Double>, Map<String, List<Double>>>>()
    for (line in lines.drop(1)) {
        if (line.isBlank()) continue
        val record = parseHistoryLine(line) ?: continue // skip malformed lines
        result[record.first] = record.second
    }
    return result
}

/**
 * Parses one module line (`id|values|extras`).
 *
 * @param line A single line from the file, without its newline.
 * @return The module id and its histories, or null if the line is malformed.
 */
private fun parseHistoryLine(
    line: String,
): Pair<String, Pair<List<Double>, Map<String, List<Double>>>>? {
    val fields = line.split("|")
    if (fields.size != 3) return null
    val id = fields[0].trim()
    if (id.isEmpty()) return null
    val history = parseSeries(fields[1]) ?: return null

    val extras = LinkedHashMap<String, List<Double>>()
    if (fields[2].isNotEmpty()) {
        for (part in fields[2].split(";")) {
            // Each part is "key=v1,v2". The key must not be empty.
            val eq = part.indexOf('=')
            if (eq <= 0) return null
            val values = parseSeries(part.substring(eq + 1)) ?: return null
            extras[part.substring(0, eq)] = values
        }
    }
    return id to (history to extras)
}

/**
 * Parses one comma-separated series of numbers.
 *
 * @param field The text between the separators. Empty means an empty series.
 * @return The finite values, capped to the newest HISTORY_SIZE. Null if any token is not a number.
 */
private fun parseSeries(field: String): List<Double>? {
    if (field.isEmpty()) return emptyList()
    val values = ArrayList<Double>()
    for (token in field.split(",")) {
        val v = token.toDoubleOrNull() ?: return null
        // NaN and infinities are dropped, so a bad reading cannot break the graph.
        if (v.isFinite()) values.add(v)
    }
    return values.takeLast(HISTORY_SIZE)
}
