package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Videocam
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.domain.model.StreamLifecycleState
import com.example.ui.components.LiveFloatingControls
import com.example.ui.screens.AudioStudioScreen
import com.example.ui.screens.BroadcastScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.ClipsAndPublishScreen
import com.example.ui.screens.HubScreen
import com.example.ui.theme.LivePulseTheme
import com.example.ui.viewmodel.StudioViewModel

const val ROUTE_BROADCAST = "broadcast"
const val ROUTE_CHAT = "chat"
const val ROUTE_AUDIO = "audio"
const val ROUTE_CLIPS = "clips"
const val ROUTE_HUB = "hub"

private data class StudioTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

class MainActivity : ComponentActivity() {

    private val studioViewModel: StudioViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        studioViewModel.handleOAuthIntent(intent)
        setContent {
            val preferences by studioViewModel.preferences.collectAsStateWithLifecycle()
            LivePulseTheme(darkTheme = preferences.darkTheme) {
                LivePulseRootApp(viewModel = studioViewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        studioViewModel.handleOAuthIntent(intent)
    }
}

@Composable
fun LivePulseRootApp(viewModel: StudioViewModel) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val tabs = remember {
        listOf(
            StudioTab(ROUTE_BROADCAST, R.string.nav_broadcast, Icons.Filled.Videocam, Icons.Outlined.Videocam),
            StudioTab(ROUTE_CHAT, R.string.nav_chat, Icons.Filled.Forum, Icons.Outlined.Forum),
            StudioTab(ROUTE_AUDIO, R.string.nav_audio, Icons.Filled.GraphicEq, Icons.Outlined.GraphicEq),
            StudioTab(ROUTE_CLIPS, R.string.nav_clips, Icons.Filled.ContentCut, Icons.Outlined.ContentCut),
            StudioTab(ROUTE_HUB, R.string.nav_hub, Icons.Filled.Dashboard, Icons.Outlined.Dashboard)
        )
    }

    var hasCameraMicPermissions by remember {
        mutableStateOf(checkMediaPermissions(context))
    }
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        hasCameraMicPermissions =
            (grants[Manifest.permission.CAMERA] == true ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) &&
                (grants[Manifest.permission.RECORD_AUDIO] == true ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        hasMicPermission = grants[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    val requestAllRequiredPermissions = {
        val perms = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionsLauncher.launch(perms.toTypedArray())
    }

    val feedback by viewModel.feedbackBanner.collectAsStateWithLifecycle()
    LaunchedEffect(feedback) {
        val msg = feedback ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.dismissFeedback()
    }

    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val activeSession by viewModel.activeSession.collectAsStateWithLifecycle()
    val selectedFormat by viewModel.selectedFormat.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val quota by viewModel.quotaState.collectAsStateWithLifecycle()
    val accountState by viewModel.accountState.collectAsStateWithLifecycle()
    val audioState by viewModel.audioState.collectAsStateWithLifecycle()
    val transportState by viewModel.streamTransportState.collectAsStateWithLifecycle()
    val liveViewersCount by viewModel.liveViewersCount.collectAsStateWithLifecycle()
    val approvedMessages by viewModel.approvedMessages.collectAsStateWithLifecycle()
    val heldMessages by viewModel.heldMessages.collectAsStateWithLifecycle()
    val chatFilter by viewModel.chatFilter.collectAsStateWithLifecycle()
    val topTopics by viewModel.topTopics.collectAsStateWithLifecycle()
    val isTtsSpeaking by viewModel.isTtsSpeaking.collectAsStateWithLifecycle()
    val ttsQueueSize by viewModel.ttsQueueSize.collectAsStateWithLifecycle()
    val moments by viewModel.moments.collectAsStateWithLifecycle()
    val clips by viewModel.clips.collectAsStateWithLifecycle()
    val publications by viewModel.publications.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val aiCapability by viewModel.aiCapability.collectAsStateWithLifecycle()

    val isLive = activeSession?.lifecycleState == StreamLifecycleState.LIVE.name
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: ROUTE_BROADCAST

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideScreen = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!isWideScreen) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        tabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            val label = stringResource(tab.labelRes)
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
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label, maxLines = 1) },
                                modifier = Modifier.testTag("nav_tab_${tab.route}")
                            )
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
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        tabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            val label = stringResource(tab.labelRes)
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
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("nav_rail_${tab.route}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_BROADCAST,
                        modifier = Modifier.widthIn(max = 820.dp).fillMaxSize()
                    ) {
                        composable(ROUTE_BROADCAST) {
                            BroadcastScreen(
                                viewModel = viewModel,
                                hasCameraMicPermissions = hasCameraMicPermissions,
                                onRequestPermissions = requestAllRequiredPermissions,
                                isLive = isLive,
                                selectedFormat = selectedFormat,
                                telemetry = telemetry,
                                quota = quota,
                                accountState = accountState,
                                audioState = audioState,
                                transportState = transportState,
                                liveViewersCount = liveViewersCount
                            )
                        }
                        composable(ROUTE_CHAT) {
                            ChatScreen(
                                viewModel = viewModel,
                                approvedMessages = approvedMessages,
                                heldMessages = heldMessages,
                                filterOption = chatFilter,
                                topTopics = topTopics,
                                isTtsSpeaking = isTtsSpeaking,
                                ttsQueueSize = ttsQueueSize,
                                selectedFormat = selectedFormat
                            )
                        }
                        composable(ROUTE_AUDIO) {
                            AudioStudioScreen(
                                viewModel = viewModel,
                                audioState = audioState,
                                hasMicPermission = hasMicPermission,
                                onRequestMicPermission = requestAllRequiredPermissions
                            )
                        }
                        composable(ROUTE_CLIPS) {
                            ClipsAndPublishScreen(
                                viewModel = viewModel,
                                moments = moments,
                                clips = clips,
                                publications = publications,
                                exportState = exportState
                            )
                        }
                        composable(ROUTE_HUB) {
                            HubScreen(
                                viewModel = viewModel,
                                sessions = sessions,
                                approvedMessages = approvedMessages,
                                heldMessages = heldMessages,
                                moments = moments,
                                clips = clips,
                                publications = publications,
                                logs = logs,
                                preferences = preferences,
                                quota = quota,
                                accountState = accountState,
                                aiCapability = aiCapability
                            )
                        }
                    }
                    if (isLive) {
                        LiveFloatingControls(
                            viewerCount = liveViewersCount,
                            messages = approvedMessages,
                            onOpenChat = {
                                navController.navigate(ROUTE_CHAT) { launchSingleTop = true }
                            },
                            onOpenTools = {
                                navController.navigate(ROUTE_HUB) { launchSingleTop = true }
                            },
                            onEndLive = { viewModel.endActiveBroadcast() },
                            onMarkMoment = { viewModel.markCurrentMoment() },
                            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun checkMediaPermissions(context: android.content.Context): Boolean {
    val cam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    return cam && mic
}
