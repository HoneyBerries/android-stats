package net.honeyberries.stats.ui

import net.honeyberries.stats.settings.moduleTitle

/**
 * Builds the plain-text snapshot of one module that the detail page shares.
 * It is pure (no Android or Compose calls), so it can be unit tested on the JVM.
 *
 * The text has the module title, the current value, the average, minimum and maximum of the
 * history (when there are at least two samples), and every detail row. The reserved "status"
 * key is left out, because it only carries the "unavailable" reason.
 *
 * @param state The module's state to summarise.
 * @return the snapshot as multi-line text.
 */
internal fun snapshotText(state: ModuleUiState): String {
    val sample = state.sample
    val lines = mutableListOf<String>()

    lines += moduleTitle(state.id)

    // Same wording as the detail page: a missing value is "measuring" until the module reports a reason.
    val value = sample?.value
    lines += when {
        sample != null && value != null -> "Current: ${formatWithUnit(value, sample.unit)}"
        sample != null && "status" !in sample.details -> "Current: measuring"
        else -> "Current: not available"
    }

    if (sample != null && state.history.size >= 2) {
        val unit = sample.unit
        lines += "Average: ${formatWithUnit(state.history.average(), unit)}"
        lines += "Minimum: ${formatWithUnit(state.history.min(), unit)}"
        lines += "Maximum: ${formatWithUnit(state.history.max(), unit)}"
    }

    // Detail rows, skipping the reserved "status" key.
    sample?.details.orEmpty()
        .filterKeys { it != "status" }
        .forEach { (key, v) -> lines += "${key.replaceFirstChar { it.uppercase() }}: $v" }

    return lines.joinToString("\n")
}
