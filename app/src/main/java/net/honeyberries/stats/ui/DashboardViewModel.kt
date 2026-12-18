package net.honeyberries.stats.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import net.honeyberries.stats.core.Sample
import net.honeyberries.stats.core.SampleHub
import net.honeyberries.stats.settings.DisplayStyle

/** What one card / detail page needs to draw itself. */
data class ModuleUiState(
    val id: String,
    val title: String,
    val sample: Sample?,          // latest reading (null until the first one arrives)
    val history: List<Double>,    // recent non-null values, oldest first
    val style: DisplayStyle,
    /** Recent values of [Sample.extras] by key (e.g. "upload"), oldest first. */
    val extraHistory: Map<String, List<Double>> = emptyMap(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModel(app: Application) : AndroidViewModel(app) {

    /** Enabled modules in saved order. Sampling is shared app-wide through [SampleHub]. */
    val uiState: StateFlow<List<ModuleUiState>> = SampleHub.get(app).states
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}
