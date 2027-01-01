package com.dayone.app.ui.screens

import android.app.Application
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dayone.app.DayOneApp
import com.dayone.app.data.AppSettings
import com.dayone.app.data.db.PhotoEntry
import com.dayone.app.data.db.Project
import com.dayone.app.ui.components.ChoiceRow
import com.dayone.app.ui.components.SectionHeader
import com.dayone.app.ui.components.SettingsCard
import com.dayone.app.ui.components.SliderRow
import com.dayone.app.ui.components.SwitchRow
import com.dayone.app.ui.components.rememberSharedStorageAction
import com.dayone.app.video.ExportManager
import com.dayone.app.video.OverlayOptions
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoExportScreen(
    projectId: Long,
    onBack: () -> Unit,
    viewModel: VideoExportViewModel = viewModel()
) {
    val context = LocalContext.current
    LaunchedEffect(projectId) { viewModel.load(projectId) }

    val project by viewModel.project.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val globalExportState by ExportManager.state.collectAsStateWithLifecycle()
    // An export running for another project shouldn't take over this screen.
    val exportState = when (val s = globalExportState) {
        is ExportManager.State.Running -> if (s.projectId == projectId) s else ExportManager.State.Idle
        is ExportManager.State.Done -> if (s.projectId == projectId) s else ExportManager.State.Idle
        is ExportManager.State.Failed -> if (s.projectId == projectId) s else ExportManager.State.Idle
        is ExportManager.State.Cancelled -> if (s.projectId == projectId) s else ExportManager.State.Idle
        ExportManager.State.Idle -> ExportManager.State.Idle
    }

    val hasBirthday = project?.birthDateMillis != null
    val overlays = OverlayOptions(
        showDayNumber = settings.videoShowDayNumber,
        showDate = settings.videoShowDate,
        showAge = settings.videoShowAge && hasBirthday,
        showYear = settings.videoShowYear,
        showNote = settings.videoShowNote,
        showProjectName = settings.videoShowProjectName,
        showProgressBar = settings.videoShowProgressBar
    )
    val busyElsewhere = globalExportState.let { it is ExportManager.State.Running && it.projectId != projectId }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val withSharedStorage = rememberSharedStorageAction(
        onDenied = { scope.launch { snackbarHostState.showSnackbar("DayOne needs the storage permission to do that") } }
    )
    var favouritesOnly by rememberSaveable { mutableStateOf(false) }

    // Encoding stops if the phone sleeps, so hold the screen on while this is being watched.
    val view = LocalView.current
    val encoding = exportState is ExportManager.State.Running
    DisposableEffect(encoding) {
        view.keepScreenOn = encoding
        onDispose { view.keepScreenOn = false }
    }

    val selected = remember(entries, favouritesOnly) {
        if (favouritesOnly) entries.filter { it.favorite } else entries
    }

    val estimatedSeconds = remember(selected, settings) {
        val perPhoto = settings.videoMillisPerPhoto / 1000f
        max(1, (selected.size * perPhoto).toInt())
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Make video") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Text(
                when (selected.size) {
                    0 -> if (favouritesOnly) "No favourites yet - star some days in the timeline first." else "No photos yet."
                    1 -> "Just the one photo so far - a timelapse gets going with a few more days."
                    else -> "${selected.size} photos will be stitched into a timelapse - about " +
                        "${durationLabel(estimatedSeconds)} at ${settings.videoResolution}p, ${settings.videoFps}fps."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )

            SectionHeader("Burned-in overlays")
            SettingsCard {
                SwitchRow("Day number", checked = settings.videoShowDayNumber) { on ->
                    viewModel.updateSettings { it.copy(videoShowDayNumber = on) }
                }
                SwitchRow("Date", checked = settings.videoShowDate) { on ->
                    viewModel.updateSettings { it.copy(videoShowDate = on) }
                }
                SwitchRow(
                    title = "Age",
                    subtitle = if (hasBirthday) null else "Set a birthday in project settings first",
                    checked = overlays.showAge,
                    enabled = hasBirthday
                ) { on -> viewModel.updateSettings { it.copy(videoShowAge = on) } }
                SwitchRow("Year", checked = settings.videoShowYear) { on ->
                    viewModel.updateSettings { it.copy(videoShowYear = on) }
                }
                SwitchRow("Day notes", checked = settings.videoShowNote) { on ->
                    viewModel.updateSettings { it.copy(videoShowNote = on) }
                }
                SwitchRow("Project name", checked = settings.videoShowProjectName) { on ->
                    viewModel.updateSettings { it.copy(videoShowProjectName = on) }
                }
                SwitchRow("Progress bar", checked = settings.videoShowProgressBar) { on ->
                    viewModel.updateSettings { it.copy(videoShowProgressBar = on) }
                }
            }

            SectionHeader("Video")
            SettingsCard {
                ChoiceRow(
                    title = "Resolution",
                    options = listOf(720, 1080, 1440),
                    selected = settings.videoResolution,
                    label = { "${it}p" },
                    onSelect = { viewModel.updateSettings { s -> s.copy(videoResolution = it) } }
                )
                ChoiceRow(
                    title = "Frame rate",
                    options = listOf(24, 30, 60),
                    selected = settings.videoFps,
                    label = { "$it fps" },
                    onSelect = { viewModel.updateSettings { s -> s.copy(videoFps = it) } }
                )
                ChoiceRow(
                    title = "Time per photo",
                    options = listOf(50, 80, 100, 150, 200, 330, 500, 1000),
                    selected = settings.videoMillisPerPhoto,
                    label = { paceLabel(it) },
                    onSelect = { viewModel.updateSettings { s -> s.copy(videoMillisPerPhoto = it) } }
                )
                SliderRow(
                    title = "Fine tune pace",
                    valueLabel = paceLabel(settings.videoMillisPerPhoto),
                    value = settings.videoMillisPerPhoto.toFloat(),
                    range = 30f..1000f,
                    onValueChange = { value ->
                        // Snap to 10ms so the label doesn't jitter between neighbouring frames.
                        val ms = (value / 10f).roundToInt() * 10
                        viewModel.updateSettings { it.copy(videoMillisPerPhoto = ms.coerceIn(30, 1000)) }
                    }
                )
                SwitchRow(
                    title = "Crossfade between days",
                    subtitle = "Smooth blend instead of a hard cut",
                    checked = settings.videoCrossfade
                ) { value -> viewModel.updateSettings { it.copy(videoCrossfade = value) } }
                SwitchRow(
                    title = "Newest first",
                    subtitle = "Play the timelapse backwards",
                    checked = settings.videoNewestFirst
                ) { value -> viewModel.updateSettings { it.copy(videoNewestFirst = value) } }
                SwitchRow(
                    title = "Save to Gallery",
                    subtitle = "Copies the finished video to Movies/DayOne so it shows up in your gallery and files",
                    checked = settings.videoSaveToGallery
                ) { value ->
                    if (value) withSharedStorage { viewModel.updateSettings { it.copy(videoSaveToGallery = true) } }
                    else viewModel.updateSettings { it.copy(videoSaveToGallery = false) }
                }
                SwitchRow(
                    title = "Favourites only",
                    subtitle = "Only include days you starred in the timeline",
                    checked = favouritesOnly
                ) { favouritesOnly = it }
            }

            Spacer(Modifier.height(24.dp))

            val export = {
                val start = { viewModel.export(selected, overlays) }
                // Only Android 8 and 9 have a permission to ask for, and only to fill Movies.
                if (settings.videoSaveToGallery) withSharedStorage(start) else start()
            }

            when (val state = exportState) {
                is ExportManager.State.Running -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        LinearProgressIndicator(
                            progress = { state.progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("Encoding ${(state.progress * 100).toInt()}%")
                        Text(
                            "You can leave this screen - the export keeps running.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { ExportManager.cancel() }) { Text("Cancel") }
                    }
                }

                is ExportManager.State.Done -> {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Video ready", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (state.inGallery) "Saved to ${state.displayPath} - open it from your gallery or Files app any time."
                                else "Saved inside the app at ${state.displayPath}.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW).apply {
                                                    setDataAndType(state.shareUri, "video/mp4")
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                            )
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Play")
                                }
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent.createChooser(
                                                    Intent(Intent.ACTION_SEND).apply {
                                                        type = "video/mp4"
                                                        putExtra(Intent.EXTRA_STREAM, state.shareUri)
                                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                    },
                                                    "Share video"
                                                )
                                            )
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Share")
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { ExportManager.reset() },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Make another") }
                        }
                    }
                }

                is ExportManager.State.Failed -> {
                    Text(
                        "Export failed: ${state.message}",
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.height(12.dp))
                    ExportButton(enabled = selected.isNotEmpty() && !busyElsewhere, onClick = export)
                }

                else -> {
                    ExportButton(enabled = selected.isNotEmpty() && !busyElsewhere, onClick = export)
                    if (busyElsewhere) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Another project's video is still being made. This one can start once that finishes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (exportState is ExportManager.State.Cancelled) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Export cancelled.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(32.dp))
        }
    }
}

/** "120ms" reads as nothing to most people; "8 photos/sec" does. */
private fun paceLabel(millis: Int): String {
    val perSecond = 1000f / millis
    return when {
        millis >= 1000 -> "${millis / 1000}s each"
        perSecond >= 2f -> "${millis}ms  (${perSecond.roundToInt()}/sec)"
        else -> "${millis}ms"
    }
}

@Composable
private fun ExportButton(enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
    ) {
        Icon(Icons.Default.Movie, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("Export video")
    }
}

private fun durationLabel(seconds: Int): String =
    if (seconds < 60) "${seconds}s" else "${seconds / 60}m ${seconds % 60}s"

class VideoExportViewModel(app: Application) : AndroidViewModel(app) {

    private val repo get() = getApplication<DayOneApp>().repository
    private val settingsRepo get() = getApplication<DayOneApp>().settingsRepository

    private val _project = MutableStateFlow<Project?>(null)
    val project: StateFlow<Project?> = _project.asStateFlow()

    private val _entries = MutableStateFlow<List<PhotoEntry>>(emptyList())
    val entries: StateFlow<List<PhotoEntry>> = _entries.asStateFlow()

    val settings: StateFlow<AppSettings> get() = settingsRepo.settings

    private var loadedProjectId = -1L

    fun load(projectId: Long) {
        if (loadedProjectId == projectId) return
        loadedProjectId = projectId
        viewModelScope.launch {
            _project.value = repo.getProject(projectId)
            repo.observeEntries(projectId).collect { _entries.value = it }
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) = settingsRepo.update(transform)

    fun export(chosen: List<PhotoEntry>, options: OverlayOptions) {
        val project = _project.value ?: return
        // Counted over every photo, so leaving some out doesn't renumber the rest.
        val dayNumbers = _entries.value.withIndex().associate { (index, entry) -> entry.id to index + 1 }
        ExportManager.start(getApplication(), project, chosen, options, settings.value, dayNumbers)
    }
}
