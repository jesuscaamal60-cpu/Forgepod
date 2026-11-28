package com.example

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Transform
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.model.JobStatus
import com.example.ui.PodForgeViewModel
import com.example.ui.UiEvent
import com.example.ui.components.LiveConversionBanner
import com.example.ui.components.MiniPlayerBar
import com.example.ui.navigation.LibraryRoute
import com.example.ui.navigation.QueueRoute
import com.example.ui.navigation.SettingsRoute
import com.example.ui.navigation.TrackEditorRoute
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.QueueScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TrackEditorScreen
import com.example.ui.theme.PodForgeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PodForgeApp()
        }
    }
}

private data class TopLevelTab<T : Any>(
    val route: T,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
)

@Composable
fun PodForgeApp(vm: PodForgeViewModel = viewModel()) {
    val context = LocalContext.current
    val preferences by vm.preferences.collectAsStateWithLifecycle()
    val libraryState by vm.libraryState.collectAsStateWithLifecycle()
    val jobs by vm.conversionJobs.collectAsStateWithLifecycle()
    val batchStats by vm.batchConversionStats.collectAsStateWithLifecycle()
    val batchPendingInfoCount by vm.batchPendingInfoCount.collectAsStateWithLifecycle()
    val folderScanSummary by vm.folderScanSummary.collectAsStateWithLifecycle()
    val playbackState by vm.playbackState.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        vm.onPermissionResult(granted)
    }

    val safImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            vm.onSafFilesImported(uris)
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            vm.onFolderTreeSelected(treeUri)
        }
    }

    val writeApprovalLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        vm.onWriteApprovalResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            audioPermission
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            vm.onPermissionResult(true)
        } else {
            permissionLauncher.launch(audioPermission)
        }
    }

    LaunchedEffect(Unit) {
        vm.events.collect { event ->
            when (event) {
                is UiEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                is UiEvent.RequestWriteApproval -> {
                    writeApprovalLauncher.launch(
                        IntentSenderRequest.Builder(event.intentSender).build()
                    )
                }
                UiEvent.MetadataSaved -> Unit
            }
        }
    }

    val tabs = remember {
        listOf(
            TopLevelTab(
                route = LibraryRoute,
                labelRes = R.string.tab_library,
                selectedIcon = Icons.Filled.LibraryMusic,
                unselectedIcon = Icons.Outlined.LibraryMusic,
                tag = "nav_library"
            ),
            TopLevelTab(
                route = QueueRoute,
                labelRes = R.string.tab_queue,
                selectedIcon = Icons.Filled.Transform,
                unselectedIcon = Icons.Outlined.Transform,
                tag = "nav_queue"
            ),
            TopLevelTab(
                route = SettingsRoute,
                labelRes = R.string.tab_ipod,
                selectedIcon = Icons.Filled.Headphones,
                unselectedIcon = Icons.Outlined.Headphones,
                tag = "nav_settings"
            )
        )
    }

    val activeJobsCount = jobs.count { it.status == JobStatus.QUEUED || it.status == JobStatus.RUNNING }
    val showTopLevelNav = currentDestination?.hasRoute<TrackEditorRoute>() != true

    PodForgeTheme(darkTheme = preferences.darkTheme) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isWideScreen = maxWidth >= 680.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (showTopLevelNav && !isWideScreen) {
                        Column(modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
                            if (currentDestination?.hasRoute<QueueRoute>() != true) {
                                LiveConversionBanner(
                                    stats = batchStats,
                                    onOpenQueue = {
                                        navController.navigate(QueueRoute) {
                                            launchSingleTop = true
                                        }
                                    }
                                )
                            }
                            MiniPlayerBar(
                                playbackState = playbackState,
                                onTogglePlayPause = vm::toggleCurrentPlayPause,
                                onClose = vm::stopPlayback
                            )
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface,
                                windowInsets = WindowInsets(0, 0, 0, 0)
                            ) {
                                tabs.forEach { tab ->
                                    val selected = currentDestination?.hasRoute(tab.route::class) == true
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = {
                                            navController.navigate(tab.route) {
                                                popUpTo(navController.graph.findStartDestination().id) {
                                                    saveState = true
                                                }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        },
                                        icon = {
                                            val iconVector = if (selected) tab.selectedIcon else tab.unselectedIcon
                                            if (tab.route is QueueRoute && activeJobsCount > 0) {
                                                BadgedBox(badge = { Badge { Text("$activeJobsCount") } }) {
                                                    Icon(iconVector, contentDescription = null)
                                                }
                                            } else {
                                                Icon(iconVector, contentDescription = null)
                                            }
                                        },
                                        label = { Text(stringResource(tab.labelRes)) },
                                        modifier = Modifier.testTag(tab.tag)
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
                    if (showTopLevelNav && isWideScreen) {
                        NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                            tabs.forEach { tab ->
                                val selected = currentDestination?.hasRoute(tab.route::class) == true
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        val iconVector = if (selected) tab.selectedIcon else tab.unselectedIcon
                                        if (tab.route is QueueRoute && activeJobsCount > 0) {
                                            BadgedBox(badge = { Badge { Text("$activeJobsCount") } }) {
                                                Icon(iconVector, contentDescription = null)
                                            }
                                        } else {
                                            Icon(iconVector, contentDescription = null)
                                        }
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    modifier = Modifier.testTag(tab.tag)
                                )
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f).fillMaxSize()) {
                        NavHost(
                            navController = navController,
                            startDestination = LibraryRoute,
                            modifier = Modifier.weight(1f).fillMaxSize()
                        ) {
                            composable<LibraryRoute> {
                                LibraryScreen(
                                    state = libraryState,
                                    preferences = preferences,
                                    playbackState = playbackState,
                                    folderScanSummary = folderScanSummary,
                                    isWideScreen = isWideScreen,
                                    onRequestPermission = { permissionLauncher.launch(audioPermission) },
                                    onImportAudioFiles = {
                                        safImportLauncher.launch(arrayOf("audio/*"))
                                    },
                                    onImportFolder = {
                                        folderPickerLauncher.launch(null)
                                    },
                                    onDismissFolderScan = vm::dismissFolderScanSummary,
                                    onConvertFolderSongs = { onlyIncompatible, format, sampleRate ->
                                        vm.convertFolderSongs(onlyIncompatible, format, sampleRate)
                                        navController.navigate(QueueRoute) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onRefresh = vm::refreshLibrary,
                                    onSearchChange = vm::updateSearchQuery,
                                    onViewModeChange = vm::setViewMode,
                                    onSortChange = vm::setSortOption,
                                    onFilterArtist = vm::filterByArtist,
                                    onFilterAlbum = vm::filterByAlbum,
                                    onClearSubFilters = vm::clearSubFilters,
                                    onToggleSelectSong = vm::toggleSongSelection,
                                    onSelectSongs = vm::selectSongs,
                                    onClearSelection = vm::clearSelection,
                                    onSongClick = { song ->
                                        navController.navigate(TrackEditorRoute(song.id))
                                    },
                                    onTogglePlaySong = vm::togglePlay,
                                    onProcessCoverUri = vm::processCoverImageUri,
                                    onLoadSelectionOwnArtwork = vm::loadSelectionOwnArtworkBytes,
                                    onExtractSelectionYearGenre = vm::extractYearGenreFromSelection,
                                    onApplyBatchMetadata = vm::applyBatchMetadata,
                                    onEnqueueBatchOptimize = { songs, format, sampleRate ->
                                        vm.enqueueBatchOptimization(songs, format, sampleRate)
                                        navController.navigate(QueueRoute) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onToggleHideConverted = vm::setHideConvertedFiles
                                )
                            }

                            composable<QueueRoute> {
                                QueueScreen(
                                    jobs = jobs,
                                    batchStats = batchStats,
                                    pendingMissingInfoCount = batchPendingInfoCount,
                                    onOpenPendingInfo = {
                                        vm.openPendingMissingInfoCategory()
                                        navController.navigate(LibraryRoute) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    onClearCompleted = vm::clearCompletedJobs
                                )
                            }

                            composable<SettingsRoute> {
                                SettingsScreen(
                                    preferences = preferences,
                                    onSelectModel = vm::setIPodModel,
                                    onSelectFormat = vm::setDefaultOutputFormat,
                                    onSelectSampleRate = vm::setSampleRateHz,
                                    onSelectArtworkRes = vm::setArtworkResolution,
                                    onToggleOrganizeFolders = vm::setOrganizeByArtistAlbum,
                                    onToggleHideConverted = vm::setHideConvertedFiles,
                                    onToggleFastConversion = vm::setFastConversionMode,
                                    onToggleDarkTheme = vm::setDarkTheme
                                )
                            }

                            composable<TrackEditorRoute> { entry ->
                                val args = entry.toRoute<TrackEditorRoute>()
                                val song = vm.findSongById(args.songId)
                                TrackEditorScreen(
                                    song = song,
                                    preferences = preferences,
                                    playbackState = playbackState,
                                    isBusySaving = libraryState.isBusySaving,
                                    onLoadEmbeddedArt = vm::loadEmbeddedArtworkBytes,
                                    onLoadSongOwnArtwork = vm::loadSongOwnArtworkBytes,
                                    onProcessCoverUri = vm::processCoverImageUri,
                                    onBack = { navController.popBackStack() },
                                    onTogglePlay = vm::togglePlay,
                                    onSaveTags = vm::saveMetadataTags,
                                    onConvertForIPod = { targetSong, draft, format, rate ->
                                        vm.enqueueConversion(targetSong, draft, format, rate)
                                        navController.navigate(QueueRoute) {
                                            popUpTo<LibraryRoute>()
                                            launchSingleTop = true
                                        }
                                    }
                                )
                            }
                        }
                        if (showTopLevelNav && isWideScreen) {
                            if (currentDestination?.hasRoute<QueueRoute>() != true) {
                                LiveConversionBanner(
                                    stats = batchStats,
                                    onOpenQueue = {
                                        navController.navigate(QueueRoute) {
                                            launchSingleTop = true
                                        }
                                    }
                                )
                            }
                            MiniPlayerBar(
                                playbackState = playbackState,
                                onTogglePlayPause = vm::toggleCurrentPlayPause,
                                onClose = vm::stopPlayback
                            )
                        }
                    }
                }
            }
        }
    }
}
