package com.dayone.app.ui.screens

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.dayone.app.DayOneApp
import com.dayone.app.data.JobState
import com.dayone.app.data.StreakCalculator
import com.dayone.app.data.StreakStats
import com.dayone.app.data.db.PhotoEntry
import com.dayone.app.data.db.Project
import com.dayone.app.data.db.Weekdays
import com.dayone.app.notify.ReminderScheduler
import com.dayone.app.ui.components.MonthGrid
import com.dayone.app.ui.components.StatTile
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectHomeScreen(
    projectId: Long,
    onCapture: () -> Unit,
    onTimeline: (Long?) -> Unit,
    onVideoExport: () -> Unit,
    onCompare: () -> Unit,
    onProjectSettings: () -> Unit,
    onBack: () -> Unit,
    viewModel: ProjectHomeViewModel = viewModel()
) {
    LaunchedEffect(projectId) { viewModel.load(projectId) }
    val project by viewModel.project.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val skippedDays by viewModel.skippedDays.collectAsStateWithLifecycle()
    val imports by viewModel.jobs.imports.collectAsStateWithLifecycle()
    val importing = imports[projectId] as? JobState.Running
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) { viewModel.jobs.messages.collect { snackbarHostState.showSnackbar(it) } }

    var visibleMonth by rememberSaveable { mutableStateOf(LocalDate.now().withDayOfMonth(1)) }
    var chosenDay by rememberSaveable { mutableStateOf<LocalDate?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importPhotos(uris)
    }

    // The picker can outlive this screen, so the day it was opened for has to as well.
    var dayToFill by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val dayLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val day = dayToFill
        dayToFill = null
        if (uri != null && day != null) viewModel.importForDay(uri, day)
    }

    val accent = project?.let { Color(it.colorArgb) } ?: MaterialTheme.colorScheme.primary

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(project?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onProjectSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Project settings")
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
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatTile(
                    value = stats.current.toString(),
                    label = "Streak",
                    accent = accent,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
                StatTile(
                    value = stats.best.toString(),
                    label = "Best",
                    accent = accent,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
                StatTile(
                    value = stats.total.toString(),
                    label = "Photos",
                    accent = accent,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
                StatTile(
                    value = "${(stats.completion * 100).toInt()}%",
                    label = "On time",
                    accent = accent,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
            }

            Spacer(Modifier.height(18.dp))

            val latest = entries.lastOrNull()
            if (latest != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(onClickLabel = "Open in the timeline") { onTimeline(latest.dateEpochDay) }
                ) {
                    AsyncImage(
                        model = latest.filePath,
                        contentDescription = "Most recent photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Surface(
                        color = Color.Black.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(12.dp)
                    ) {
                        Text(
                            LocalDate.ofEpochDay(latest.dateEpochDay)
                                .format(DateTimeFormatter.ofPattern("d MMM yyyy")),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("No photos yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            Button(
                onClick = onCapture,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) {
                Icon(Icons.Default.CameraAlt, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    when {
                        stats.doneToday -> "Retake today's photo"
                        stats.restDayToday -> "Take a photo anyway"
                        else -> "Take today's photo"
                    }
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { onTimeline(null) },
                    enabled = entries.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Timeline, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Timeline")
                }
                OutlinedButton(
                    onClick = onVideoExport,
                    enabled = entries.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Movie, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Make video")
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = onCompare,
                enabled = entries.size > 1,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Compare, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Compare two days")
            }

            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = { importLauncher.launch("image/*") },
                enabled = importing == null,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (importing != null) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.FileUpload, contentDescription = null)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    if (importing != null) "Importing ${(importing.progress * 100).toInt()}%"
                    else "Import photos for past days"
                )
            }

            Spacer(Modifier.height(22.dp))

            // ---- calendar --------------------------------------------------------
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { visibleMonth = visibleMonth.minusMonths(1) }) {
                            Icon(Icons.Default.ChevronLeft, contentDescription = "Previous month")
                        }
                        Text(
                            visibleMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center
                        )
                        IconButton(
                            onClick = { visibleMonth = visibleMonth.plusMonths(1) },
                            enabled = visibleMonth.isBefore(LocalDate.now().withDayOfMonth(1))
                        ) {
                            Icon(Icons.Default.ChevronRight, contentDescription = "Next month")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    MonthGrid(
                        month = visibleMonth,
                        capturedDays = entries.map { it.dateEpochDay }.toSet(),
                        skippedDays = skippedDays,
                        activeDaysMask = project?.activeDaysMask ?: Weekdays.ALL,
                        accent = accent,
                        firstDay = stats.firstDay,
                        onDayClick = { date ->
                            if (entries.any { it.dateEpochDay == date.toEpochDay() }) onTimeline(date.toEpochDay())
                            else chosenDay = date
                        }
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        scheduleSummary(project, stats),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Tap an empty day to add a photo or mark it as skipped.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(28.dp))
        }
    }

    chosenDay?.let { day ->
        EmptyDayDialog(
            day = day,
            skipped = day.toEpochDay() in skippedDays,
            scheduled = StreakCalculator.isActive(day, project?.activeDaysMask ?: Weekdays.ALL),
            canAdd = importing == null,
            onTakePhoto = { chosenDay = null; onCapture() },
            onAddPhoto = {
                chosenDay = null
                dayToFill = day
                dayLauncher.launch("image/*")
            },
            onSetSkipped = { skip ->
                chosenDay = null
                viewModel.setSkipped(day, skip)
            },
            onDismiss = { chosenDay = null }
        )
    }
}

/** What to do about a day with no photo: fill it in, or say it was missed on purpose. */
@Composable
private fun EmptyDayDialog(
    day: LocalDate,
    skipped: Boolean,
    scheduled: Boolean,
    canAdd: Boolean,
    onTakePhoto: () -> Unit,
    onAddPhoto: () -> Unit,
    onSetSkipped: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(day.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy"))) },
        text = {
            Column {
                Text(
                    when {
                        skipped -> "You skipped this day, so it doesn't count against your streak."
                        !scheduled -> "A rest day. It doesn't count against your streak."
                        day == LocalDate.now() -> "Today's photo isn't taken yet."
                        else -> "No photo for this day."
                    }
                )
                Spacer(Modifier.height(16.dp))
                if (day == LocalDate.now()) {
                    Button(onClick = onTakePhoto, modifier = Modifier.fillMaxWidth()) { Text("Take it now") }
                    Spacer(Modifier.height(4.dp))
                }
                OutlinedButton(onClick = onAddPhoto, enabled = canAdd, modifier = Modifier.fillMaxWidth()) {
                    Text("Add a photo from this phone")
                }
                if (scheduled || skipped) {
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = { onSetSkipped(!skipped) }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (skipped) "Undo skip" else "Mark as skipped")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

private fun scheduleSummary(project: Project?, stats: StreakStats): String {
    if (project == null) return ""
    val schedule = Weekdays.label(project.activeDaysMask)
    val missed = when (stats.missed) {
        0 -> "no missed days"
        1 -> "1 missed day"
        else -> "${stats.missed} missed days"
    }
    return "$schedule  •  $missed"
}

class ProjectHomeViewModel(app: Application) : AndroidViewModel(app) {

    private val repo get() = getApplication<DayOneApp>().repository
    private val settings get() = getApplication<DayOneApp>().settingsRepository

    private val _project = MutableStateFlow<Project?>(null)
    val project: StateFlow<Project?> = _project.asStateFlow()

    private val _entries = MutableStateFlow<List<PhotoEntry>>(emptyList())
    val entries: StateFlow<List<PhotoEntry>> = _entries.asStateFlow()

    val jobs get() = getApplication<DayOneApp>().jobs

    private val _skippedDays = MutableStateFlow<Set<Long>>(emptySet())
    val skippedDays: StateFlow<Set<Long>> = _skippedDays.asStateFlow()

    val stats: StateFlow<StreakStats> =
        combine(_entries, _project, _skippedDays) { entries, project, skipped ->
            StreakCalculator.compute(
                capturedDays = entries.map { it.dateEpochDay }.toSet(),
                activeDaysMask = project?.activeDaysMask ?: Weekdays.ALL,
                skippedDays = skipped
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StreakStats())

    private var loadedProjectId = -1L

    fun load(projectId: Long) {
        if (loadedProjectId == projectId) return
        loadedProjectId = projectId
        _skippedDays.value = settings.skippedDays(projectId)
        viewModelScope.launch {
            repo.observeProject(projectId).collect { _project.value = it }
        }
        viewModelScope.launch {
            repo.observeEntries(projectId).collect {
                // Saving a photo also clears that day's skip, so read the two together.
                _skippedDays.value = settings.skippedDays(projectId)
                _entries.value = it
            }
        }
    }

    /** Marks a day as missed on purpose, or takes that back. */
    fun setSkipped(day: LocalDate, skipped: Boolean) {
        val project = _project.value ?: return
        settings.setSkipped(project.id, day.toEpochDay(), skipped)
        _skippedDays.value = settings.skippedDays(project.id)
        if (day != LocalDate.now()) return
        viewModelScope.launch(Dispatchers.IO) {
            if (skipped) ReminderScheduler.markDoneToday(getApplication(), project.id)
            else ReminderScheduler.resumeToday(getApplication(), project)
        }
    }

    /**
     * Brings in existing photos - a restore from an older install, or filling in days that
     * were shot on the normal camera. Each file's date comes from its name or EXIF data.
     */
    fun importPhotos(uris: List<Uri>) {
        _project.value?.let { jobs.import(it, uris) }
    }

    fun importForDay(uri: Uri, day: LocalDate) {
        _project.value?.let { jobs.importForDay(it, uri, day) }
    }
}
