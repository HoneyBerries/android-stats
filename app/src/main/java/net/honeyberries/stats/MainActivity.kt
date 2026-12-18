package net.honeyberries.stats

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import net.honeyberries.stats.probe.ProbeScreen
import net.honeyberries.stats.service.StatsService
import net.honeyberries.stats.settings.AppSettings
import net.honeyberries.stats.settings.SettingsRepository
import net.honeyberries.stats.settings.ThemeMode
import net.honeyberries.stats.settings.moduleTitle
import net.honeyberries.stats.ui.DashboardViewModel
import net.honeyberries.stats.ui.ModuleDetailScreen
import net.honeyberries.stats.ui.OverviewScreen
import net.honeyberries.stats.ui.SettingsScreen
import net.honeyberries.stats.ui.accentColor
import net.honeyberries.stats.ui.moduleIcon
import net.honeyberries.stats.ui.theme.StatsTheme

/**
 * The app's only activity. It restarts the live notification if the user turned it on,
 * then shows the Compose UI.
 */
class MainActivity : ComponentActivity() {
    /**
     * A page requested by a widget tap (a module id), or null. The UI reads it, opens that page
     * and clears it again.
     */
    private val requestedRoute = mutableStateOf<String?>(null)

    companion object {
        /** Intent extra holding the module id to open, such as "cpu". Absent means no specific page. */
        const val EXTRA_ROUTE = "route"
    }

    /**
     * Sets up edge-to-edge drawing, restarts the notification service if needed,
     * and shows the app UI.
     *
     * @param savedInstanceState the state saved by a previous run, or null on a fresh start.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Only read the widget's route on a fresh start. After a rotation the intent still
        // carries it, and reading it again would reset the page the user is on.
        // Skip routes re-delivered from Recents after process death (FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY).
        if (savedInstanceState == null && (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            requestedRoute.value = intent?.getStringExtra(EXTRA_ROUTE)
        }
        // If the live notification is switched on, make sure its service is running.
        lifecycleScope.launch {
            val on = SettingsRepository(applicationContext).settings.first().notificationEnabled
            val allowed = Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (on && allowed) StatsService.start(this@MainActivity)
        }
        setContent { StatsApp(requestedRoute) }
    }

    /**
     * Called when a widget tap reaches an activity that is already running (needs singleTop
     * launch mode to be delivered here; otherwise onCreate handles it).
     *
     * @param intent the new intent that started the activity again.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requestedRoute.value = intent.getStringExtra(EXTRA_ROUTE)
    }
}

// Routes are either one of these names or a module id ("cpu", "ram", ...).
private const val ROUTE_OVERVIEW = "overview"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_PROBE = "probe"

/** The bottom bar shows Overview plus this many enabled modules (max 5 items). */
private const val MAX_BAR_MODULES = 4

/**
 * Root of the app. Reads the saved settings, picks light or dark mode, and applies the
 * colour palette to everything inside.
 *
 * @param requestedRoute a page to open when a widget was tapped (a module id), or null.
 *   The activity owns this state; the scaffold clears it once the page is open.
 */
@Composable
fun StatsApp(requestedRoute: MutableState<String?>) {
    val context = LocalContext.current
    val repo = remember { SettingsRepository(context.applicationContext) }
    // null until DataStore has loaded the first value. Starting with null (not defaults) avoids
    // drawing one frame in the default palette before the user's saved theme is known.
    val settings by repo.settings.collectAsState(initial = null)
    val loaded = settings

    if (loaded == null) {
        // Settings are still loading (a few ms). Show an empty background that follows the
        // system light/dark mode, with no scaffold.
        StatsTheme(darkTheme = isSystemInDarkTheme()) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        }
        return
    }

    val dark = when (loaded.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    StatsTheme(darkTheme = dark, palette = loaded.palette) {
        MainScaffold(repo, loaded, requestedRoute)
    }
}

/**
 * Lays out the main screen: the app bar, the bottom navigation bar, and the page for the
 * current route. Shows the Overview, Settings, Device support or a module detail page.
 *
 * @param repo the settings store, passed on to the Settings page.
 * @param settings the user's current settings, used to pick which pages and tabs appear.
 * @param requestedRoute a page requested by a widget tap, or null. Opened once, then cleared.
 */
@Composable
private fun MainScaffold(repo: SettingsRepository, settings: AppSettings, requestedRoute: MutableState<String?>) {
    val vm: DashboardViewModel = viewModel()
    val states by vm.uiState.collectAsState()

    // Which page is showing. Simple state variable instead of a navigation library.
    var route by rememberSaveable { mutableStateOf(ROUTE_OVERVIEW) }

    // A widget tap asked for a page: open it, then clear the request so it does not fire again.
    val request = requestedRoute.value
    LaunchedEffect(request) {
        if (request != null) {
            route = request
            requestedRoute.value = null
        }
    }

    val enabled = settings.enabledInOrder
    val barModules = enabled.take(MAX_BAR_MODULES)

    // A module route whose module got disabled (or an unknown route) falls back to Overview.
    val current = when (route) {
        ROUTE_OVERVIEW, ROUTE_SETTINGS, ROUTE_PROBE -> route
        else -> if (route in enabled) route else ROUTE_OVERVIEW
    }
    // Where the back arrow goes (null = no back arrow on this page).
    val backTarget: String? = when (current) {
        ROUTE_OVERVIEW -> null
        ROUTE_SETTINGS -> ROUTE_OVERVIEW
        ROUTE_PROBE -> ROUTE_SETTINGS
        else -> ROUTE_OVERVIEW
    }
    // System Back goes to the parent page instead of closing the app. Off on the Overview.
    BackHandler(enabled = backTarget != null) { route = backTarget!! }

    val title = when (current) {
        ROUTE_OVERVIEW -> "Overview"
        ROUTE_SETTINGS -> "Settings"
        ROUTE_PROBE -> "Device support"
        else -> moduleTitle(current)
    }

    // Soft colour wash at the top of every page: the current module's accent, or the brand colour.
    val wash = if (current in enabled) accentColor(current) else MaterialTheme.colorScheme.primary
    Scaffold(
        modifier = Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                listOf(wash.copy(alpha = 0.22f), MaterialTheme.colorScheme.background),
                endY = 900f,
            ),
        ),
        containerColor = Color.Transparent,
        // A transparent container has no matching content colour, so text would fall back to
        // black (unreadable in dark mode). Set it explicitly.
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            // The probe page draws its own app bar.
            if (current != ROUTE_PROBE) {
                StatsTopBar(
                    title = title,
                    showBack = backTarget != null,
                    onBack = { route = backTarget ?: ROUTE_OVERVIEW },
                    showSettingsButton = current != ROUTE_SETTINGS,
                    onSettings = { route = ROUTE_SETTINGS },
                )
            }
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f)) {
                NavigationBarItem(
                    selected = current == ROUTE_OVERVIEW,
                    onClick = { route = ROUTE_OVERVIEW },
                    icon = { Icon(Icons.Filled.Home, contentDescription = "Overview") },
                    label = { Text("Overview") },
                    colors = navColors(MaterialTheme.colorScheme.primary),
                )
                barModules.forEach { id ->
                    NavigationBarItem(
                        selected = current == id,
                        onClick = { route = id },
                        icon = { Icon(moduleIcon(id), contentDescription = moduleTitle(id)) },
                        label = { Text(moduleTitle(id)) },
                        colors = navColors(accentColor(id)),
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding)) {
            when (current) {
                ROUTE_OVERVIEW -> OverviewScreen(states) { route = it }
                ROUTE_SETTINGS -> SettingsScreen(settings, repo, onOpenProbe = { route = ROUTE_PROBE })
                ROUTE_PROBE -> ProbeScreen(onBack = { route = ROUTE_SETTINGS })
                else -> ModuleDetailScreen(states.firstOrNull { it.id == current })
            }
        }
    }
}

/**
 * App bar with an optional back arrow (left) and a settings gear (right).
 *
 * @param title the page name shown in the bar.
 * @param showBack whether to show the back arrow.
 * @param onBack called when the back arrow is tapped.
 * @param showSettingsButton whether to show the settings gear.
 * @param onSettings called when the settings gear is tapped.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatsTopBar(
    title: String,
    showBack: Boolean,
    onBack: () -> Unit,
    showSettingsButton: Boolean,
    onSettings: () -> Unit,
) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
        title = { Text(title, fontWeight = FontWeight.Bold) },
        navigationIcon = {
            if (showBack) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }
        },
        actions = {
            if (showSettingsButton) {
                IconButton(onClick = onSettings) {
                    Icon(Icons.Filled.Settings, contentDescription = "Settings")
                }
            }
        },
    )
}

/**
 * Colours for a navigation bar item: the selected icon sits in a pill tinted with the accent.
 *
 * @param accent the colour to use for the selected item.
 * @return the colour set for a navigation bar item.
 */
@Composable
private fun navColors(accent: Color) = NavigationBarItemDefaults.colors(
    selectedIconColor = accent,
    selectedTextColor = accent,
    indicatorColor = accent.copy(alpha = 0.2f),
)
