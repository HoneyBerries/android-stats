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

/**
 * Everything one card or detail page needs to draw a module.
 *
 * @property id the module id, such as "cpu".
 * @property title the name shown to the user.
 * @property sample the latest reading, or null until the first one arrives.
 * @property history recent non-null values, oldest first.
 * @property style the display style the user picked for this module.
 * @property extraHistory recent values of the extra readings by key (for example "upload"),
 * oldest first.
 */
data class ModuleUiState(
    val id: String,
    val title: String,
    val sample: Sample?,
    val history: List<Double>,
    val style: DisplayStyle,
    val extraHistory: Map<String, List<Double>> = emptyMap(),
)

/**
 * Supplies the dashboard screen with the list of modules to show.
 *
 * @param app the application, used to reach the shared sampling pipeline.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModel(app: Application) : AndroidViewModel(app) {

    /**
     * The enabled modules in the user's saved order, updated as new readings arrive.
     * Sampling is shared app-wide through [SampleHub], so sensors are read only once.
     */
    val uiState: StateFlow<List<ModuleUiState>> = SampleHub.get(app).states
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}
