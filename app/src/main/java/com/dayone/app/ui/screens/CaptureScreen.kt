package com.dayone.app.ui.screens

import android.Manifest
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Grid3x3
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dayone.app.DayOneApp
import com.dayone.app.data.GhostMode
import com.dayone.app.data.GhostReference
import com.dayone.app.data.GridMode
import com.dayone.app.ui.components.ChoiceRow
import com.dayone.app.ui.components.SliderRow
import com.dayone.app.ui.components.SwitchRow
import com.dayone.app.ui.components.findActivity
import com.dayone.app.ui.components.hasPermission
import com.dayone.app.ui.components.rememberPermissionRequest
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureScreen(
    projectId: Long,
    onDone: () -> Unit,
    viewModel: CaptureViewModel = viewModel()
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    LaunchedEffect(projectId) { viewModel.load(projectId) }

    var hasCameraPermission by remember { mutableStateOf(context.hasPermission(Manifest.permission.CAMERA)) }
    val requestCamera = rememberPermissionRequest(Manifest.permission.CAMERA) { hasCameraPermission = it }
    // Coming back from system Settings, where it may just have been switched on.
    LifecycleResumeEffect(Unit) {
        hasCameraPermission = context.hasPermission(Manifest.permission.CAMERA)
        onPauseOrDispose { }
    }

    if (!hasCameraPermission) {
        PermissionRequestUi(onRequest = requestCamera, onBack = onDone)
        return
    }

    // The viewfinder is dark whatever the theme, so the clock and battery need to be light.
    DisposableEffect(Unit) {
        val bars = context.findActivity()?.window?.let { WindowCompat.getInsetsController(it, view) }
        val previous = bars?.isAppearanceLightStatusBars
        bars?.isAppearanceLightStatusBars = false
        onDispose { if (bars != null && previous != null) bars.isAppearanceLightStatusBars = previous }
    }

    // An update closes the app, which would lose a shot that hasn't been kept yet.
    DisposableEffect(Unit) {
        val updates = (context.applicationContext as DayOneApp).updates
        updates.cameraOpen = true
        onDispose { updates.cameraOpen = false }
    }

    val cameraController = remember { com.dayone.app.camera.CameraController(context) }
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }
    var cameraReady by remember { mutableStateOf(false) }
    val torchOn by cameraController.torchOn.collectAsStateWithLifecycle()
    val hasTorch by cameraController.hasTorch.collectAsStateWithLifecycle()
    val canSwitchCamera by cameraController.canSwitch.collectAsStateWithLifecycle()
    val usingFront by cameraController.useFrontCamera.collectAsStateWithLifecycle()
    var cameraError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        cameraController.bind(
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            front = settings.useFrontCamera,
            onReady = { cameraReady = true; cameraError = null },
            onError = {
                cameraReady = false
                cameraError = "The camera couldn't be opened. Another app may be using it."
            }
        )
        onDispose { cameraController.shutdown() }
    }

    // Screen-as-fill-light: push the window to full brightness while it's on.
    DisposableEffect(settings.faceLight, settings.faceLightIntensity) {
        val window = context.findActivity()?.window
        val previous = window?.attributes?.screenBrightness
        if (window != null && settings.faceLight) {
            window.attributes = window.attributes.apply {
                screenBrightness = settings.faceLightIntensity.coerceIn(0.2f, 1f)
            }
        }
        onDispose {
            if (window != null && previous != null) {
                window.attributes = window.attributes.apply { screenBrightness = previous }
            }
        }
    }

    // Composing a photo takes a moment - don't let the screen blank out mid-pose.
    DisposableEffect(settings.keepScreenOn) {
        view.keepScreenOn = settings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    var adjustOverlayMode by remember { mutableStateOf(false) }
    var showTuning by remember { mutableStateOf(false) }
    // Where the overlay sat when adjusting started, so one tap undoes a stray drag.
    var transformBeforeAdjust by remember { mutableStateOf<Triple<Float, Float, Float>?>(null) }

    // A lock can be switched on from Settings while this screen is open.
    LaunchedEffect(settings.ghostLocked) {
        if (settings.ghostLocked) {
            adjustOverlayMode = false
            transformBeforeAdjust = null
        }
    }
    var countdownRemaining by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    fun haptic() {
        if (settings.haptics) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    fun shoot() {
        if (!viewModel.beginCapture()) return
        val raw = File(context.cacheDir, "raw_${System.currentTimeMillis()}.jpg")
        val width = previewView.width
        val height = previewView.height
        haptic()
        cameraController.capture(
            outFile = raw,
            mirror = usingFront && settings.mirrorFrontCamera,
            displayRotation = previewView.display?.rotation
        ) { success, cause ->
            if (success) viewModel.processCapture(raw, settings.reviewBeforeSave, width, height)
            else viewModel.captureFailed(raw, cause)
        }
    }

    var countdownJob by remember { mutableStateOf<Job?>(null) }
    fun cancelCountdown() {
        countdownJob?.cancel()
        countdownRemaining = 0
    }

    // Back steps out of whatever is open first. Leaving outright with a shot on screen
    // would throw it away, which is what "Retake" is for.
    BackHandler(enabled = state.pending != null || countdownRemaining > 0 || adjustOverlayMode) {
        when {
            state.pending != null -> viewModel.discardPending()
            countdownRemaining > 0 -> cancelCountdown()
            else -> {
                adjustOverlayMode = false
                transformBeforeAdjust = null
            }
        }
    }

    // Countdown timer, so you can put the phone down and get into frame.
    fun requestShot() {
        if (countdownRemaining > 0) return
        countdownJob = scope.launch {
            if (settings.countdownSeconds > 0) {
                countdownRemaining = settings.countdownSeconds
                while (countdownRemaining > 0) {
                    delay(1000)
                    countdownRemaining--
                }
            }
            shoot()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(adjustOverlayMode, settings.ghostLocked) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (adjustOverlayMode && !settings.ghostLocked) {
                            // Nudge and resize the ghost itself to line it up precisely.
                            if (pan != androidx.compose.ui.geometry.Offset.Zero) {
                                viewModel.nudgeGhost(pan.x / size.width, pan.y / size.height)
                            }
                            if (zoom != 1f) viewModel.scaleGhost(zoom)
                        } else if (zoom != 1f) {
                            cameraController.setZoomRatio(cameraController.zoomRatio.value * zoom)
                        }
                    }
                }
                .pointerInput(adjustOverlayMode) {
                    detectTapGestures { offset ->
                        if (!adjustOverlayMode) cameraController.focusAt(previewView, offset.x, offset.y)
                    }
                }
        )

        CaptureOverlay(
            reference = state.reference,
            outline = state.referenceOutline,
            settings = settings,
            headFraction = state.project?.headFraction ?: 0.42f,
            faceCentred = state.project?.autoCropFace ?: true,
            modifier = Modifier.fillMaxSize()
        )

        // ---- top bar -------------------------------------------------------------
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            GlassIconButton(Icons.Default.Close, "Close", onClick = onDone)
            Spacer(Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color.Black.copy(alpha = 0.45f),
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text(
                        state.project?.name.orEmpty(),
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        buildString {
                            append("Day ${state.dayNumber}")
                            if (state.streak > 0) append("  •  ${state.streak} day streak")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.75f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            }
            Spacer(Modifier.width(8.dp))
            if (hasTorch) {
                GlassIconButton(
                    if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                    "Torch",
                    onClick = { cameraController.setTorch(!torchOn) }
                )
                Spacer(Modifier.width(8.dp))
            }
            GlassIconButton(
                Icons.Default.WbSunny,
                "Face light",
                highlighted = settings.faceLight,
                onClick = { viewModel.setFaceLight(!settings.faceLight) }
            )
            if (canSwitchCamera) {
                Spacer(Modifier.width(8.dp))
                GlassIconButton(Icons.Default.Cameraswitch, "Flip camera", onClick = {
                    cameraController.toggleCamera(lifecycleOwner, previewView) { front ->
                        viewModel.rememberLens(front)
                    }
                })
            }
        }

        // ---- countdown -----------------------------------------------------------
        AnimatedVisibility(
            visible = countdownRemaining > 0,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Text(
                countdownRemaining.toString(),
                style = MaterialTheme.typography.displayLarge,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        }

        // ---- bottom controls -----------------------------------------------------
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            if (state.alreadyCapturedToday) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.Black.copy(alpha = 0.5f),
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Already shot today - a new photo replaces it",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                    }
                }
            }

            // Overlay strength - the control people reach for most, so it stays on screen.
            if (settings.ghostMode != GhostMode.OFF && state.reference != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.BlurOn, contentDescription = "Overlay strength", tint = Color.White)
                    Slider(
                        value = settings.ghostAlpha,
                        onValueChange = { viewModel.setGhostAlpha(it) },
                        valueRange = 0.05f..0.95f,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp)
                    )
                    Text(
                        "${(settings.ghostAlpha * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row {
                    GlassIconButton(
                        Icons.Default.Tune,
                        "Overlay settings",
                        onClick = { showTuning = true }
                    )
                    Spacer(Modifier.width(8.dp))
                    if (settings.ghostLocked) {
                        // Locked: the only thing this button does is unlock, so a stray
                        // drag can never start from here.
                        GlassIconButton(
                            Icons.Default.Lock,
                            "Overlay locked - tap to unlock",
                            highlighted = true,
                            onClick = {
                                viewModel.setGhostLocked(false)
                                haptic()
                            }
                        )
                    } else {
                        GlassIconButton(
                            Icons.Default.OpenWith,
                            if (adjustOverlayMode) "Stop adjusting overlay" else "Move overlay",
                            highlighted = adjustOverlayMode,
                            onClick = {
                                adjustOverlayMode = !adjustOverlayMode
                                transformBeforeAdjust = if (adjustOverlayMode) {
                                    Triple(settings.ghostScale, settings.ghostOffsetX, settings.ghostOffsetY)
                                } else {
                                    null
                                }
                            }
                        )
                    }
                }

                ShutterButton(
                    enabled = cameraReady && !state.saving && countdownRemaining == 0,
                    busy = state.saving,
                    onClick = { requestShot() }
                )

                Row {
                    GlassIconButton(
                        Icons.Default.Timer,
                        "Countdown timer",
                        label = if (settings.countdownSeconds > 0) "${settings.countdownSeconds}s" else null,
                        onClick = {
                            val next = when (settings.countdownSeconds) {
                                0 -> 3
                                3 -> 5
                                5 -> 10
                                else -> 0
                            }
                            viewModel.setCountdown(next)
                        }
                    )
                    Spacer(Modifier.width(8.dp))
                    GlassIconButton(
                        Icons.Default.Grid3x3,
                        "Grid",
                        highlighted = settings.gridMode != GridMode.NONE,
                        onClick = {
                            val next = when (settings.gridMode) {
                                GridMode.NONE -> GridMode.THIRDS
                                GridMode.THIRDS -> GridMode.GRID
                                GridMode.GRID -> GridMode.CENTER
                                GridMode.CENTER -> GridMode.NONE
                            }
                            viewModel.setGridMode(next)
                        }
                    )
                }
            }

            if (adjustOverlayMode) {
                Text(
                    "Drag to move the overlay, pinch to resize",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 6.dp)
                )
                // Undo the drag you didn't mean, and lock the one you did.
                Row(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    transformBeforeAdjust?.let { before ->
                        val moved = before.first != settings.ghostScale ||
                            before.second != settings.ghostOffsetX ||
                            before.third != settings.ghostOffsetY
                        if (moved) {
                            GlassTextButton(Icons.AutoMirrored.Filled.Undo, "Undo") {
                                viewModel.applyGhostTransform(before.first, before.second, before.third)
                            }
                        }
                    }
                    if (settings.hasSavedGhostPosition) {
                        GlassTextButton(Icons.Default.Restore, "Saved position") {
                            viewModel.restoreGhostPosition()
                        }
                    }
                    GlassTextButton(Icons.Default.Lock, "Lock here") {
                        viewModel.setGhostLocked(true)
                        adjustOverlayMode = false
                        transformBeforeAdjust = null
                        haptic()
                    }
                }
            }
        }

        // ---- review sheet --------------------------------------------------------
        state.pending?.let { pending ->
            ReviewOverlay(
                pending = pending,
                onSave = { viewModel.confirmPending() },
                onRetake = { viewModel.discardPending() }
            )
        }

        (state.error ?: cameraError)?.let { message ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(16.dp)
            ) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        message,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = { viewModel.clearError(); cameraError = null }) {
                        Icon(Icons.Default.Close, contentDescription = "Dismiss")
                    }
                }
            }
        }
    }

    if (showTuning) {
        ModalBottomSheet(
            onDismissRequest = { showTuning = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            // Scrolls, because with every option open it is taller than a small phone.
            Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                Text(
                    "Overlay",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 16.dp, bottom = 4.dp)
                )
                ChoiceRow(
                    title = "Style",
                    options = GhostMode.entries.toList(),
                    selected = settings.ghostMode,
                    label = { it.label },
                    onSelect = { viewModel.setGhostMode(it) }
                )
                ChoiceRow(
                    title = "Reference photo",
                    options = GhostReference.entries.toList(),
                    selected = settings.ghostReference,
                    label = { it.label },
                    onSelect = { viewModel.setGhostReference(it) }
                )
                ChoiceRow(
                    title = "Grid",
                    options = GridMode.entries.toList(),
                    selected = settings.gridMode,
                    label = { it.label },
                    onSelect = { viewModel.setGridMode(it) }
                )
                SwitchRow(
                    title = "Lock the overlay in place",
                    subtitle = if (settings.ghostLocked) {
                        "Drag and pinch can't move it. Unlock to adjust."
                    } else {
                        "Stops a stray drag or pinch shifting it, and remembers where it is"
                    },
                    checked = settings.ghostLocked,
                    onCheckedChange = { viewModel.setGhostLocked(it) }
                )
                SliderRow(
                    title = "Overlay size",
                    valueLabel = "${(settings.ghostScale * 100).toInt()}%",
                    value = settings.ghostScale,
                    range = 0.4f..3f,
                    enabled = !settings.ghostLocked,
                    onValueChange = { viewModel.setGhostScale(it) }
                )
                SwitchRow(
                    title = "Head guide oval",
                    subtitle = "Shows where the auto-crop will put your face",
                    checked = settings.showFaceGuide,
                    onCheckedChange = { viewModel.setFaceGuide(it) }
                )
                if (settings.showFaceGuide) {
                    SliderRow(
                        title = "Guide oval size",
                        valueLabel = "${(settings.faceGuideScale * 100).toInt()}%",
                        value = settings.faceGuideScale,
                        range = 0.4f..2f,
                        onValueChange = { viewModel.setFaceGuideScale(it) }
                    )
                }
                SwitchRow(
                    title = "Face light",
                    subtitle = "Turns the screen around the frame into a soft light for dim rooms",
                    checked = settings.faceLight,
                    onCheckedChange = { viewModel.setFaceLight(it) }
                )
                if (settings.faceLight) {
                    SliderRow(
                        title = "Face light brightness",
                        valueLabel = "${(settings.faceLightIntensity * 100).toInt()}%",
                        value = settings.faceLightIntensity,
                        range = 0.2f..1f,
                        onValueChange = { viewModel.setFaceLightIntensity(it) }
                    )
                }
                SwitchRow(
                    title = "Mirror the overlay",
                    subtitle = "Use if the reference photo was taken on the other camera",
                    checked = settings.ghostFlip,
                    onCheckedChange = { viewModel.setGhostFlip(it) }
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.saveGhostPosition() },
                        enabled = !settings.ghostLocked,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Save position")
                    }
                    OutlinedButton(
                        onClick = { viewModel.restoreGhostPosition() },
                        enabled = settings.hasSavedGhostPosition && !settings.ghostLocked,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Restore, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Restore saved")
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.resetGhostTransform() },
                        enabled = !settings.ghostLocked,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Centre it")
                    }
                    Button(onClick = { showTuning = false }, modifier = Modifier.weight(1f)) { Text("Done") }
                }
                Text(
                    "Overlay is at ${offsetLabel(settings.ghostOffsetX, settings.ghostOffsetY)}, " +
                        "${(settings.ghostScale * 100).toInt()}% size",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
                if (state.referenceLabel.isNotBlank()) {
                    Text(
                        "Reference: ${state.referenceLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }
        }
    }

    state.lastSavedEntry?.let { entry ->
        LaunchedEffect(entry.id, entry.dateEpochDay) { onDone() }
    }
}

@Composable
private fun ReviewOverlay(pending: PendingShot, onSave: () -> Unit, onRetake: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.92f))
            // Otherwise taps between the buttons fall through to the camera behind.
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .systemBarsPadding()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            androidx.compose.foundation.Image(
                bitmap = pending.preview,
                contentDescription = "Photo just taken",
                // Shrinks to fit in landscape, so the buttons below stay on screen.
                modifier = Modifier
                    .weight(1f, fill = false)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(20.dp))
            )
            Spacer(Modifier.height(20.dp))
            Text(
                "Keep this one?",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onRetake) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Retake")
                }
                Button(onClick = onSave) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Save")
                }
            }
        }
    }
}

@Composable
private fun ShutterButton(enabled: Boolean, busy: Boolean, onClick: () -> Unit) {
    val scale by animateFloatAsState(if (enabled) 1f else 0.9f, label = "shutter-scale")
    Box(
        modifier = Modifier
            .size(78.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = if (enabled) 0.95f else 0.5f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Take photo" },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size((62 * scale).dp)
                .clip(CircleShape)
                .background(if (busy) Color.Gray else Color.White)
        )
        if (busy) {
            androidx.compose.material3.CircularProgressIndicator(
                modifier = Modifier.size(32.dp),
                color = Color.Black
            )
        }
    }
}

@Composable
private fun GlassIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    highlighted: Boolean = false,
    label: String? = null,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
        else Color.Black.copy(alpha = 0.45f),
        modifier = Modifier.size(44.dp)
    ) {
        Box(
            // clickable, not a bare tap detector: this is what TalkBack and keyboards look for.
            modifier = Modifier.clickable(role = Role.Button, onClickLabel = contentDescription, onClick = onClick)
                .then(
                    // The icon carries the name; a text label ("3s") needs it added.
                    if (label != null) Modifier.semantics { this.contentDescription = "$contentDescription, $label" }
                    else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            if (label != null) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            } else {
                Icon(
                    icon,
                    contentDescription = contentDescription,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

/**
 * Human-readable overlay offset. Printing the numbers means a position can be written
 * down and dialled back in by hand if everything else fails.
 */
private fun offsetLabel(dx: Float, dy: Float): String {
    if (dx == 0f && dy == 0f) return "centre"
    val x = (dx * 100).toInt()
    val y = (dy * 100).toInt()
    return "${if (x >= 0) "+" else ""}$x%, ${if (y >= 0) "+" else ""}$y%"
}

/** Pill-shaped icon + label button for the in-viewfinder actions that need a word on them. */
@Composable
private fun GlassTextButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color.Black.copy(alpha = 0.55f),
        modifier = Modifier.clickable(onClick = onClick).semantics { contentDescription = label }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
    }
}

@Composable
private fun PermissionRequestUi(onRequest: () -> Unit, onBack: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                "DayOne needs the camera to take your daily photo.",
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onRequest) { Text("Allow camera") }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onBack) { Text("Not now") }
        }
    }
}
