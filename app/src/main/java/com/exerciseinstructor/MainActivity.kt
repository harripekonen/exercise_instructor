package com.exerciseinstructor

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.exerciseinstructor.notification.BreakNotificationHelper
import com.exerciseinstructor.ui.MainViewModel
import com.exerciseinstructor.ui.screens.BreakPlayerScreen
import com.exerciseinstructor.ui.screens.ExerciseMediaDetailDialog
import com.exerciseinstructor.ui.screens.LibraryScreen
import com.exerciseinstructor.ui.screens.SettingsScreen
import com.exerciseinstructor.ui.screens.TodayScreen
import com.exerciseinstructor.ui.theme.ExerciseInstructorTheme

private enum class MainTab(val label: String, val icon: ImageVector) {
    TODAY("Today", Icons.Default.Home),
    LIBRARY("Library", Icons.Default.FitnessCenter),
    SCHEDULE("Schedule", Icons.Default.Tune)
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        val app = application as ExerciseInstructorApp
        MainViewModel.Factory(applicationContext, app.container)
    }

    private var pendingStartFromNotification by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent?.getBooleanExtra(BreakNotificationHelper.EXTRA_START_BREAK, false) == true) {
            pendingStartFromNotification = true
        }

        val app = application as ExerciseInstructorApp

        setContent {
            ExerciseInstructorTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()

                // Launch guided break automatically when tapped from notification
                LaunchedEffect(pendingStartFromNotification, uiState.upcomingBreak) {
                    if (pendingStartFromNotification && uiState.upcomingBreak != null) {
                        pendingStartFromNotification = false
                        viewModel.startUpcomingBreak()
                    }
                }

                // Keep screen awake while propped up near Stall Bars / mat during an active break
                val keepScreenOn = uiState.activeBreak != null && uiState.activeBreak?.isCompleted == false
                DisposableEffect(keepScreenOn) {
                    if (keepScreenOn) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    onDispose {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                ExerciseInstructorRoot(
                    viewModel = viewModel,
                    canScheduleExactAlarms = app.container.scheduler.canScheduleExactAlarms()
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(BreakNotificationHelper.EXTRA_START_BREAK, false)) {
            pendingStartFromNotification = true
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExerciseInstructorRoot(
    viewModel: MainViewModel,
    canScheduleExactAlarms: Boolean
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var currentTab by remember { mutableStateOf(MainTab.TODAY) }
    var mediaEditorExerciseId by remember { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !BreakNotificationHelper.hasNotificationPermission(context)
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    val activeBreak = uiState.activeBreak
    if (activeBreak != null) {
        BreakPlayerScreen(
            session = activeBreak,
            onTick = viewModel::tickBreakTimer,
            onTogglePause = viewModel::toggleBreakPause,
            onSwap = viewModel::swapCurrentExercise,
            onNextOrFinish = { viewModel.advanceBreakExercise(playCue = false) },
            onToggleFavorite = viewModel::toggleFavorite,
            onToggleHidden = viewModel::toggleHidden,
            onOpenMediaEditor = { exId -> mediaEditorExerciseId = exId },
            onDismiss = viewModel::dismissBreakPlayer
        )
    } else {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = when (currentTab) {
                                MainTab.TODAY -> "Exercise Instructor"
                                MainTab.LIBRARY -> "Exercise Library"
                                MainTab.SCHEDULE -> "Schedule & Settings"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                )
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                NavigationBar {
                    MainTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        ) { innerPadding ->
            when (currentTab) {
                MainTab.TODAY -> TodayScreen(
                    uiState = uiState,
                    onToggleSoreRegion = viewModel::toggleSoreRegion,
                    onStartBreak = viewModel::startUpcomingBreak,
                    onSnoozeBreak = { viewModel.snoozeBreak(15L) },
                    onShuffleBreak = viewModel::shuffleUpcomingBreak,
                    modifier = Modifier.padding(innerPadding)
                )

                MainTab.LIBRARY -> LibraryScreen(
                    catalog = uiState.catalog,
                    onToggleFavorite = viewModel::toggleFavorite,
                    onToggleHidden = viewModel::toggleHidden,
                    onSaveYouTube = viewModel::saveCustomYouTubeLink,
                    onImportLocalClip = viewModel::importLocalClip,
                    onClearLocalClip = viewModel::clearLocalClip,
                    onStartSingleExercise = viewModel::startSingleExerciseBreak,
                    onAddCustomExercise = viewModel::addCustomExercise,
                    modifier = Modifier.padding(innerPadding)
                )

                MainTab.SCHEDULE -> SettingsScreen(
                    uiState = uiState,
                    canScheduleExactAlarms = canScheduleExactAlarms,
                    onUpdateSettings = viewModel::updateSettingsAndReschedule,
                    onAddLiftingSession = viewModel::addLiftingSession,
                    onRemoveLiftingSession = viewModel::removeLiftingSession,
                    onRefreshCalendars = viewModel::refreshCalendars,
                    onSendTestNotification = viewModel::sendTestNotification,
                    modifier = Modifier.padding(innerPadding)
                )
            }
        }
    }

    // Inline media attachment dialog launched from Break Player
    val editorTarget = mediaEditorExerciseId?.let { id ->
        uiState.catalog.firstOrNull { it.exercise.id == id }
    }
    if (editorTarget != null) {
        ExerciseMediaDetailDialog(
            resolved = editorTarget,
            onDismiss = { mediaEditorExerciseId = null },
            onToggleFavorite = { viewModel.toggleFavorite(editorTarget.exercise.id) },
            onToggleHidden = { viewModel.toggleHidden(editorTarget.exercise.id) },
            onSaveYouTube = { raw, start ->
                viewModel.saveCustomYouTubeLink(editorTarget.exercise.id, raw, start)
            },
            onImportLocalClip = { uri ->
                viewModel.importLocalClip(editorTarget.exercise.id, uri)
            },
            onClearLocalClip = {
                viewModel.clearLocalClip(editorTarget.exercise.id)
            }
        )
    }
}
