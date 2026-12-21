package com.vega.assistant.ui.screens

import com.vega.assistant.core.AppName
import com.vega.assistant.voice.EnrollPhase
import android.Manifest
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.Info
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.sp
import com.vega.assistant.R
import kotlinx.coroutines.delay
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeUp
import com.vega.assistant.ui.components.VegaTile3D
import com.vega.assistant.ui.components.VegaRoundIconButton
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import kotlin.math.roundToInt
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import com.vega.assistant.companion.CompanionViewModel
import com.vega.assistant.companion.LonelinessToggleCard

import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.vega.assistant.core.AiEngineMode
import com.vega.assistant.core.AssistantState
import com.vega.assistant.core.ChatMessageEntity
import com.vega.assistant.core.FeatureCategory
import com.vega.assistant.core.FeatureItem
import com.vega.assistant.core.FeatureStatus
import com.vega.assistant.core.NoteReminderEntity
import com.vega.assistant.core.PendingActionProposal
import com.vega.assistant.core.VegaSettings
import com.vega.assistant.core.SavedContactEntity
import com.vega.assistant.ui.components.AudioVisualizerBars
import com.vega.assistant.ui.components.FuturisticBackdrop
import com.vega.assistant.ui.components.GlassCard
import com.vega.assistant.ui.components.findLifecycleOwner
import com.vega.assistant.ui.components.vegaGlow
import com.vega.assistant.ui.components.vegaGlass
import com.vega.assistant.ui.components.vegaGlassGlow
import com.vega.assistant.ui.components.vegaGlassTextFieldColors
import com.vega.assistant.ui.components.vegaSwitchColors
import com.vega.assistant.ui.components.vega3DPerspectiveCard
import com.vega.assistant.ui.components.VegaAnimatedOrb
import com.vega.assistant.ui.components.OrbFloor
import com.vega.assistant.ui.components.LocalDeviceTilt
import com.vega.assistant.ui.components.RoamingParrotsAroundMic
import com.vega.assistant.ui.components.VegaRoamingParrots
import com.vega.assistant.ui.components.VegaWordFormation
import com.vega.assistant.ui.components.ParrotFormation
import com.vega.assistant.ui.components.VegaRoamingParrotsAroundPopup
import com.vega.assistant.ui.components.VegaStatusPill
import com.vega.assistant.ui.theme.AmoledVoid
import com.vega.assistant.ui.theme.GlassSurface
import com.vega.assistant.ui.theme.NeonBlue
import com.vega.assistant.ui.theme.NeonCyan
import com.vega.assistant.ui.theme.NeonPurple
import com.vega.assistant.ui.theme.NeonViolet
import com.vega.assistant.ui.theme.TextPrimary
import com.vega.assistant.ui.theme.TextSecondary
import com.vega.assistant.ui.viewmodel.VegaViewModel

object Routes {
    const val SPLASH = "splash"
    const val ONBOARDING = "onboarding"
    const val DASHBOARD = "dashboard"
    const val VOICE_LIVE = "voice_live"
    const val DIRECTORY = "directory"
    const val PRODUCTIVITY = "productivity"
    const val HOW_TO_USE = "how_to_use"
    const val SETTINGS = "settings"
    const val PRIVACY = "privacy"
    const val COMPANION = "companion"
}

class VegaNavigator(private val navController: NavHostController) {
    fun goHome() {
        val current = navController.currentDestination?.route
        if (current == Routes.DASHBOARD) return
        navController.navigate(Routes.DASHBOARD) {
            popUpTo(Routes.DASHBOARD) { inclusive = false }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun goBack(): Boolean {
        val current = navController.currentDestination?.route
        if (current == Routes.DASHBOARD || current == Routes.SPLASH) return false
        return if (navController.previousBackStackEntry != null) {
            navController.popBackStack()
        } else {
            goHome()
            true
        }
    }

    fun resetToOnboarding() {
        navController.navigate(Routes.ONBOARDING) {
            popUpTo(navController.graph.findStartDestination().id) { inclusive = true }
            launchSingleTop = true
        }
    }
}

private data class SideTabItem(
    val route: String,
    val label: String,
    val icon: ImageVector
)

@Composable
private fun vegaTextFieldColors() = vegaGlassTextFieldColors()

private class NotchedBarShape(private val corner: androidx.compose.ui.unit.Dp, private val notch: androidx.compose.ui.unit.Dp) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density
    ): androidx.compose.ui.graphics.Outline {
        val r = with(density) { corner.toPx() }
        val nr = with(density) { notch.toPx() }
        val cx = size.width / 2f
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(0f, r)
            quadraticBezierTo(0f, 0f, r, 0f)
            lineTo(cx - nr, 0f)
            arcTo(androidx.compose.ui.geometry.Rect(cx - nr, -nr, cx + nr, nr), 180f, -180f, false)
            lineTo(size.width - r, 0f)
            quadraticBezierTo(size.width, 0f, size.width, r)
            lineTo(size.width, size.height - r)
            quadraticBezierTo(size.width, size.height, size.width - r, size.height)
            lineTo(r, size.height)
            quadraticBezierTo(0f, size.height, 0f, size.height - r)
            close()
        }
        return androidx.compose.ui.graphics.Outline.Generic(path)
    }
}

@Composable
fun VegaRaisedOrbBottomBar(
    navController: NavHostController,
    currentDestination: NavDestination?,
    assistantState: AssistantState,
    reducedMotion: Boolean,
    lowPerformance: Boolean,
    onVoiceOrbClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val leftTabs = listOf(
        SideTabItem(Routes.DASHBOARD, "Home", Icons.Default.Home),
        SideTabItem(Routes.DIRECTORY, "Actions", Icons.Default.Settings)
    )
    val rightTabs = listOf(
        SideTabItem(Routes.PRODUCTIVITY, "Notes", Icons.Default.EditNote),
        SideTabItem(Routes.HOW_TO_USE, "Guide", Icons.Default.Info)
    )
    val isVoiceSelected = currentDestination?.hierarchy?.any { it.route == Routes.VOICE_LIVE } == true

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
        contentAlignment = Alignment.BottomCenter
    ) {
        val dockTilt = LocalDeviceTilt.current
        Surface(
            modifier = Modifier
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .fillMaxWidth()
                .height(68.dp)
                .vegaGlow(color = NeonCyan, radius = 14.dp, cornerRadius = 30.dp, alpha = 0.26f)
                .graphicsLayer {
                    cameraDistance = 18f * density
                    rotationX = -dockTilt.value.y * 3f
                    rotationY = dockTilt.value.x * 3f
                },
            shape = NotchedBarShape(30.dp, 46.dp),
            color = Color(0xFF0E1530).copy(alpha = 0.68f),
            border = BorderStroke(
                width = 1.dp,
                brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.50f), NeonCyan.copy(alpha = 0.30f), Color.White.copy(alpha = 0.06f)))
            ),
            shadowElevation = 14.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceAround
            ) {
                leftTabs.forEach { tab ->
                    SideTabButton(
                        item = tab,
                        selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true,
                        onClick = { navigateToTab(navController, tab.route) }
                    )
                }
                Spacer(modifier = Modifier.size(92.dp))
                rightTabs.forEach { tab ->
                    SideTabButton(
                        item = tab,
                        selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true,
                        onClick = { navigateToTab(navController, tab.route) }
                    )
                }
            }
        }

        // Centre button: just the glass bubble orb (no socket, ring or border around it).
        Box(
            modifier = Modifier
                .offset(y = (-24).dp)
                .size(80.dp),
            contentAlignment = Alignment.Center
        ) {
            VegaAnimatedOrb(
                state = assistantState,
                reducedMotion = reducedMotion,
                size = 80.dp,
                onClick = onVoiceOrbClick
            )
        }
    }
}

@Composable
private fun SideTabButton(item: SideTabItem, selected: Boolean, onClick: () -> Unit) {
    val tint = if (selected) NeonCyan else TextSecondary
    Column(
        modifier = Modifier
            .vega3DPerspectiveCard(
                reducedMotion = false,
                tiltXDeg = if (selected) -3f else 1.5f,
                tiltYDeg = if (selected) 3f else -1.5f,
                onClick = onClick
            )
            .then(if (selected) Modifier.vegaGlow(NeonCyan, 10.dp, 20.dp, 0.40f) else Modifier)
            .clip(RoundedCornerShape(20.dp))
            .then(
                if (selected) {
                    Modifier
                        .background(Brush.verticalGradient(listOf(NeonCyan.copy(alpha = 0.34f), NeonViolet.copy(alpha = 0.10f))))
                        .border(1.dp, NeonCyan.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(imageVector = item.icon, contentDescription = item.label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            text = item.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = tint
        )
    }
}

private fun navigateToTab(navController: NavHostController, route: String) {
    navController.navigate(route) {
        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
fun VegaCompleteApp(
    vm: VegaViewModel,
    navController: NavHostController = rememberNavController()
) {
    val navigator = remember(navController) { VegaNavigator(navController) }
    val companionVm: CompanionViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val activeRoute = currentDest?.route
    // A companion notification was tapped: go straight into the companion chat (which opens as a call) once the app is past the splash.
    val openCompanionTick by vm.openCompanionRequest.collectAsState()
    LaunchedEffect(openCompanionTick, activeRoute) {
        if (openCompanionTick > 0 && activeRoute != null && activeRoute != Routes.SPLASH) {
            vm.consumeOpenCompanion()
            if (activeRoute != Routes.COMPANION) navController.navigate(Routes.COMPANION) { launchSingleTop = true }
        }
    }

    val settings by vm.settings.collectAsState()
    val state by vm.assistantState.collectAsState()
    val liveTranscript by vm.liveTranscript.collectAsState()
    val lastHeardExact by vm.lastHeardExact.collectAsState()
    val isDictating by vm.isContinuousDictationActive.collectAsState()
    val isLiveChat by vm.isLiveConversationActive.collectAsState()
    val messages by vm.messages.collectAsState()
    val notes by vm.notesAndReminders.collectAsState()
    val contacts by vm.contacts.collectAsState()
    val pending by vm.pendingAction.collectAsState()
    val hasKey by vm.hasApiKey.collectAsState()
    val hasVault by vm.hasVaultPass.collectAsState()
    val errorMsg by vm.lastError.collectAsState()

    LaunchedEffect(Unit) {
        vm.navigationEvent.collect { target ->
            if (target == "home") navigator.goHome()
            else if (target == "back") navigator.goBack()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        vm.startWakeServiceIfEnabled()
        vm.toggleListening()
    }

    val backgroundWakePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        vm.startWakeServiceIfEnabled()
    }

    val allRuntimePermissions = remember {
        arrayOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.SEND_SMS,
            Manifest.permission.ANSWER_PHONE_CALLS,
            Manifest.permission.POST_NOTIFICATIONS,
            if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
            else Manifest.permission.READ_EXTERNAL_STORAGE
        )
    }

    // Ensure background wake service starts automatically once permissions are granted
    LaunchedEffect(activeRoute) {
        if (activeRoute == Routes.DASHBOARD) {
            backgroundWakePermissionLauncher.launch(allRuntimePermissions)
        }
    }

    val mainTabRoutes = remember {
        setOf(Routes.DASHBOARD, Routes.VOICE_LIVE, Routes.DIRECTORY, Routes.PRODUCTIVITY, Routes.HOW_TO_USE)
    }

    BackHandler(enabled = activeRoute != null && activeRoute != Routes.DASHBOARD && activeRoute != Routes.SPLASH) {
        if (!navigator.goBack()) navigator.goHome()
    }

    BackHandler(enabled = activeRoute == Routes.DASHBOARD && (state == AssistantState.SPEAKING || state == AssistantState.LISTENING)) {
        if (state == AssistantState.SPEAKING) vm.stopSpeaking()
        if (state == AssistantState.LISTENING) vm.toggleListening()
    }

    val startDestination = if (settings.onboardingCompleted) Routes.SPLASH else Routes.ONBOARDING

    FuturisticBackdrop(
        reducedMotion = settings.reducedMotion,
        lowPerformance = settings.lowPerformanceMode
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            bottomBar = {
                if (activeRoute in mainTabRoutes) {
                    VegaRaisedOrbBottomBar(
                        navController = navController,
                        currentDestination = currentDest,
                        assistantState = state,
                        reducedMotion = settings.reducedMotion,
                        lowPerformance = settings.lowPerformanceMode,
                        onVoiceOrbClick = {
                            if (activeRoute != Routes.VOICE_LIVE) {
                                navigateToTab(navController, Routes.VOICE_LIVE)
                            }
                            permissionLauncher.launch(allRuntimePermissions)
                        }
                    )
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (activeRoute != Routes.SPLASH && activeRoute != Routes.VOICE_LIVE && activeRoute != Routes.COMPANION && !settings.lowPerformanceMode) {
                    VegaRoamingParrots(
                        modifier = Modifier.fillMaxSize().alpha(0.55f),
                        count = 2,
                        orbitX = 0.46f,
                        orbitY = 0.42f,
                        size = 0.17f,
                        secondsPerLoop = 20,
                        reducedMotion = settings.reducedMotion,
                        ringInMiddle = false
                    )
                }
                NavHost(
                    navController = navController,
                    startDestination = startDestination,
                    enterTransition = {
                        androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)) +
                            androidx.compose.animation.scaleIn(initialScale = 0.92f, animationSpec = androidx.compose.animation.core.tween(200))
                    },
                    exitTransition = {
                        androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150)) +
                            androidx.compose.animation.scaleOut(targetScale = 1.05f, animationSpec = androidx.compose.animation.core.tween(160))
                    }
                ) {
                    composable(Routes.SPLASH) {
                        SplashScreen(
                            settings = settings,
                            onFinished = {
                                navController.navigate(Routes.DASHBOARD) {
                                    popUpTo(Routes.SPLASH) { inclusive = true }
                                    launchSingleTop = true
                                }
                            }
                        )
                    }

                    composable(Routes.ONBOARDING) {
                        OnboardingScreen(
                            settings = settings,
                            onComplete = { name, owner, city ->
                                vm.saveSettings(
                                    settings.copy(
                                        assistantName = name.ifBlank { "Vega" },
                                        ownerName = owner.ifBlank { "RK" },
                                        defaultCity = city.ifBlank { "Hanamkonda" },
                                        wakeWordEnabled = true,
                                        silentAutoListen = true,
                                        onboardingCompleted = true
                                    ),
                                    newApiKey = null
                                )
                                backgroundWakePermissionLauncher.launch(allRuntimePermissions)
                                navigator.goHome()
                            }
                        )
                    }

                    composable(Routes.DASHBOARD) {
                        DashboardScreen(
                            settings = settings,
                            assistantState = state,
                            liveTranscript = liveTranscript,
                            lastHeardExact = lastHeardExact,
                            isDictating = isDictating,
                            messages = messages,
                            hasApiKey = hasKey,
                            errorMsg = errorMsg,
                            speechPack = vm.offlineSpeech.collectAsState().value,
                            onDownloadSpeechPack = { vm.downloadOfflineSpeech(settings.languageTag) },
                            onOpenSpeechPackSettings = { vm.openSpeechPackSettings() },
                            onMicClick = { permissionLauncher.launch(allRuntimePermissions) },
                            onStopSpeaking = vm::stopSpeaking,
                            onTriggerPopup = vm::triggerOverlayPopup,
                            onSendText = { vm.submitCommand(it, fromVoice = false) },
                            onOpenSettings = { navController.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                            onOpenPrivacy = { navController.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                            onToggleOwnerVoice = vm::setOnlyOwnerVoice,
                            onEnrollVoice = vm::calibrateOwnerVoice,
                            isEnrollingVoice = vm.isEnrollingVoice.collectAsState().value,
                            companionVm = companionVm,
                            onOpenCompanion = { navController.navigate(Routes.COMPANION) { launchSingleTop = true } }
                        )
                    }

                    composable(Routes.COMPANION) {
                        com.vega.assistant.companion.CompanionChatScreen(
                            vm = companionVm,
                            onBack = { navigator.goHome() },
                            onRunTask = { goal, done -> vm.submitCompanionTask(goal, done) }
                        )
                    }

                    composable(Routes.VOICE_LIVE) {
                        VoiceInteractionScreen(
                            settings = settings,
                            state = state,
                            isLiveChat = isLiveChat,
                            liveTranscript = liveTranscript,
                            lastHeardExact = lastHeardExact,
                            onBack = { navigator.goHome() },
                            onOpenSettings = { navController.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                            onOrbPress = { permissionLauncher.launch(allRuntimePermissions) },
                            onToggleLiveChat = {
                                if (isLiveChat) vm.stopRealTimeConversation()
                                else vm.startRealTimeConversation()
                            },
                            onStopSpeaking = vm::stopSpeaking
                        )
                    }

                    composable(Routes.DIRECTORY) {
                        FeatureDirectoryScreen(
                            features = vm.getFeatureDirectory(),
                            onBack = { navigator.goHome() },
                            onOpenSettings = { navController.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                            onTryCommand = { cmd ->
                                vm.submitCommand(cmd, fromVoice = false)
                                navigator.goHome()
                            }
                        )
                    }

                    composable(Routes.HOW_TO_USE) {
                        FeatureGuideScreen(
                            onBack = { navigator.goHome() },
                            onOpenSettings = { navController.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                            onRunSampleCommand = { cmd ->
                                vm.submitCommand(cmd, fromVoice = false)
                                navigator.goHome()
                            }
                        )
                    }

                    composable(Routes.PRODUCTIVITY) {
                        NotesAndContactsScreen(
                            notes = notes,
                            contacts = contacts,
                            onBack = { navigator.goHome() },
                            onOpenSettings = { navController.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                            onDeleteNote = vm::deleteNoteOrReminder,
                            onAddQuickNote = { vm.submitCommand("note $it", fromVoice = false) }
                        )
                    }

                    composable(Routes.SETTINGS) {
                        SettingsScreen(
                            settings = settings,
                            hasApiKey = hasKey,
                            hasVaultPass = hasVault,
                            hasDevicePin = vm.hasDevicePin.collectAsState().value,
                            isEnrollingVoice = vm.isEnrollingVoice.collectAsState().value,
                            voiceEnrollmentStatus = vm.voiceEnrollmentStatus.collectAsState().value,
                            offlineVoices = vm.offlineVoices.collectAsState().value,
                            offlineSpeech = vm.offlineSpeech.collectAsState().value,
                            onRefreshVoices = vm::refreshOfflineVoices,
                            onCheckOfflineSpeech = vm::checkOfflineSpeech,
                            onDownloadOfflineSpeech = vm::downloadOfflineSpeech,
                            onOpenVoiceDownloader = { vm.openVoiceDownloader() },
                            onPreviewVoice = vm::previewOfflineVoice,
                            onCalibrateVoice = vm::calibrateOwnerVoice,
                            onClearVoiceprint = vm::clearOwnerVoiceprint,
                            onBack = { navigator.goBack() },
                            onHome = { navigator.goHome() },
                            onSave = { updated, apiKey, _, devicePin ->
                                vm.saveSettings(updated, apiKey, null)
                                if (devicePin != null) vm.saveDevicePin(devicePin)
                            },
                            onClearDevicePin = { vm.saveDevicePin("") },
                            onWipeAll = {
                                vm.wipeAllLocalData()
                                companionVm.deleteEverything()
                                navigator.resetToOnboarding()
                            },
                            hasOpenAiKey = vm.hasOpenAiKey.collectAsState().value,
                            onSaveOpenAiKey = { vm.saveOpenAiKey(it) }
                        )
                    }

                    composable(Routes.PRIVACY) {
                        PrivacyAndBackupScreen(
                            settings = settings,
                            hasVaultPass = hasVault,
                            hasDevicePin = vm.hasDevicePin.collectAsState().value,
                            onBack = { navigator.goBack() },
                            onHome = { navigator.goHome() },
                            onSaveVaultPass = { pass -> vm.saveSettings(settings, null, pass) },
                            onSaveDevicePin = { pin -> vm.saveDevicePin(pin) },
                            onWipeAll = {
                                vm.wipeAllLocalData()
                                companionVm.deleteEverything()
                                navigator.resetToOnboarding()
                            }
                        )
                    }
                }
            }
        }

        val contactChoices by vm.pendingContactChoices.collectAsState()
        if (contactChoices.size > 1) {
            com.vega.assistant.ui.call.ContactChooser(
                choices = contactChoices,
                onPick = vm::pickContact,
                onCancel = vm::cancelContactChoice
            )
        }

        if (pending != null) {
            PendingActionDialog(
                proposal = pending!!,
                onConfirm = vm::confirmPendingAction,
                onCancel = vm::cancelPendingAction
            )
        }

        // "Teach me your voice" popup: opens by itself until the owner's voice is enrolled (or tapped "Later").
        val isEnrolling by vm.isEnrollingVoice.collectAsState()
        val enrollFinished by vm.enrollFinished.collectAsState()
        val enrollPhase by vm.enrollPhase.collectAsState()
        val enrollStep by vm.enrollStep.collectAsState()
        val enrollPrompt by vm.enrollPrompt.collectAsState()
        val enrollStatus by vm.voiceEnrollmentStatus.collectAsState()
        var enrollLater by rememberSaveable { mutableStateOf(false) }
        val needsEnroll = settings.onboardingCompleted && settings.onlyOwnerVoice && settings.ownerVoiceprintCsv.isBlank()
        if ((needsEnroll && !enrollLater) || isEnrolling || enrollFinished) {
            VoiceEnrollmentDialog(
                phase = enrollPhase,
                isEnrolling = isEnrolling,
                step = enrollStep,
                total = vm.enrollTotal,
                prompt = enrollPrompt,
                status = enrollStatus,
                onStart = vm::calibrateOwnerVoice,
                onLater = { enrollLater = true },
                onDone = vm::acknowledgeEnrollFinished
            )
        }
    }
}

@Composable
private fun VoiceEnrollmentDialog(
    phase: EnrollPhase,
    isEnrolling: Boolean,
    step: Int,
    total: Int,
    prompt: String,
    status: String,
    onStart: () -> Unit,
    onLater: () -> Unit,
    onDone: () -> Unit
) {
    val finished = phase == EnrollPhase.DONE
    val failed = phase == EnrollPhase.FAILED
    val recording = phase == EnrollPhase.RECORDING
    val pulse = rememberInfiniteTransition(label = "enrollPulse")
    val pulseScale by pulse.animateFloat(
        initialValue = 0.85f, targetValue = 1.15f,
        animationSpec = infiniteRepeatable(tween(700, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "enrollPulseScale"
    )
    AlertDialog(
        containerColor = Color(0xFF0E1530).copy(alpha = 0.94f),
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        modifier = Modifier.vegaGlow(if (finished) NeonCyan else NeonPurple, 18.dp, 28.dp, 0.30f),
        onDismissRequest = { if (!isEnrolling) { if (finished) onDone() else onLater() } },
        title = {
            Text(
                when {
                    finished -> "Your voice is locked in"
                    isEnrolling -> "Teaching ${AppName.current} your voice"
                    else -> "Teach ${AppName.current} your voice"
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!isEnrolling && !finished) {
                    Text(
                        if (failed) status
                        else "${AppName.current} will answer only to YOU, not to other people, the TV, music or videos. " +
                            "Say $total short phrases, once. Stay somewhere quiet and pause any music or video first."
                    )
                    Text("It keeps learning your voice a little every day.", style = MaterialTheme.typography.bodySmall)
                } else if (finished) {
                    Text(status)
                } else {
                    LinearProgressIndicator(
                        progress = { (step.coerceIn(0, total)).toFloat() / total.coerceAtLeast(1) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Phrase ${(step + 1).coerceAtMost(total)} of $total", style = MaterialTheme.typography.labelMedium)
                    if (prompt.isNotBlank() && phase != EnrollPhase.MODEL) {
                        Text(prompt, color = TextPrimary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier
                                .size(14.dp)
                                .scale(if (recording) pulseScale else 1f)
                                .background(if (recording) NeonCyan else TextSecondary, CircleShape)
                        )
                        Text(status)
                    }
                }
            }
        },
        confirmButton = {
            when {
                finished -> Button(onClick = onDone) { Text("Done") }
                isEnrolling -> {}
                else -> Button(onClick = onStart) { Text(if (failed) "Try again" else "Start") }
            }
        },
        dismissButton = {
            if (!isEnrolling && !finished) TextButton(onClick = onLater) { Text("Later") }
        }
    )
}

@Composable
private fun SplashScreen(settings: VegaSettings, onFinished: () -> Unit) {
    val name = settings.assistantName.ifBlank { "Vega" }
    var go by remember { mutableStateOf(false) }
    val reveal by animateFloatAsState(
        targetValue = if (go) 1f else 0f,
        animationSpec = tween(if (settings.reducedMotion) 400 else 1500, easing = FastOutSlowInEasing),
        label = "splash_reveal"
    )
    // 0 -> 1: particles swirl in and form the assistant's name
    val formation by animateFloatAsState(
        targetValue = if (go) 1f else 0f,
        animationSpec = tween(if (settings.reducedMotion) 500 else 2600, delayMillis = if (settings.reducedMotion) 0 else 300, easing = androidx.compose.animation.core.LinearEasing),
        label = "splash_word_formation"
    )
    LaunchedEffect(Unit) {
        go = true
        delay(if (settings.reducedMotion) 1300L else 4400L)
        onFinished()
    }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Image(
            painter = painterResource(R.drawable.vega_splash_ring),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().scale(0.86f + 0.14f * reveal).alpha(0.8f * reveal)
        )
        // Plasma orb charging up below the word
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 96.dp)
                .fillMaxWidth(0.46f)
                .aspectRatio(1f)
                .graphicsLayer {
                    val sc = 0.6f + 0.4f * formation
                    scaleX = sc; scaleY = sc
                    alpha = formation
                }
                .background(Brush.radialGradient(listOf(NeonCyan.copy(alpha = 0.30f), NeonViolet.copy(alpha = 0.12f), Color.Transparent)), CircleShape)
        ) {
            Image(
                painter = painterResource(R.drawable.vega_plasma_core),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(0.86f).clip(CircleShape).graphicsLayer { scaleX = 1.22f; scaleY = 1.22f }
            )
        }
        VegaWordFormation(
            word = name.uppercase(),
            progress = formation,
            modifier = Modifier.fillMaxSize()
        )
        if (!settings.lowPerformanceMode) {
            VegaRoamingParrots(
                modifier = Modifier.fillMaxSize().alpha(reveal),
                count = 2,
                orbitX = 0.42f,
                orbitY = 0.30f,
                size = 0.26f,
                secondsPerLoop = 11,
                reducedMotion = settings.reducedMotion
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = 70.dp)
                .alpha(((formation - 0.75f) / 0.25f).coerceIn(0f, 1f))
        ) {
            Text("Your voice assistant", color = TextSecondary, style = MaterialTheme.typography.bodyMedium, letterSpacing = 1.sp)
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .width(140.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.10f))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(formation)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Brush.horizontalGradient(listOf(NeonCyan, NeonViolet)))
                )
            }
        }
    }
}

@Composable
private fun OnboardingScreen(
    settings: VegaSettings,
    onComplete: (assistantName: String, ownerName: String, city: String) -> Unit
) {
    var name by remember { mutableStateOf(settings.assistantName.ifBlank { "Vega" }) }
    var owner by remember { mutableStateOf(settings.ownerName) }
    var city by remember { mutableStateOf(settings.defaultCity) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Welcome to ${AppName.current}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = NeonCyan)
            Spacer(Modifier.height(4.dp))
            Text(
                "Say \"${AppName.current}\", \"Hey ${AppName.current}\", or \"Ok ${AppName.current}\" anytime—even outside the app—to wake ${AppName.current} silently with zero beep.",
                color = TextSecondary
            )
        }
        item {
            GlassCard(reducedMotion = false) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Assistant Name (Default: Vega)") },
                    colors = vegaTextFieldColors(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                val sampleVariants = remember(name) {
                    com.vega.assistant.ai.WakeNameVariants
                        .generate(name, 10)
                        .joinToString(", ")
                }
                Text(
                    "Also wakes on 10 misspellings: $sampleVariants",
                    style = MaterialTheme.typography.labelSmall,
                    color = NeonCyan
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = owner,
                    onValueChange = { owner = it },
                    label = { Text("Your Name") },
                    colors = vegaTextFieldColors(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(value = city, onValueChange = { city = it }, label = { Text("Default City for Weather") }, colors = vegaTextFieldColors(), singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }
        item {
            Button(
                onClick = { onComplete(name, owner, city) },
                modifier = Modifier.fillMaxWidth().height(52.dp).vegaGlow(NeonCyan, 14.dp, 16.dp, 0.50f),
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = AmoledVoid),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("Enter ${AppName.current} Dashboard", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun DashboardScreen(
    settings: VegaSettings,
    assistantState: AssistantState,
    liveTranscript: String,
    lastHeardExact: String,
    isDictating: Boolean,
    messages: List<ChatMessageEntity>,
    hasApiKey: Boolean,
    errorMsg: String?,
    speechPack: com.vega.assistant.voice.VoiceAndSystemController.OfflineSpeechState,
    onDownloadSpeechPack: () -> Unit,
    onOpenSpeechPackSettings: () -> Unit,
    onMicClick: () -> Unit,
    onStopSpeaking: () -> Unit,
    onTriggerPopup: () -> Unit,
    onSendText: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onToggleOwnerVoice: (Boolean) -> Unit,
    onEnrollVoice: () -> Unit,
    isEnrollingVoice: Boolean,
    companionVm: CompanionViewModel,
    onOpenCompanion: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    val name = settings.assistantName.ifBlank { "Vega" }
    val owner = settings.ownerName.ifBlank { "there" }
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size + 1)
    }
    val suggestions = listOf(
        "Torch" to "flashlight",
        "Screenshot" to "take screenshot",
        "Play music" to "play music",
        "Battery" to "battery",
        "Lock" to "lock phone",
        "Volume up" to "volume up",
        "Volume down" to "volume down",
        "Split screen" to "split screen"
    )
    val greeting = when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
        in 5..11 -> "Good morning, "
        in 12..16 -> "Good afternoon, "
        else -> "Good evening, "
    }
    val stateLabel = when (assistantState) {
        AssistantState.LISTENING -> "LISTENING"
        AssistantState.THINKING -> "THINKING"
        AssistantState.SPEAKING -> "SPEAKING"
        else -> "READY"
    }
    val stateColor = when (assistantState) {
        AssistantState.LISTENING -> NeonCyan
        AssistantState.THINKING -> Color(0xFFC084FC)
        AssistantState.SPEAKING -> Color(0xFF34D399)
        else -> Color(0xFF94A3B8)
    }
    val micPulse by rememberInfiniteTransition(label = "mic_glow").animateFloat(
        initialValue = 0.25f, targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(if (settings.reducedMotion) 2000 else 800), RepeatMode.Reverse),
        label = "mic_glow_a"
    )
    val status = when {
        liveTranscript.isNotBlank() -> "\u201C$liveTranscript\u201D"
        assistantState == AssistantState.LISTENING -> "Yes\u2026"
        assistantState == AssistantState.THINKING -> "Thinking\u2026"
        assistantState == AssistantState.SPEAKING -> "Speaking\u2026"
        else -> ""
    }

    Column(modifier = Modifier.fillMaxSize().statusBarsPadding().imePadding().padding(horizontal = 18.dp, vertical = 10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    name.uppercase() + " AI",
                    style = MaterialTheme.typography.titleLarge.copy(
                        shadow = androidx.compose.ui.graphics.Shadow(color = NeonCyan, blurRadius = 18f)
                    ),
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.sp,
                    color = NeonCyan
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(stateColor))
                    Spacer(Modifier.width(6.dp))
                    Text(stateLabel.lowercase().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelMedium, color = stateColor)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VegaRoundIconButton(Icons.Default.OpenInNew, "Pop-Up Dock", onTriggerPopup)
                VegaRoundIconButton(Icons.Default.Settings, "Settings", onOpenSettings)
                Box(modifier = Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                    VegaRoamingParrotsAroundPopup(
                        reducedMotion = settings.reducedMotion,
                        lowPerformance = settings.lowPerformanceMode,
                        modifier = Modifier.matchParentSize(),
                        parrotSize = 20.dp,
                        orbit = 0.42f,
                        count = 2
                    )
                    Image(
                        painter = painterResource(R.drawable.vega_orb_3d),
                        contentDescription = "Voice",
                        modifier = Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onMicClick)
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 14.dp)
        ) {
            item {
                LonelinessToggleCard(vm = companionVm, onOpenChat = onOpenCompanion)
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Text(greeting, style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                    Text(
                        owner,
                        style = MaterialTheme.typography.headlineSmall.copy(shadow = androidx.compose.ui.graphics.Shadow(color = NeonViolet, blurRadius = 20f)),
                        fontWeight = FontWeight.Bold, color = NeonPurple
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth()
                        .vegaGlassGlow(cornerRadius = 18.dp, accent = if (settings.onlyOwnerVoice) NeonCyan else NeonViolet, glowAlpha = if (settings.onlyOwnerVoice) 0.32f else 0.16f)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = if (settings.onlyOwnerVoice) NeonCyan else TextSecondary, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Only my voice", color = TextPrimary, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            when {
                                !settings.onlyOwnerVoice -> "Off \u2014 listens to everyone"
                                settings.ownerVoiceprintCsv.isBlank() && isEnrollingVoice -> "Listening\u2026 speak the sample sentences"
                                settings.ownerVoiceprintCsv.isBlank() -> "Not enrolled yet"
                                else -> "On \u2014 voice verified"
                            },
                            color = if (settings.onlyOwnerVoice && settings.ownerVoiceprintCsv.isBlank()) NeonPurple else TextSecondary,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    if (settings.onlyOwnerVoice && settings.ownerVoiceprintCsv.isBlank() && !isEnrollingVoice) {
                        TextButton(onClick = onEnrollVoice) { Text("Enroll", color = NeonCyan) }
                    }
                    Switch(checked = settings.onlyOwnerVoice, onCheckedChange = onToggleOwnerVoice, colors = vegaSwitchColors())
                }
                if (liveTranscript.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(status, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = NeonCyan, maxLines = 2)
                } else if (lastHeardExact.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text("Heard: \u201C$lastHeardExact\u201D", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, color = TextSecondary, maxLines = 1)
                }
            }
            if (messages.isEmpty()) {
                item { VegaAssistantBubble("Hello $owner! How can I help you today?\nTap the orb or say \u201CHey $name\u201D.") }
            }
            items(messages, key = { it.id }) { msg ->
                if (msg.sender == "user") VegaUserBubble(msg.text) else VegaAssistantBubble(msg.text)
            }
            if (assistantState == AssistantState.THINKING) {
                item { VegaTypingBubble(settings.reducedMotion) }
            }
        }

        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(suggestions) { (label, cmd) ->
                Box(
                    modifier = Modifier
                        .vegaGlassGlow(cornerRadius = 20.dp, glowRadius = 10.dp, glowAlpha = 0.26f)
                        .clickable { onSendText(cmd) }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(label, color = TextPrimary, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        val packError = errorMsg != null && errorMsg.contains("offline", ignoreCase = true) && errorMsg.contains("Download", ignoreCase = true)
        if (speechPack.downloading) {
            Column(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(speechPack.message.ifBlank { "Downloading offline speech pack\u2026" }, color = NeonCyan, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                Spacer(Modifier.height(4.dp))
                if (speechPack.progress in 0..100) {
                    androidx.compose.material3.LinearProgressIndicator(progress = { speechPack.progress / 100f }, modifier = Modifier.fillMaxWidth(0.7f), color = NeonCyan, trackColor = Color.White.copy(alpha = 0.12f))
                } else {
                    androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth(0.7f), color = NeonCyan, trackColor = Color.White.copy(alpha = 0.12f))
                }
            }
        } else if (speechPack.installed && packError) {
            Text("Offline speech pack ready. Tap the mic and try again.", color = NeonCyan, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
        } else if (errorMsg != null) {
            Text(errorMsg, color = Color(0xFFFF8A8A), style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            if (packError) {
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    Button(
                        onClick = if (speechPack.supported) onDownloadSpeechPack else onOpenSpeechPackSettings,
                        modifier = Modifier.vegaGlow(NeonCyan, 10.dp, 20.dp, 0.45f),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = AmoledVoid)
                    ) { Text(if (speechPack.supported) "Download offline speech pack" else "Open voice input settings") }
                }
            }
            Spacer(Modifier.height(4.dp))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .vegaGlassGlow(cornerRadius = 30.dp, accent = if (input.isNotBlank()) NeonCyan else NeonViolet, glowRadius = 14.dp, glowAlpha = if (input.isNotBlank()) 0.40f else 0.18f)
                .padding(start = 18.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.foundation.text.BasicTextField(
                value = input,
                onValueChange = { input = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = TextPrimary),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(NeonCyan),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { if (input.isNotBlank()) { onSendText(input); input = "" } }),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    if (input.isEmpty()) Text("Type a command\u2026", color = TextSecondary, style = MaterialTheme.typography.bodyLarge)
                    inner()
                }
            )
            if (assistantState == AssistantState.SPEAKING) {
                IconButton(onClick = onStopSpeaking) {
                    Icon(Icons.AutoMirrored.Filled.VolumeOff, contentDescription = "Stop Speaking", tint = NeonPurple)
                }
            }
            if (input.isNotBlank()) {
                IconButton(onClick = { onSendText(input); input = "" }) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = NeonCyan)
                }
            }
            Box(modifier = Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                if (assistantState != AssistantState.IDLE) {
                    VegaRoamingParrotsAroundPopup(
                        reducedMotion = settings.reducedMotion,
                        lowPerformance = settings.lowPerformanceMode,
                        modifier = Modifier.matchParentSize(),
                        parrotSize = 16.dp,
                        orbit = 0.42f,
                        count = 2
                    )
                }
                IconButton(
                    onClick = onMicClick,
                    modifier = Modifier
                        .size(44.dp)
                        .vegaGlow(color = NeonCyan, radius = 12.dp, cornerRadius = 22.dp, alpha = 0.50f)
                        .border(
                            width = 3.dp,
                            color = if (assistantState == AssistantState.LISTENING) NeonCyan.copy(alpha = micPulse) else Color.Transparent,
                            shape = CircleShape
                        )
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(NeonCyan, NeonBlue)))
                ) {
                    Icon(
                        imageVector = if (assistantState == AssistantState.LISTENING) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = "Voice Input",
                        tint = AmoledVoid
                    )
                }
            }
        }
    }
}

@Composable
private fun VegaUserBubble(text: String) {
    val shape = RoundedCornerShape(22.dp)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Image(
            painter = painterResource(R.drawable.vega_wave),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.weight(1f).height(26.dp).alpha(0.8f)
        )
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .widthIn(max = 250.dp)
                .vegaGlow(color = NeonViolet, radius = 12.dp, cornerRadius = 22.dp, alpha = 0.40f)
                .clip(shape)
                .background(Brush.linearGradient(listOf(NeonBlue.copy(alpha = 0.62f), NeonViolet.copy(alpha = 0.68f))))
                .background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.24f), 0.45f to Color.Transparent))
                .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.55f), NeonViolet.copy(alpha = 0.30f), Color.White.copy(alpha = 0.20f))), shape)
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) { Text(text, color = Color.White, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun VegaAssistantAvatar() {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(NeonCyan.copy(alpha = 0.35f), NeonViolet.copy(alpha = 0.35f))))
            .border(1.dp, NeonCyan.copy(alpha = 0.55f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text("\u2726", color = NeonCyan, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun VegaTypingBubble(reducedMotion: Boolean) {
    val t = rememberInfiniteTransition(label = "typing")
    val shape = RoundedCornerShape(22.dp)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier
                .clip(shape)
                .background(Brush.linearGradient(listOf(NeonCyan.copy(alpha = 0.30f), Color(0xFF1E3250).copy(alpha = 0.85f))))
                .border(1.dp, NeonCyan.copy(alpha = 0.55f), shape)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (i in 0..2) {
                val a by t.animateFloat(
                    initialValue = 0.25f, targetValue = if (reducedMotion) 0.25f else 1f,
                    animationSpec = infiniteRepeatable(tween(600, delayMillis = i * 150), RepeatMode.Reverse),
                    label = "dot$i"
                )
                Box(Modifier.size(7.dp).alpha(a).clip(CircleShape).background(NeonCyan))
            }
        }
    }
}

@Composable
private fun VegaAssistantBubble(text: String) {
    val fence = Regex("```[a-zA-Z+#]*\\n([\\s\\S]*?)```")
    val hasCode = fence.containsMatchIn(text)
    val shape = RoundedCornerShape(22.dp)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .widthIn(max = if (hasCode) 330.dp else 270.dp)
                .vegaGlow(color = NeonCyan, radius = 12.dp, cornerRadius = 22.dp, alpha = 0.34f)
                .clip(shape)
                .background(Color(0xFF0B1226).copy(alpha = 0.55f))
                .background(Brush.linearGradient(listOf(NeonCyan.copy(alpha = 0.26f), Color(0xFF1E3250).copy(alpha = 0.55f))))
                .background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.20f), 0.40f to Color.Transparent))
                .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.50f), NeonCyan.copy(alpha = 0.55f), Color.White.copy(alpha = 0.10f))), shape)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            if (!hasCode) {
                Text(text, color = TextPrimary, style = MaterialTheme.typography.bodyLarge)
            } else {
                val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                val context = androidx.compose.ui.platform.LocalContext.current
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    var last = 0
                    fence.findAll(text).forEach { m ->
                        val before = text.substring(last, m.range.first).trim()
                        if (before.isNotEmpty()) Text(before, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                        val code = m.groupValues[1].trimEnd()
                        Box(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF0B1220)).padding(10.dp)
                        ) {
                            Text(
                                code, color = Color(0xFFB8F3FF), fontSize = 12.sp,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                modifier = Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState())
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            androidx.compose.material3.TextButton(onClick = {
                                clipboard.setText(androidx.compose.ui.text.AnnotatedString(code))
                                android.widget.Toast.makeText(context, "Code copied", android.widget.Toast.LENGTH_SHORT).show()
                            }) { Text("Copy code", color = NeonCyan) }
                            androidx.compose.material3.TextButton(onClick = {
                                val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, code) }
                                context.startActivity(Intent.createChooser(send, "Share code").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }) { Text("Share", color = NeonCyan) }
                        }
                        last = m.range.last + 1
                    }
                    val after = text.substring(last).trim()
                    if (after.isNotEmpty()) Text(after, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Text("\u2726", color = NeonPurple, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun VoiceInteractionScreen(
    settings: VegaSettings,
    state: AssistantState,
    isLiveChat: Boolean,
    liveTranscript: String,
    lastHeardExact: String,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onOrbPress: () -> Unit,
    onToggleLiveChat: () -> Unit,
    onStopSpeaking: () -> Unit
) {
    val name = settings.assistantName.ifBlank { "Vega" }
    val active = state == AssistantState.LISTENING || state == AssistantState.SPEAKING || isLiveChat
    val stageTransition = rememberInfiniteTransition(label = "voice_stage")
    val pulse by stageTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (settings.reducedMotion) 1f else 1.04f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "stage_pulse"
    )

    val orbSpin by stageTransition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(36000, easing = androidx.compose.animation.core.LinearEasing), RepeatMode.Restart),
        label = "orb_spin"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            VegaRoundIconButton(Icons.Default.Home, "Home", onBack)
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                Text(
                    when (state) {
                        AssistantState.LISTENING -> "Listening"
                        AssistantState.THINKING -> "Thinking"
                        AssistantState.SPEAKING -> "Speaking"
                        else -> "Ready"
                    },
                    style = MaterialTheme.typography.labelLarge, color = NeonCyan
                )
            }
            Spacer(Modifier.weight(1f))
            VegaRoundIconButton(Icons.Default.Settings, "Settings", onOpenSettings)
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clickable(onClick = onOrbPress),
            contentAlignment = Alignment.Center
        ) {
            if (!settings.lowPerformanceMode) {
                VegaRoamingParrots(
                    modifier = Modifier.fillMaxSize(),
                    formation = ParrotFormation.LOOPS,
                    count = 2,
                    orbitX = 0.40f,
                    orbitY = 0.27f,
                    size = 0.30f,
                    secondsPerLoop = if (active) 9 else 14,
                    reducedMotion = settings.reducedMotion,
                    ringInMiddle = false,
                    layer = 1
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.60f)
                    .aspectRatio(1f)
                    .scale(pulse)
                    .background(Brush.radialGradient(listOf(NeonCyan.copy(alpha = 0.30f), NeonViolet.copy(alpha = 0.14f), Color.Transparent)), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                // A true round orb: the plasma texture is cropped into a circle (its square edges are
                // scaled out of view) with a thin glowing rim, instead of showing the square image.
                Box(
                    modifier = Modifier
                        .fillMaxSize(0.86f)
                        .clip(CircleShape)
                        .border(2.dp, Brush.sweepGradient(listOf(NeonCyan, NeonViolet, NeonPurple, NeonCyan)), CircleShape)
                ) {
                    Image(
                        painter = painterResource(R.drawable.vega_plasma_core),
                        contentDescription = "Voice orb",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = 1.22f
                                scaleY = 1.22f
                                rotationZ = if (settings.reducedMotion) 0f else orbSpin
                            }
                    )
                    // soft edge shading so the sphere reads as round, not flat
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Brush.radialGradient(listOf(Color.Transparent, Color(0x55060826))))
                    )
                }
            }
            if (!settings.lowPerformanceMode) {
                VegaRoamingParrots(
                    modifier = Modifier.fillMaxSize(),
                    formation = ParrotFormation.LOOPS,
                    count = 2,
                    orbitX = 0.40f,
                    orbitY = 0.27f,
                    size = 0.30f,
                    secondsPerLoop = if (active) 9 else 14,
                    reducedMotion = settings.reducedMotion,
                    layer = 2
                )
            }
        }

        Image(
            painter = painterResource(R.drawable.vega_wave),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .alpha(if (active) 1f else 0.5f)
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = when {
                isLiveChat -> if (liveTranscript.isNotBlank()) liveTranscript else "Gemini Live active \u2014 speak & interrupt naturally"
                state == AssistantState.IDLE -> "Tap mic or say \"$name\", \"Hey $name\", \"Ok $name\""
                state == AssistantState.LISTENING -> if (liveTranscript.isNotBlank()) liveTranscript else "Yes \u2014 I'm listening"
                state == AssistantState.THINKING -> "Processing: \"$lastHeardExact\""
                else -> "Speaking response..."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            textAlign = TextAlign.Center,
            maxLines = 2
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, bottom = 30.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.width(84.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onToggleLiveChat).padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Chat, contentDescription = "Live Chat",
                    tint = if (isLiveChat) Color(0xFFFF9E9E) else TextPrimary, modifier = Modifier.size(30.dp)
                )
                Spacer(Modifier.height(4.dp))
                Text(if (isLiveChat) "End Live" else "Live Chat", color = if (isLiveChat) Color(0xFFFF9E9E) else TextPrimary, style = MaterialTheme.typography.labelLarge)
            }

            Box(modifier = Modifier.size(150.dp), contentAlignment = Alignment.Center) {
                VegaRoamingParrotsAroundPopup(
                    reducedMotion = settings.reducedMotion,
                    lowPerformance = settings.lowPerformanceMode,
                    modifier = Modifier.matchParentSize(),
                    parrotSize = 46.dp,
                    orbit = 0.40f,
                    count = 2
                )
                Box(
                    modifier = Modifier
                        .size(92.dp)
                        .shadow(16.dp, CircleShape, ambientColor = NeonCyan, spotColor = NeonViolet)
                        .clip(CircleShape)
                        .background(Color(0xFF07101F))
                        .border(3.dp, Brush.sweepGradient(listOf(NeonCyan, NeonViolet, NeonPurple, NeonCyan)), CircleShape)
                        .clickable(onClick = onOrbPress),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = if (state == AssistantState.LISTENING) Icons.Default.Stop else Icons.Default.Mic,
                            contentDescription = "Mic", tint = TextPrimary, modifier = Modifier.size(28.dp)
                        )
                        Text(if (state == AssistantState.LISTENING) "Stop Mic" else "Start Mic", color = TextPrimary, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            Column(
                modifier = Modifier.width(84.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onStopSpeaking).padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.AutoMirrored.Filled.VolumeOff, contentDescription = "Mute", tint = TextPrimary, modifier = Modifier.size(30.dp))
                Spacer(Modifier.height(4.dp))
                Text("Mute", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun VegaScreenHeader(title: String, onHome: () -> Unit, onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        VegaRoundIconButton(Icons.Default.Home, "Home", onHome)
        Spacer(Modifier.width(12.dp))
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = TextPrimary, maxLines = 1)
        VegaRoundIconButton(Icons.Default.Settings, "Settings", onSettings)
    }
}

@Composable
private fun FeatureDirectoryScreen(
    features: List<FeatureItem>,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onTryCommand: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<FeatureCategory?>(null) }

    val filtered = features.filter { item ->
        val catMatch = selectedCategory == null || item.category == selectedCategory
        val qMatch = query.isBlank() || item.title.contains(query, ignoreCase = true) || item.description.contains(query, ignoreCase = true) || item.voiceExamples.any { it.contains(query, ignoreCase = true) }
        catMatch && qMatch
    }

    Column(modifier = Modifier.fillMaxSize().statusBarsPadding().padding(16.dp)) {
        VegaScreenHeader("What to say", onBack, onOpenSettings)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search commands...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = NeonCyan) },
            colors = vegaTextFieldColors(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        )
        Spacer(Modifier.height(8.dp))
        val dirChipColors = FilterChipDefaults.filterChipColors(
            containerColor = Color.White.copy(alpha = 0.06f),
            labelColor = TextPrimary,
            selectedContainerColor = NeonViolet.copy(alpha = 0.35f),
            selectedLabelColor = NeonCyan
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { FilterChip(selected = selectedCategory == null, onClick = { selectedCategory = null }, colors = dirChipColors, label = { Text("All") }) }
            items(FeatureCategory.entries) { cat ->
                FilterChip(selected = selectedCategory == cat, onClick = { selectedCategory = if (selectedCategory == cat) null else cat }, colors = dirChipColors, label = { Text(cat.label) })
            }
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(filtered, key = { it.id }) { item ->
                val badgeColor = when (item.status) {
                    FeatureStatus.READY -> Color(0xFF00FFA3)
                    FeatureStatus.NEEDS_SETUP -> NeonCyan
                    FeatureStatus.PERMISSION_REQUIRED -> Color(0xFFFFC857)
                    FeatureStatus.UNAVAILABLE -> Color(0xFFFF6B6B)
                }
                GlassCard(accentColor = badgeColor.copy(alpha = 0.65f), reducedMotion = false) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = CircleShape,
                            color = badgeColor.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, badgeColor)
                        ) {
                            Text(
                                item.status.label,
                                color = badgeColor,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(item.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Spacer(Modifier.height(4.dp))
                    Text(item.statusReason, style = MaterialTheme.typography.labelSmall, color = TextPrimary.copy(alpha = 0.85f))
                    if (item.voiceExamples.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("SAY ANY ONE  \u2022  tap to try", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        item.voiceExamples.forEach { phrase ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(NeonCyan.copy(alpha = 0.10f))
                                    .border(1.dp, NeonCyan.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                                    .clickable { onTryCommand(phrase) }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Mic, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("\u201C$phrase\u201D", color = TextPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }
}

data class FeatureGuideCard(
    val id: String,
    val title: String,
    val howToUseSteps: String,
    val sayExamples: List<String>,
    val setupNote: String,
    val sampleTestCommand: String
)

@Composable
fun FeatureGuideScreen(
    onBack: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onRunSampleCommand: (String) -> Unit
) {
    val guides = remember {
        listOf(
            FeatureGuideCard(
                id = "wake_vega",
                title = "1. Wake Word & Hands-Free Response (No Beep)",
                howToUseSteps = "Say \"${AppName.current}\", \"Hey ${AppName.current}\", or \"Ok ${AppName.current}\" anytime—even when ${AppName.current} is closed—to wake ${AppName.current} silently and speak your command.",
                sayExamples = listOf("${AppName.current}", "Hey ${AppName.current}, what movies released recently in Kadapa?", "Ok ${AppName.current}, weather in Hanamkonda"),
                setupNote = "Background Voice Service listens silently and opens the floating ${AppName.current} dock.",
                sampleTestCommand = "Hey ${AppName.current}, flip a coin"
            ),
            FeatureGuideCard(
                id = "media_reels",
                title = "2. Next / Previous in Music, YouTube & Reels",
                howToUseSteps = "Say \"next song\" or \"previous song\" in any music app or YouTube. When watching Instagram Reels or YouTube Shorts, say \"next\" or \"previous\" to swipe.",
                sayExamples = listOf("${AppName.current}, next song", "Hey ${AppName.current}, previous song", "${AppName.current}, next"),
                setupNote = "Enable ${AppName.current} Accessibility service & Notification Access in Android Settings.",
                sampleTestCommand = "next song"
            ),
            FeatureGuideCard(
                id = "calls_wa",
                title = "3. Smart Calling & WhatsApp Contact Disambiguation",
                howToUseSteps = "Say \"Call <name>\" or \"Open WhatsApp <name>\". If multiple contacts match, ${AppName.current} announces each name and number so you can pick one.",
                sayExamples = listOf("Call Ravi", "Open WhatsApp Vinod", "Answer call"),
                setupNote = "Grant Contacts, Phone, and Call Log permissions.",
                sampleTestCommand = "Save contact Mom number 9876543210"
            ),
            FeatureGuideCard(
                id = "open_type_send",
                title = "4. Open Any App + Continuous Dictation & Send",
                howToUseSteps = "Say \"Open <any app name>\" to open any installed app. Tap a text box, say \"start typing\", dictate sentences naturally, and say \"send\" to tap Send.",
                sayExamples = listOf("Open WhatsApp", "Start typing", "Send", "Stop typing"),
                setupNote = "Requires ${AppName.current} Accessibility service for typing and clicking Send.",
                sampleTestCommand = "Open Camera"
            ),
            FeatureGuideCard(
                id = "lock_upi",
                title = "5. Screen Lock, Vault Passphrase & UPI Payments",
                howToUseSteps = "Say \"Lock them\" to lock the screen, or \"Open lock\" to verify your Keystore passphrase. For UPI, say \"Pay 250 to Ravi on PhonePe\" and enter PIN manually.",
                sayExamples = listOf("Lock them", "Open lock", "Pay 250 to Ravi on PhonePe"),
                setupNote = "Save your passphrase in Privacy & Security.",
                sampleTestCommand = "Convert 10 km to miles"
            )
        )
    }

    var expandedId by remember { mutableStateOf<String?>(guides.first().id) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            VegaScreenHeader("How to Use ${AppName.current}", onBack, onOpenSettings)
        }
        items(guides, key = { it.id }) { item ->
            val isExpanded = expandedId == item.id
            GlassCard(accentColor = if (isExpanded) NeonCyan else NeonPurple.copy(alpha = 0.55f), reducedMotion = false) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { expandedId = if (isExpanded) null else item.id },
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.7f))
                    ) {
                        Text(if (isExpanded) "Hide" else "Steps", color = NeonCyan)
                    }
                }
                if (isExpanded) {
                    Spacer(Modifier.height(8.dp))
                    Text(item.howToUseSteps, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    item.sayExamples.forEach { ex ->
                        Text("• \"$ex\"", style = MaterialTheme.typography.bodySmall, color = NeonCyan)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(item.setupNote, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { onRunSampleCommand(item.sampleTestCommand) },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = AmoledVoid),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Text("Test: \"${item.sampleTestCommand}\"", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun NotesAndContactsScreen(
    notes: List<NoteReminderEntity>,
    contacts: List<SavedContactEntity>,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onDeleteNote: (Long) -> Unit,
    onAddQuickNote: (String) -> Unit
) {
    var quickNote by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().statusBarsPadding().padding(16.dp)) {
        VegaScreenHeader("Notes & Contacts", onBack, onOpenSettings)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = quickNote,
                onValueChange = { quickNote = it },
                placeholder = { Text("New note...") },
                colors = vegaTextFieldColors(),
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(16.dp)
            )
            Button(
                onClick = {
                    if (quickNote.isNotBlank()) {
                        onAddQuickNote(quickNote)
                        quickNote = ""
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = AmoledVoid),
                shape = RoundedCornerShape(16.dp)
            ) { Text("Save", fontWeight = FontWeight.Bold) }
        }
        Spacer(Modifier.height(14.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Text("Notes, Timers & Reminders (${notes.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NeonCyan) }
            if (notes.isEmpty()) {
                item {
                    GlassCard(reducedMotion = false) {
                        Text("No saved notes or reminders yet. Say \"${AppName.current}, note buy groceries\" or type above.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
            }
            items(notes, key = { it.id }) { n ->
                GlassCard(reducedMotion = false) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(n.type.uppercase(), style = MaterialTheme.typography.labelSmall, color = NeonPurple, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(2.dp))
                            Text(n.content, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        }
                        IconButton(onClick = { onDeleteNote(n.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color(0xFFFF7B7B))
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.height(8.dp))
                Text("Saved Contacts (${contacts.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NeonCyan)
            }
            if (contacts.isEmpty()) {
                item {
                    GlassCard(reducedMotion = false) {
                        Text("Device contacts are searched automatically when you say \"Call <name>\" or \"Open WhatsApp <name>\".", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
            }
            items(contacts, key = { it.normalizedName }) { c ->
                GlassCard(reducedMotion = false) {
                    Text(c.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text(c.phoneNumber, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    settings: VegaSettings,
    hasApiKey: Boolean,
    hasVaultPass: Boolean,
    hasDevicePin: Boolean,
    isEnrollingVoice: Boolean,
    voiceEnrollmentStatus: String,
    offlineVoices: List<com.vega.assistant.voice.VoiceAndSystemController.OfflineVoiceInfo>,
    offlineSpeech: com.vega.assistant.voice.VoiceAndSystemController.OfflineSpeechState,
    onRefreshVoices: () -> Unit,
    onCheckOfflineSpeech: (String) -> Unit,
    onDownloadOfflineSpeech: (String) -> Unit,
    onOpenVoiceDownloader: () -> Unit,
    onPreviewVoice: (String, Float, Float) -> Unit,
    onCalibrateVoice: () -> Unit,
    onClearVoiceprint: () -> Unit,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onSave: (VegaSettings, String?, String?, String?) -> Unit,
    onClearDevicePin: () -> Unit,
    onWipeAll: () -> Unit,
    hasOpenAiKey: Boolean = false,
    onSaveOpenAiKey: (String) -> Unit = {}
) {
    val context = LocalContext.current
    var draft by remember(settings) { mutableStateOf(settings) }
    var apiKeyInput by remember { mutableStateOf("") }
    var openAiKeyInput by remember { mutableStateOf("") }
    var pinField by remember { mutableStateOf("") }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = NeonCyan)
                    }
                    Text("All ${AppName.current} Settings", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = TextPrimary)
                }
                IconButton(onClick = onHome) {
                    Icon(Icons.Default.Home, contentDescription = "Home", tint = NeonCyan)
                }
            }
            if (statusBanner != null) {
                Spacer(Modifier.height(4.dp))
                Text(statusBanner!!, color = Color(0xFF00FFA3), style = MaterialTheme.typography.bodySmall)
            }
        }

        // 0. Speech Cue & Beep Sound Control (In-App Toggle + Device Voice/Sound Shortcuts)
        item {
            val ctx = LocalContext.current
            GlassCard(reducedMotion = false) {
                Text("Speech Cue & Beep Sound Control", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NeonCyan)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Turn Off Speech Cue Sound", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Silences Notification & System streams while ${AppName.current} listens (keeps voice replies audible).",
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = draft.muteSpeechCueStreams,
                        onCheckedChange = { draft = draft.copy(muteSpeechCueStreams = it) },
                        colors = vegaSwitchColors()
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                ctx.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Voice Input Settings", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                ctx.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Phone Sound Settings", maxLines = 1)
                    }
                }
            }
        }

        // 1. Single API Key Input Box & AI Engine
        item {
            GlassCard(reducedMotion = false) {
                Text("AI & Gemini API Key (Single Input)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NeonCyan)
                Spacer(Modifier.height(8.dp))
                AiEngineMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(mode.label, color = TextPrimary)
                        Switch(
                            checked = draft.engineMode == mode,
                            onCheckedChange = { if (it) draft = draft.copy(engineMode = mode) },
                            colors = vegaSwitchColors()
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = draft.geminiModel,
                    onValueChange = { draft = draft.copy(geminiModel = it) },
                    label = { Text("Gemini Model") },
                    colors = vegaTextFieldColors(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    label = { Text(if (hasApiKey) "Gemini API Key (Saved — enter new to replace)" else "Gemini API Key") },
                    placeholder = { Text("Paste Gemini API key here...") },
                    colors = vegaTextFieldColors(),
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = openAiKeyInput,
                    onValueChange = { openAiKeyInput = it },
                    label = { Text(if (hasOpenAiKey) "OpenAI API Key (optional backup, saved)" else "OpenAI API Key (optional backup)") },
                    placeholder = { Text("Only used if Gemini fails. Leave empty to skip.") },
                    colors = vegaTextFieldColors(),
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 1B. 10 Voice Styles (Crisp, Smooth, Calm, Google Voices & Installed Device Voices) + Only My Voice
        item {
            GlassCard(reducedMotion = false) {
                Text("${AppName.current} Voices (10 Styles & Google Voices)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NeonCyan)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Active: ${draft.selectedVoicePreset}",
                    style = MaterialTheme.typography.bodySmall,
                    color = NeonPurple,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                com.vega.assistant.core.VEGA_VOICE_PRESETS.forEach { preset ->
                    val selected = draft.selectedVoicePreset == preset.title
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) NeonCyan.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                            .border(1.dp, if (selected) NeonCyan.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                            .clickable {
                                draft = draft.copy(
                                    selectedVoicePreset = preset.title,
                                    speechRate = preset.rate,
                                    speechPitch = preset.pitch,
                                    languageTag = preset.preferredLang ?: draft.languageTag
                                )
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(preset.title, color = if (selected) NeonCyan else TextPrimary, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            Text(preset.category, color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                        }
                        Text(if (selected) "Selected" else "Use", color = if (selected) NeonCyan else TextSecondary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Only My Voice (Voice Lock)", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text("Respond primarily to your voice level and ignore other speakers.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = draft.onlyOwnerVoice,
                        onCheckedChange = { draft = draft.copy(onlyOwnerVoice = it) },
                        colors = vegaSwitchColors()
                    )
                }
                val hasEnrolledPrint = settings.ownerVoiceprintCsv.isNotBlank()
                if (draft.onlyOwnerVoice || hasEnrolledPrint || isEnrollingVoice) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (hasEnrolledPrint) "Status: Biometric Voiceprint Enrolled (Active)"
                               else "Status: Not enrolled yet — tap below to record 3 voice samples",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hasEnrolledPrint) NeonCyan else NeonPurple
                    )
                    if (voiceEnrollmentStatus.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(voiceEnrollmentStatus, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onCalibrateVoice,
                            enabled = !isEnrollingVoice,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                if (isEnrollingVoice) "Recording Sample…"
                                else if (hasEnrolledPrint) "Re-Enroll My Voice (3x)"
                                else "Enroll My Voiceprint (3x)",
                                color = NeonCyan
                            )
                        }
                        if (hasEnrolledPrint) {
                            OutlinedButton(
                                onClick = {
                                    draft = draft.copy(ownerVoiceprintCsv = "")
                                    onClearVoiceprint()
                                }
                            ) {
                                Text("Reset", color = TextSecondary)
                            }
                        }
                    }
                }
            }
        }

        // 1a. Payment apps: Vega stays hands-off while GPay, PhonePe, Paytm, bank apps etc. are open
        item {
            var guardOn by remember { mutableStateOf(com.vega.assistant.service.PaymentGuard.isEnabled(context)) }
            GlassCard(accentColor = Color(0xFF00FFA3), reducedMotion = false) {
                Text("Payment apps", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NeonPurple)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Payment Safe Mode", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text(
                            "While a payment or banking app is open, ${AppName.current} hides its pop-up, stops reading the screen, taps, screenshots and wake word, and the agent will not operate it.",
                            color = TextSecondary, style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = guardOn,
                        onCheckedChange = { guardOn = it; com.vega.assistant.service.PaymentGuard.setEnabled(context, it) },
                        colors = vegaSwitchColors()
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Covers Google Pay, PhonePe, Paytm, BHIM, CRED, wallets and most bank apps. " +
                        "If one still says it can't run, it is blocking ALL accessibility services. Turn ${AppName.current} off in Accessibility settings while you pay, then turn it back on.",
                    color = TextSecondary, style = MaterialTheme.typography.labelSmall
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = {
                    runCatching {
                        context.startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }) { Text("Open Accessibility settings", color = NeonCyan) }

                // ---- One-tap "turn Vega off for this payment", with automatic turn-back-on ----
                var refresh by remember { mutableStateOf(0) }
                DisposableEffect(Unit) {
                    val owner = context.findLifecycleOwner()
                    val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
                        if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) refresh++
                    }
                    owner?.lifecycle?.addObserver(obs)
                    onDispose { owner?.lifecycle?.removeObserver(obs) }
                }
                val pauseActive = refresh >= 0 && com.vega.assistant.service.PaymentPause.isActive(context)
                val usageOk = refresh >= 0 && com.vega.assistant.service.PaymentPause.hasUsageAccess(context)
                val secureOk = refresh >= 0 && com.vega.assistant.service.PaymentPause.canWriteSecureSettings(context)
                Spacer(Modifier.height(14.dp))
                Text("Turn ${AppName.current} off for a payment", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                Text(
                    "Switches off the wake word, pop-up and ${AppName.current}'s accessibility service, then turns everything back on when that payment app is closed. " +
                        "You can also use the Pause for payment button in the ${AppName.current} notification or the ${AppName.current} pause Quick Settings tile.",
                    color = TextSecondary, style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        val action = if (pauseActive) com.vega.assistant.service.VegaVoiceForegroundService.ACTION_RESUME_PAYMENT
                        else com.vega.assistant.service.VegaVoiceForegroundService.ACTION_PAUSE_PAYMENT
                        runCatching {
                            androidx.core.content.ContextCompat.startForegroundService(
                                context,
                                android.content.Intent(context, com.vega.assistant.service.VegaVoiceForegroundService::class.java).setAction(action)
                            )
                        }
                        refresh++
                    },
                    modifier = Modifier.fillMaxWidth().vegaGlow(NeonCyan, 12.dp, 20.dp, 0.45f),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = AmoledVoid)
                ) { Text(if (pauseActive) "Resume ${AppName.current} now" else "Pause ${AppName.current} for payment") }
                Spacer(Modifier.height(8.dp))
                Text(
                    (if (usageOk) "\u2714 Usage access on: ${AppName.current} sees when the payment app closes." else "\u2716 Usage access off: ${AppName.current} can only turn back on after 5 minutes.") + "\n" +
                        (if (secureOk) "\u2714 Auto turn-on of the accessibility service is ready." else "\u2716 Without the permission below, you get a Turn ${AppName.current} back on notification instead of full automation."),
                    color = if (usageOk && secureOk) NeonCyan else TextSecondary, style = MaterialTheme.typography.labelSmall
                )
                if (!usageOk) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)
                                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }) { Text("Allow Usage access", color = NeonCyan) }
                }
                if (!secureOk) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "One-time, from a PC with USB debugging:\nadb shell pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS",
                        color = TextSecondary, style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        // 1b. Offline voices: download speech packs and voices inside the app
        item {
            com.vega.assistant.ui.components.OfflineVoicesCard(
                languageTag = draft.languageTag,
                selectedVoiceName = draft.selectedDeviceVoiceName,
                voices = offlineVoices,
                speech = offlineSpeech,
                onRefresh = onRefreshVoices,
                onCheckSpeech = { onCheckOfflineSpeech(draft.languageTag) },
                onDownloadSpeech = { onDownloadOfflineSpeech(draft.languageTag) },
                onOpenDownloader = onOpenVoiceDownloader,
                onPreview = { name -> onPreviewVoice(name, draft.speechRate, draft.speechPitch) },
                onUse = { name -> draft = draft.copy(selectedDeviceVoiceName = name) }
            )
        }

        // 2. Voice, Wake Word, Language & System Admin Controls (All in One Place)
        item {
            GlassCard(reducedMotion = false) {
                Text("Voice, Wake Word & Admin Controls", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NeonPurple)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = draft.assistantName,
                    onValueChange = { draft = draft.copy(assistantName = it) },
                    label = { Text("Assistant name (say this to wake her)") },
                    colors = vegaTextFieldColors(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                val identityCtx = LocalContext.current
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = {
                    val n = draft.assistantName.ifBlank { "Vega" }
                    com.vega.assistant.core.AppIdentity.apply(identityCtx, n)
                    com.vega.assistant.core.AppIdentity.requestPin(identityCtx, n)
                }) { Text("Add \"${draft.assistantName.ifBlank { "Vega" }}\" icon to home screen") }
                Text(
                    "After it is added, the icon and its label change by themselves every time you rename the assistant.",
                    style = MaterialTheme.typography.labelSmall, color = TextSecondary
                )
                val nameVariants = remember(draft.assistantName) {
                    com.vega.assistant.ai.WakeNameVariants.all(draft.assistantName, 80)
                }
                if (nameVariants.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Created ${nameVariants.size} ways she may hear this name (more are added from Gemini when you Save with an API key): " +
                            nameVariants.take(40).joinToString(", ") + if (nameVariants.size > 40) " \u2026" else "",
                        style = MaterialTheme.typography.labelSmall, color = NeonCyan
                    )
                    Text("Tap Save to apply. The background listener restarts with the new name.", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
                Spacer(Modifier.height(8.dp))
                Text("Language", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val curLang = draft.languageTag.lowercase().take(2)
                    for ((tag, label) in listOf("te-IN" to "తెలుగు", "hi-IN" to "हिन्दी", "en-IN" to "English")) {
                        if (curLang == tag.take(2)) {
                            Button(onClick = {}, modifier = Modifier.vegaGlow(NeonCyan, 12.dp, 20.dp, 0.50f), colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = AmoledVoid)) {
                                Text(label)
                            }
                        } else {
                            OutlinedButton(onClick = { draft = draft.copy(languageTag = tag) }) {
                                Text(label, color = TextPrimary)
                            }
                        }
                    }
                }
                Text("You can also say: \"switch to English\", \"switch to Hindi\" or \"switch to Telugu\".", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Spacer(Modifier.height(8.dp))
                Text("Speech Rate: ${"%.2f".format(draft.speechRate)}", color = TextPrimary)
                Slider(value = draft.speechRate, onValueChange = { draft = draft.copy(speechRate = it) }, valueRange = 0.6f..1.6f)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Background Wake Service (\"${draft.assistantName.ifBlank { "Vega" }}\")", color = TextPrimary)
                    Switch(checked = draft.wakeWordEnabled, onCheckedChange = { draft = draft.copy(wakeWordEnabled = it) }, colors = vegaSwitchColors())
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Silent Auto-Listen After Reply", color = TextPrimary)
                    Switch(checked = draft.silentAutoListen, onCheckedChange = { draft = draft.copy(silentAutoListen = it) }, colors = vegaSwitchColors())
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Announce Incoming Calls", color = TextPrimary)
                    Switch(checked = draft.announceIncomingCalls, onCheckedChange = { draft = draft.copy(announceIncomingCalls = it) }, colors = vegaSwitchColors())
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Reduced Motion", color = TextPrimary)
                    Switch(checked = draft.reducedMotion, onCheckedChange = { draft = draft.copy(reducedMotion = it) }, colors = vegaSwitchColors())
                }
                Spacer(Modifier.height(8.dp))
                Text("Parrots: ${draft.parrotCount}", color = TextPrimary)
                Slider(
                    value = draft.parrotCount.toFloat(),
                    onValueChange = { draft = draft.copy(parrotCount = it.roundToInt().coerceIn(1, 8)) },
                    valueRange = 1f..8f,
                    steps = 6
                )
                Text("Parrot Speed: ${"%.1f".format(draft.parrotSpeed)}x", color = TextPrimary)
                Slider(
                    value = draft.parrotSpeed,
                    onValueChange = { draft = draft.copy(parrotSpeed = (Math.round(it * 10f) / 10f).coerceIn(0.5f, 2f)) },
                    valueRange = 0.5f..2f
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Low-Performance Device Mode", color = TextPrimary)
                    Switch(checked = draft.lowPerformanceMode, onCheckedChange = { draft = draft.copy(lowPerformanceMode = it) }, colors = vegaSwitchColors())
                }

                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Accessibility Admin", color = NeonCyan) }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Overlay Popup", color = NeonPurple) }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Media Access", color = NeonCyan) }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Battery Unrestricted", color = NeonPurple) }
                }
            }
        }

        // 3. Vault Passphrase & Voice Unlock PIN in the Same Settings Screen
        item {
            GlassCard(reducedMotion = false) {
                Text("Vault Passphrase & Voice Unlock PIN", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NeonCyan)
                Spacer(Modifier.height(6.dp))
                Text(
                    if (hasVaultPass) "Vault passphrase is saved in Android Keystore."
                    else "Optional passphrase for \"${AppName.current}, open lock <passphrase>\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(6.dp))

                OutlinedTextField(
                    value = pinField,
                    onValueChange = { v -> pinField = v.filter { it.isDigit() }.take(12) },
                    label = {
                        Text(
                            if (hasDevicePin) "Phone Lock PIN (Saved — enter 4+ digits to replace)"
                            else "Phone Lock PIN (for \"${AppName.current}, unlock phone\")"
                        )
                    },
                    placeholder = { Text("Enter numeric PIN (4-12 digits)") },
                    colors = vegaTextFieldColors(),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (hasDevicePin) {
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = onClearDevicePin) {
                        Text("Remove Saved Phone PIN", color = Color(0xFFFF7B7B))
                    }
                }
            }
        }

        // 4. Single Save Button for Everything in One Place
        item {
            Button(
                onClick = {
                    onSave(
                        draft,
                        apiKeyInput.takeIf { it.isNotBlank() },
                        null,
                        pinField.takeIf { it.length >= 4 }
                    )
                    if (openAiKeyInput.isNotBlank()) onSaveOpenAiKey(openAiKeyInput)
                    statusBanner = "Saved all ${AppName.current} settings."
                    onBack()
                },
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = AmoledVoid),
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("Save All Settings", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PrivacyAndBackupScreen(
    settings: VegaSettings,
    hasVaultPass: Boolean,
    hasDevicePin: Boolean,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onSaveVaultPass: (String) -> Unit,
    onSaveDevicePin: (String) -> Unit,
    onWipeAll: () -> Unit
) {
    // Redirect to unified SettingsScreen so all settings, API key, vault passphrase, and PIN live in one place
    LaunchedEffect(Unit) {
        onBack()
    }
}

@Composable
private fun PendingActionDialog(
    proposal: PendingActionProposal,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    AlertDialog(
        containerColor = Color(0xFF0E1530).copy(alpha = 0.92f),
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        modifier = Modifier.vegaGlow(NeonCyan, 18.dp, 28.dp, 0.30f),
        onDismissRequest = onCancel,
        title = { Text(proposal.title) },
        text = { Text(proposal.detail) },
        confirmButton = { Button(onClick = onConfirm) { Text("Confirm") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } }
    )
}
