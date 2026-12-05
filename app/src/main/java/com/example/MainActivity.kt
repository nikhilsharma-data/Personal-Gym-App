package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ai.configureAppCheck
import com.example.ui.GymViewModel
import com.example.ui.screens.*
import com.example.ui.theme.GymCompanionTheme
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.launch

data class AppDestination(
    val route: String,
    val label: String,
    val shortLabel: String,
    val icon: ImageVector,
    val inBottomBar: Boolean = false
)

private val ALL_DESTINATIONS = listOf(
    AppDestination("dashboard", "Dashboard", "Home", Icons.Default.Dashboard, inBottomBar = true),
    AppDestination("workout", "Today's Workout", "Workout", Icons.Default.FitnessCenter, inBottomBar = true),
    AppDestination("calendar", "Workout Calendar", "Calendar", Icons.Default.CalendarMonth),
    AppDestination("history", "Workout History", "History", Icons.Default.History),
    AppDestination("analytics", "Progress Analytics", "Analytics", Icons.Default.Insights, inBottomBar = true),
    AppDestination("library", "Exercise Library", "Library", Icons.AutoMirrored.Filled.MenuBook, inBottomBar = true),
    AppDestination("plan", "Training Plan", "Plan", Icons.AutoMirrored.Filled.EventNote, inBottomBar = true),
    AppDestination("measurements", "Body Measurements", "Body", Icons.AutoMirrored.Filled.DirectionsRun),
    AppDestination("settings", "Settings & Data Backup", "Settings", Icons.Default.Settings)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent BEFORE UI or ViewModels
        configureAppCheck(this, intent)

        // STEP 2: Enable Edge-to-Edge layout
        enableEdgeToEdge()

        setContent {
            val viewModel: GymViewModel = viewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            GymCompanionTheme(themeMode = uiState.themeMode) {
                GymCompanionAppShell(viewModel = viewModel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GymCompanionAppShell(viewModel: GymViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: "dashboard"
    val currentDest = ALL_DESTINATIONS.find { it.route == currentRoute } ?: ALL_DESTINATIONS.first()

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    val bottomDestinations = remember { ALL_DESTINATIONS.filter { it.inBottomBar } }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.widthIn(max = 300.dp)) {
                Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
                    Text("Gym Companion", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                    Text(
                        "Personal Training & Progress Intelligence",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                ALL_DESTINATIONS.forEach { dest ->
                    NavigationDrawerItem(
                        icon = { Icon(dest.icon, contentDescription = null) },
                        label = { Text(dest.label) },
                        selected = currentRoute == dest.route,
                        onClick = {
                            scope.launch { drawerState.close() }
                            navigateTo(dest.route)
                        },
                        modifier = Modifier
                            .padding(NavigationDrawerItemDefaults.ItemPadding)
                            .testTag("drawer_${dest.route}")
                    )
                }
            }
        }
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isWideScreen = maxWidth >= 600.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                            titleContentColor = MaterialTheme.colorScheme.onBackground
                        ),
                        title = {
                            Text(
                                text = currentDest.label,
                                style = MaterialTheme.typography.headlineSmall
                            )
                        },
                        navigationIcon = {
                            IconButton(
                                onClick = { scope.launch { drawerState.open() } },
                                modifier = Modifier.size(48.dp).testTag("open_nav_drawer")
                            ) {
                                Icon(Icons.Default.Menu, contentDescription = "Open navigation menu")
                            }
                        },
                        actions = {
                            IconButton(
                                onClick = {
                                    val nextTheme = if (state.themeMode == ThemeMode.DARK) ThemeMode.LIGHT else ThemeMode.DARK
                                    viewModel.setThemeMode(nextTheme)
                                },
                                modifier = Modifier.size(48.dp).testTag("toggle_theme_button")
                            ) {
                                Icon(
                                    imageVector = if (state.themeMode == ThemeMode.DARK) Icons.Default.LightMode else Icons.Default.DarkMode,
                                    contentDescription = "Toggle dark or light theme"
                                )
                            }
                            IconButton(
                                onClick = { navigateTo("settings") },
                                modifier = Modifier.size(48.dp).testTag("top_settings_button")
                            ) {
                                Icon(Icons.Default.Tune, contentDescription = "Settings and Backup")
                            }
                        }
                    )
                },
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (!isWideScreen) {
                        Column {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface,
                                tonalElevation = 0.dp
                            ) {
                                bottomDestinations.forEach { dest ->
                                    NavigationBarItem(
                                        selected = currentRoute == dest.route,
                                        onClick = { navigateTo(dest.route) },
                                        icon = { Icon(dest.icon, contentDescription = dest.label) },
                                        label = { Text(dest.shortLabel, maxLines = 1) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                        ),
                                        modifier = Modifier.testTag("nav_${dest.route}")
                                    )
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (isWideScreen) {
                        NavigationRail {
                            bottomDestinations.forEach { dest ->
                                NavigationRailItem(
                                    selected = currentRoute == dest.route,
                                    onClick = { navigateTo(dest.route) },
                                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                                    label = { Text(dest.shortLabel) }
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        if (!state.isReady) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .widthIn(max = 840.dp)
                                    .fillMaxWidth()
                            ) {
                                NavHost(
                                    navController = navController,
                                    startDestination = "dashboard"
                                ) {
                                    composable("dashboard") {
                                        DashboardScreen(
                                            state = state,
                                            viewModel = viewModel,
                                            onStartWorkout = { sessionId ->
                                                viewModel.selectActiveSession(sessionId)
                                                navigateTo("workout")
                                            },
                                            onNavigate = { navigateTo(it) }
                                        )
                                    }
                                    composable("workout") {
                                        WorkoutLoggerScreen(state = state, viewModel = viewModel)
                                    }
                                    composable("calendar") {
                                        WorkoutCalendarScreen(
                                            state = state,
                                            viewModel = viewModel,
                                            onOpenSession = { sessionId ->
                                                viewModel.openSessionForEditing(sessionId)
                                                navigateTo("workout")
                                            }
                                        )
                                    }
                                    composable("history") {
                                        WorkoutHistoryScreen(
                                            state = state,
                                            onEditSession = { sessionId ->
                                                viewModel.openSessionForEditing(sessionId)
                                                navigateTo("workout")
                                            }
                                        )
                                    }
                                    composable("analytics") {
                                        AnalyticsScreen(state = state, viewModel = viewModel)
                                    }
                                    composable("library") {
                                        ExerciseLibraryScreen(state = state, viewModel = viewModel)
                                    }
                                    composable("plan") {
                                        TrainingPlanScreen(
                                            state = state,
                                            viewModel = viewModel,
                                            onOpenSession = { sessionId ->
                                                viewModel.openSessionForEditing(sessionId)
                                                navigateTo("workout")
                                            }
                                        )
                                    }
                                    composable("measurements") {
                                        BodyMeasurementsScreen(state = state, viewModel = viewModel)
                                    }
                                    composable("settings") {
                                        SettingsAndBackupScreen(state = state, viewModel = viewModel)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
