package com.example

import android.Manifest
import android.app.Activity
import android.app.StatusBarManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.quicksettings.TileService
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DevicesOther
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.DevicesOther
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.update.UpdateCheckState
import com.example.shizuku.ShizukuAvailability
import com.example.shizuku.ShizukuRoutingManager
import com.example.tile.SplitSoundsTileService
import com.example.ui.SplitSoundsViewModel
import com.example.ui.screens.DevicesProfilesScreen
import com.example.ui.screens.MixerScreen
import com.example.ui.screens.RoutingRulesScreen
import com.example.ui.screens.SettingsPermissionsUpdatesSheet
import com.example.ui.theme.SplitSoundsTheme

private const val ROUTE_MIXER = "mixer"
private const val ROUTE_ROUTING = "routing"
private const val ROUTE_DEVICES = "devices"

private data class NavTabItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

private val NAV_TABS = listOf(
    NavTabItem(ROUTE_MIXER, R.string.nav_mixer, Icons.Rounded.Tune, Icons.Outlined.Tune, "nav_tab_mixer"),
    NavTabItem(ROUTE_ROUTING, R.string.nav_routing, Icons.Rounded.Route, Icons.Outlined.Route, "nav_tab_routing"),
    NavTabItem(ROUTE_DEVICES, R.string.nav_devices, Icons.Rounded.DevicesOther, Icons.Outlined.DevicesOther, "nav_tab_devices"),
)

class MainActivity : ComponentActivity() {

    private val viewModel: SplitSoundsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val initialRoute = if (intent?.action == TileService.ACTION_QS_TILE_PREFERENCES) {
            ROUTE_ROUTING
        } else {
            ROUTE_MIXER
        }

        setContent {
            SplitSoundsTheme {
                SplitSoundsMainScreen(
                    viewModel = viewModel,
                    startRoute = initialRoute,
                    onPinQuickSettingsTile = { requestPinQuickTile() },
                    onOpenBluetoothSettings = { openBluetoothSettings() },
                    onOpenExternalUrl = { url -> openUrlInBrowser(url) },
                    onOpenAppSettings = { openAppInfoSettings() },
                    onOpenTargetApp = { pkg -> launchInstalledApp(pkg) },
                    onOpenShizukuApp = { openShizukuOrStore() },
                    onCopyCommand = { text, toast -> copyToClipboard(text, toast) },
                    onOpenDeveloperOptions = { openDeveloperOptions() },
                    onOpenTilePreview = {
                        startActivity(Intent(this, QuickMixerSheetActivity::class.java))
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshAll()
    }

    private fun requestPinQuickTile() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val statusBarManager = getSystemService(StatusBarManager::class.java)
            statusBarManager?.requestAddTileService(
                ComponentName(this, SplitSoundsTileService::class.java),
                getString(R.string.qs_tile_label),
                Icon.createWithResource(this, R.drawable.ic_qs_split_sounds),
                mainExecutor,
            ) { resultCode ->
                val message = when (resultCode) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                        "Split Sounds tile added to Quick Settings!"
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                        "Split Sounds tile is already in your Quick Settings shade."
                    else ->
                        "You can add the Split Sounds tile anytime by editing your Quick Settings shade."
                }
                viewModel.postMessage(message)
            }
        } else {
            viewModel.postMessage("Swipe down twice, tap Edit, and drag Split Sounds into Quick Settings.")
        }
    }

    private fun openBluetoothSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }.onFailure {
            viewModel.postMessage("Unable to open Bluetooth settings.")
        }
    }

    private fun openUrlInBrowser(url: String) {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            viewModel.postMessage("No browser available to open $url")
        }
    }

    private fun openAppInfoSettings() {
        runCatching {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null),
            )
            startActivity(intent)
        }
    }

    private fun launchInstalledApp(packageName: String) {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        if (launchIntent != null) {
            startActivity(launchIntent)
        } else {
            viewModel.postMessage("Could not launch selected app.")
        }
    }

    private fun copyToClipboard(command: String, confirmation: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Split Sounds Command", command))
        viewModel.postMessage(confirmation)
    }

    private fun openDeveloperOptions() {
        runCatching {
            startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
            viewModel.postMessage("Enable Developer Options in Settings → About phone → tap Build number 7 times.")
        }
    }

    private fun openShizukuOrStore() {
        val launchIntent = packageManager.getLaunchIntentForPackage(ShizukuRoutingManager.SHIZUKU_PACKAGE_NAME)
        if (launchIntent != null) {
            startActivity(launchIntent)
        } else {
            openUrlInBrowser(ShizukuRoutingManager.SHIZUKU_GITHUB_URL)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SplitSoundsMainScreen(
    viewModel: SplitSoundsViewModel,
    startRoute: String,
    onPinQuickSettingsTile: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenTargetApp: (String) -> Unit,
    onOpenShizukuApp: () -> Unit,
    onCopyCommand: (String, String) -> Unit,
    onOpenDeveloperOptions: () -> Unit,
    onOpenTilePreview: () -> Unit,
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val streams by viewModel.streams.collectAsStateWithLifecycle()
    val outputDevices by viewModel.outputDevices.collectAsStateWithLifecycle()
    val bridgeState by viewModel.bridgeState.collectAsStateWithLifecycle()
    val shizukuState by viewModel.shizukuState.collectAsStateWithLifecycle()
    val shizukuDiagnostics by viewModel.shizukuDiagnostics.collectAsStateWithLifecycle()
    val rules by viewModel.rules.collectAsStateWithLifecycle()
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val updateBannerDismissed by viewModel.updateBannerDismissed.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    var showSettingsSheet by remember { mutableStateOf(false) }
    var showBridgePermissionRationale by remember { mutableStateOf(false) }
    var pendingStartBridgeAfterPerms by remember { mutableStateOf(false) }

    val projectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            viewModel.startBridgeWithProjection(result.resultCode, data)
        } else {
            viewModel.postMessage("Audio capture consent was cancelled.")
        }
    }

    fun launchMediaProjectionConsent() {
        val mpManager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mpManager.createScreenCaptureIntent())
    }

    val singlePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.refreshAll()
        if (granted) {
            viewModel.postMessage("Permission granted.")
        } else {
            viewModel.postMessage("Permission denied—you can grant it anytime in Settings.")
        }
    }

    val bridgePermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        viewModel.refreshPermissions()
        val recordGranted = grants[Manifest.permission.RECORD_AUDIO] == true || viewModel.hasRecordAudioPermission()
        if (recordGranted && pendingStartBridgeAfterPerms) {
            pendingStartBridgeAfterPerms = false
            launchMediaProjectionConsent()
        } else if (!recordGranted) {
            pendingStartBridgeAfterPerms = false
            viewModel.postMessage("Internal audio capture permission is needed to run the Bridge.")
        }
    }

    fun triggerBridgeStartFlow(
        sourceLabel: String,
        sourcePackageName: String? = null,
        preferredDeviceName: String? = null,
    ) {
        val ready = viewModel.prepareBridgeStart(
            sourceAppLabel = sourceLabel,
            sourcePackageName = sourcePackageName,
            preferredDeviceName = preferredDeviceName,
        )
        if (!ready) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            viewModel.postMessage("Audio Playback Capture Bridge requires Android 10 or newer.")
            return
        }
        val needsRecord = !viewModel.hasRecordAudioPermission()
        val needsNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !viewModel.hasNotificationPermission()
        if (needsRecord || needsNotif) {
            showBridgePermissionRationale = true
        } else {
            launchMediaProjectionConsent()
        }
    }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: startRoute
    val hasUpdateBadge = updateState is UpdateCheckState.UpdateAvailable

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (bridgeState.isRunning || shizukuState.availability == ShizukuAvailability.ACTIVE) {
                                            MaterialTheme.colorScheme.tertiary
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                    ),
                            )
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.headlineSmall,
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                viewModel.refreshPermissions()
                                showSettingsSheet = true
                            },
                            modifier = Modifier.testTag("open_settings_updates_button"),
                        ) {
                            BadgedBox(
                                badge = {
                                    if (hasUpdateBadge) {
                                        Badge(containerColor = MaterialTheme.colorScheme.tertiary)
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = stringResource(R.string.action_settings_updates),
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                )
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(modifier = Modifier.navigationBarsPadding()) {
                        NAV_TABS.forEach { tab ->
                            val selected = currentRoute == tab.route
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
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useNavRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        Spacer(Modifier.size(12.dp))
                        NAV_TABS.forEach { tab ->
                            val selected = currentRoute == tab.route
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
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = startRoute,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 720.dp),
                    ) {
                        composable(ROUTE_MIXER) {
                            MixerScreen(
                                streams = streams,
                                outputDevices = outputDevices,
                                bridgeState = bridgeState,
                                shizukuState = shizukuState,
                                preferences = preferences,
                                hasBluetoothPermission = viewModel.hasBluetoothPermission(),
                                updateState = updateState,
                                updateBannerDismissed = updateBannerDismissed,
                                onVolumeChange = viewModel::setStreamVolume,
                                onToggleMute = viewModel::toggleStreamMute,
                                onBridgeGainChange = viewModel::setBridgeGain,
                                onSelectOutputDevice = viewModel::selectBridgeTargetDevice,
                                onStartBridge = { triggerBridgeStartFlow("Captured App Audio") },
                                onStopBridge = viewModel::stopBridge,
                                onStopTrueSplit = viewModel::stopTrueSplitRouting,
                                onOpenRoutingTab = {
                                    navController.navigate(ROUTE_ROUTING) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                onRequestPinTile = onPinQuickSettingsTile,
                                onRequestBluetoothPermission = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        singlePermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                                    }
                                },
                                onDismissSetupBanner = viewModel::dismissSetupBanner,
                                onOpenBluetoothSettings = onOpenBluetoothSettings,
                                onOpenQuickPreviewSheet = onOpenTilePreview,
                                onRefreshDevices = viewModel::refreshAll,
                                onDownloadUpdate = onOpenExternalUrl,
                                onDismissUpdateBanner = viewModel::dismissUpdateBanner,
                            )
                        }

                        composable(ROUTE_ROUTING) {
                            RoutingRulesScreen(
                                preferences = preferences,
                                rules = rules,
                                installedApps = installedApps,
                                outputDevices = outputDevices,
                                bridgeState = bridgeState,
                                shizukuState = shizukuState,
                                shizukuDiagnostics = shizukuDiagnostics,
                                onSelectBluetoothApp = viewModel::selectBluetoothExclusiveApp,
                                onToggleAutoMultiSound = viewModel::setAutoMultiSoundProtection,
                                onLaunchBridgeForApp = { label, pkg, target ->
                                    triggerBridgeStartFlow(
                                        sourceLabel = label,
                                        sourcePackageName = pkg,
                                        preferredDeviceName = target,
                                    )
                                },
                                onStopBridge = viewModel::stopBridge,
                                onAuthorizeShizuku = viewModel::requestShizukuPermission,
                                onStartTrueSplit = viewModel::startTrueSplitRouting,
                                onStopTrueSplit = viewModel::stopTrueSplitRouting,
                                onToggleMultiSoundDirect = viewModel::toggleMultiSoundForApp,
                                onRestoreAllMultiSound = viewModel::restoreAllMultiSoundFocus,
                                onRefreshShizuku = viewModel::refreshShizukuStatus,
                                onOpenShizukuApp = onOpenShizukuApp,
                                onOpenTargetApp = onOpenTargetApp,
                                onRefreshApps = viewModel::refreshInstalledApps,
                                onCopyCommand = onCopyCommand,
                                onOpenDeveloperOptions = onOpenDeveloperOptions,
                                onOpenExternalUrl = onOpenExternalUrl,
                            )
                        }

                        composable(ROUTE_DEVICES) {
                            DevicesProfilesScreen(
                                outputDevices = outputDevices,
                                profiles = profiles,
                                onSelectBridgeTarget = viewModel::selectBridgeTargetDevice,
                                onSetCommunicationOutput = viewModel::setCommunicationOutput,
                                onPlayTestChime = viewModel::playTestChime,
                                onOpenBluetoothSettings = onOpenBluetoothSettings,
                                onApplyProfile = viewModel::applyProfile,
                                onSaveCurrentProfile = viewModel::saveCurrentAsProfile,
                                onDeleteProfile = viewModel::deleteProfile,
                            )
                        }
                    }
                }
            }
        }
    }

    // Contextual pre-prompt explanation for Bridge permissions
    if (showBridgePermissionRationale) {
        AlertDialog(
            onDismissRequest = { showBridgePermissionRationale = false },
            title = { Text("Permissions for Audio Bridge") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "To capture playback from another app and route it to your selected Bluetooth device or phone speaker, Android requires:",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "• Internal Audio Capture (RECORD_AUDIO): Used strictly with Android's AudioPlaybackCapture API to read app audio streams—Split Sounds never records your microphone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Text(
                            text = "• Active Bridge Indicator (POST_NOTIFICATIONS): Required by Android only while the Capture Bridge is running so you can see and stop it anytime.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "Next, Android will ask which app (or full device audio) you want to capture.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBridgePermissionRationale = false
                        pendingStartBridgeAfterPerms = true
                        val toRequest = buildList {
                            if (!viewModel.hasRecordAudioPermission()) {
                                add(Manifest.permission.RECORD_AUDIO)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !viewModel.hasNotificationPermission()) {
                                add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                        if (toRequest.isEmpty()) {
                            pendingStartBridgeAfterPerms = false
                            launchMediaProjectionConsent()
                        } else {
                            bridgePermissionsLauncher.launch(toRequest.toTypedArray())
                        }
                    },
                    modifier = Modifier.testTag("confirm_bridge_permissions_button"),
                ) {
                    Text("Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBridgePermissionRationale = false }) {
                    Text("Not Now")
                }
            },
        )
    }

    if (showSettingsSheet) {
        SettingsPermissionsUpdatesSheet(
            preferences = preferences,
            permissions = permissions,
            updateState = updateState,
            onDismiss = { showSettingsSheet = false },
            onPinQuickTile = onPinQuickSettingsTile,
            onToggleShowInactiveInTile = viewModel::setShowInactiveInTile,
            onToggleSliderHaptics = viewModel::setSliderHapticsEnabled,
            onToggleAutoCheckUpdates = viewModel::setAutoCheckUpdates,
            onSaveGithubRepo = viewModel::updateGithubRepoSlug,
            onCheckForUpdates = { viewModel.checkForUpdates(silent = false) },
            onOpenUrl = onOpenExternalUrl,
            onRequestPermission = { perm -> singlePermissionLauncher.launch(perm) },
            onOpenAppSettings = onOpenAppSettings,
        )
    }
}
