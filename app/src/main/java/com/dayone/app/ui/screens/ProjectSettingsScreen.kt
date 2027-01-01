package com.dayone.app.ui.screens

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dayone.app.DayOneApp
import com.dayone.app.data.Birthdays
import com.dayone.app.data.GalleryMigrator
import com.dayone.app.data.JobState
import com.dayone.app.data.db.Project
import com.dayone.app.data.db.Weekdays
import com.dayone.app.notify.ReminderScheduler
import com.dayone.app.ui.components.AccentPicker
import com.dayone.app.ui.components.BirthdayDialog
import com.dayone.app.ui.components.ChoiceRow
import com.dayone.app.ui.components.ConfirmDialog
import com.dayone.app.ui.components.SectionHeader
import com.dayone.app.ui.components.SettingRow
import com.dayone.app.ui.components.SettingsCard
import com.dayone.app.ui.components.SliderRow
import com.dayone.app.ui.components.SwitchRow
import com.dayone.app.ui.components.TimePickerDialog
import com.dayone.app.ui.components.WeekdayPicker
import com.dayone.app.ui.components.rememberSharedStorageAction
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectSettingsScreen(
    projectId: Long,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
    viewModel: ProjectSettingsViewModel = viewModel()
) {
    LaunchedEffect(projectId) { viewModel.load(projectId) }
    val project by viewModel.project.collectAsStateWithLifecycle()
    val storage by viewModel.storageLabel.collectAsStateWithLifecycle()
    val exactFrame by viewModel.exactFrame.collectAsStateWithLifecycle()
    val galleryJobs by viewModel.jobs.gallery.collectAsStateWithLifecycle()
    val galleryCopy = galleryJobs[projectId] ?: JobState.Idle
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val withSharedStorage = rememberSharedStorageAction(
        onDenied = { scope.launch { snackbarHostState.showSnackbar("DayOne needs the storage permission to do that") } }
    )

    var showTimePicker by remember { mutableStateOf(false) }
    var showSecondTimePicker by remember { mutableStateOf(false) }
    var showNagUntilPicker by remember { mutableStateOf(false) }
    var showBirthdayPicker by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    val current = project ?: return

    // The name field edits a local draft and saves shortly after typing stops, rather
    // than writing to the database on every keystroke.
    var nameDraft by rememberSaveable(current.id) { mutableStateOf(current.name) }
    LaunchedEffect(nameDraft) {
        delay(400)
        viewModel.rename(nameDraft)
    }
    // Leaving inside those 400ms used to drop the last few letters typed.
    val latestName by rememberUpdatedState(nameDraft)
    DisposableEffect(Unit) { onDispose { viewModel.rename(latestName) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Project settings") },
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
            SectionHeader("Project")
            SettingsCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it },
                        label = { Text("Name") },
                        singleLine = true,
                        isError = nameDraft.isBlank(),
                        supportingText = if (nameDraft.isBlank()) {
                            { Text("A project needs a name") }
                        } else null,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(16.dp))
                    Text("Accent colour", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(10.dp))
                    AccentPicker(
                        selected = current.colorArgb,
                        onSelect = { argb -> viewModel.edit { it.copy(colorArgb = argb) } }
                    )
                }
                SettingRow(
                    title = "Birthday",
                    subtitle = current.birthDateMillis
                        ?.let { Birthdays.toDate(it).format(DateTimeFormatter.ofPattern("d MMMM yyyy")) }
                        ?: "Not set - needed for the age overlay in videos",
                    icon = Icons.Default.Cake,
                    onClick = { showBirthdayPicker = true }
                )
            }

            // ------------------------------------------------------------ schedule
            SectionHeader("Reminders")
            SettingsCard {
                SwitchRow(
                    title = "Daily reminder",
                    subtitle = if (current.reminderEnabled) "On" else "Off",
                    checked = current.reminderEnabled,
                    icon = Icons.Default.Notifications
                ) { value -> viewModel.edit { it.copy(reminderEnabled = value) } }

                SettingRow(
                    title = "Reminder time",
                    subtitle = formatMinute(current.reminderMinuteOfDay),
                    icon = Icons.Default.Alarm,
                    enabled = current.reminderEnabled,
                    onClick = { showTimePicker = true }
                )

                SettingRow(
                    title = "Second reminder",
                    subtitle = current.secondReminderMinuteOfDay?.let { formatMinute(it) }
                        ?: "Off - add a later nudge if mornings don't work",
                    enabled = current.reminderEnabled,
                    onClick = { showSecondTimePicker = true },
                    trailing = {
                        if (current.secondReminderMinuteOfDay != null) {
                            TextButton(onClick = {
                                viewModel.edit { it.copy(secondReminderMinuteOfDay = null) }
                            }) { Text("Clear") }
                        }
                    }
                )

                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text("Days", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        Weekdays.label(current.activeDaysMask) +
                            " - other days never remind you and never break the streak",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    WeekdayPicker(
                        mask = current.activeDaysMask,
                        onMaskChange = { mask ->
                            // Never let every day be switched off - that would silently
                            // disable the project without saying so.
                            if (Weekdays.count(mask) > 0) {
                                viewModel.edit { it.copy(activeDaysMask = mask) }
                            }
                        }
                    )
                }
            }

            SectionHeader("If you haven't taken it yet")
            SettingsCard {
                SwitchRow(
                    title = "Keep reminding me",
                    subtitle = "Repeat until the day's photo is taken",
                    checked = current.nagEnabled,
                    enabled = current.reminderEnabled,
                    icon = Icons.Default.Repeat
                ) { value -> viewModel.edit { it.copy(nagEnabled = value) } }
                ChoiceRow(
                    title = "Repeat every",
                    options = listOf(15, 30, 45, 60, 120, 180),
                    selected = current.nagIntervalMinutes,
                    enabled = current.nagEnabled && current.reminderEnabled,
                    label = { if (it >= 60) "${it / 60}h" else "${it}m" },
                    onSelect = { minutes -> viewModel.edit { it.copy(nagIntervalMinutes = minutes) } }
                )
                SettingRow(
                    title = "Stop reminding at",
                    subtitle = formatMinute(current.nagUntilMinuteOfDay),
                    enabled = current.nagEnabled && current.reminderEnabled,
                    onClick = { showNagUntilPicker = true }
                )
            }

            // ------------------------------------------------------------ framing
            SectionHeader("Framing")
            SettingsCard {
                SwitchRow(
                    title = "Auto-centre on your face",
                    subtitle = "Crops each photo so your face lands in the same place every day",
                    checked = current.autoCropFace
                ) { value -> viewModel.edit { it.copy(autoCropFace = value) } }
                SliderRow(
                    title = "Crop tightness",
                    valueLabel = "${(current.headFraction * 100).toInt()}%",
                    value = current.headFraction,
                    range = 0.25f..0.7f,
                    steps = 8,
                    enabled = current.autoCropFace,
                    onValueChange = { value -> viewModel.preview { it.copy(headFraction = value) } },
                    onValueChangeFinished = { viewModel.commit() }
                )
                Text(
                    "Higher means your head fills more of the frame. The guide oval on the capture screen matches this.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
                SwitchRow(
                    title = "Save exactly what's in the frame",
                    subtitle = "For photos with no face centring. Off keeps the slightly wider crop that older " +
                        "versions saved, so new photos still match your existing ones",
                    checked = exactFrame
                ) { value -> viewModel.setExactFrame(value) }
            }

            // ------------------------------------------------------------ danger
            SectionHeader("Storage")
            SettingsCard {
                SettingRow(title = "Photos on disk", subtitle = storage)
                SettingRow(
                    title = "App folder",
                    subtitle = "DayOne/${current.folderName}"
                )
                SettingRow(
                    title = "Copy this project to your gallery",
                    subtitle = when (val state = galleryCopy) {
                        is JobState.Running -> "Copying ${(state.progress * 100).toInt()}%..."
                        is JobState.Done -> state.summary
                        else -> "Puts its photos in Pictures/${GalleryMigrator.folderFor(current)}, " +
                            "where Gallery and Files can see them"
                    },
                    icon = Icons.Default.PhotoLibrary,
                    enabled = galleryCopy !is JobState.Running,
                    onClick = { withSharedStorage { viewModel.jobs.copyToGallery(current) } },
                    trailing = {
                        if (galleryCopy is JobState.Running) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                )
                SettingRow(
                    title = "Delete this project",
                    subtitle = "Removes every photo in it - this cannot be undone",
                    icon = Icons.Default.Delete,
                    onClick = { showDeleteDialog = true }
                )
            }

            Spacer(Modifier.height(40.dp))
        }
    }

    if (showTimePicker) {
        TimePickerDialog(
            title = "Reminder time",
            initialMinuteOfDay = current.reminderMinuteOfDay,
            onDismiss = { showTimePicker = false },
            onConfirm = { minute ->
                viewModel.edit { it.copy(reminderMinuteOfDay = minute) }
                showTimePicker = false
            }
        )
    }

    if (showSecondTimePicker) {
        TimePickerDialog(
            title = "Second reminder",
            initialMinuteOfDay = current.secondReminderMinuteOfDay ?: 1140,
            onDismiss = { showSecondTimePicker = false },
            onConfirm = { minute ->
                viewModel.edit { it.copy(secondReminderMinuteOfDay = minute) }
                showSecondTimePicker = false
            }
        )
    }

    if (showNagUntilPicker) {
        TimePickerDialog(
            title = "Stop reminding at",
            initialMinuteOfDay = current.nagUntilMinuteOfDay,
            onDismiss = { showNagUntilPicker = false },
            onConfirm = { minute ->
                viewModel.edit { it.copy(nagUntilMinuteOfDay = minute) }
                showNagUntilPicker = false
            }
        )
    }

    if (showBirthdayPicker) {
        BirthdayDialog(
            initialMillis = current.birthDateMillis,
            onDismiss = { showBirthdayPicker = false },
            onClear = {
                viewModel.edit { it.copy(birthDateMillis = null) }
                showBirthdayPicker = false
            },
            onConfirm = { millis ->
                viewModel.edit { it.copy(birthDateMillis = millis) }
                showBirthdayPicker = false
            }
        )
    }

    if (showDeleteDialog) {
        ConfirmDialog(
            title = "Delete \"${current.name}\"?",
            message = "Every photo in this project is deleted from the phone. Export a backup first if you might want them back.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = {
                viewModel.delete()
                onDeleted()
            },
            onDismiss = { showDeleteDialog = false }
        )
    }
}

private fun formatMinute(minuteOfDay: Int): String =
    "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)

class ProjectSettingsViewModel(app: Application) : AndroidViewModel(app) {

    private val dayOne get() = getApplication<DayOneApp>()
    private val repo get() = dayOne.repository
    private val settings get() = dayOne.settingsRepository

    val jobs get() = dayOne.jobs

    private val _project = MutableStateFlow<Project?>(null)
    val project: StateFlow<Project?> = _project.asStateFlow()

    private val _storageLabel = MutableStateFlow("...")
    val storageLabel: StateFlow<String> = _storageLabel.asStateFlow()

    private val _exactFrame = MutableStateFlow(false)
    val exactFrame: StateFlow<Boolean> = _exactFrame.asStateFlow()

    private var loadedProjectId = -1L
    private var deleted = false

    /** One save at a time and in order, so quick edits can't land on disk back to front. */
    private val saving = Mutex()

    fun load(projectId: Long) {
        if (loadedProjectId == projectId) return
        loadedProjectId = projectId
        _exactFrame.value = settings.savesExactFrame(projectId)
        viewModelScope.launch {
            val project = repo.getProject(projectId) ?: return@launch
            _project.value = project
            val bytes = withContext(Dispatchers.IO) { repo.folderSizeBytes(project) }
            _storageLabel.value = "%.1f MB".format(bytes / 1_048_576f)
        }
    }

    /** Changes what's on screen without hitting the database (used while dragging a slider). */
    fun preview(transform: (Project) -> Project) {
        _project.update { it?.let(transform) }
    }

    /** Applies a change on top of whatever is on screen now, and saves it. */
    fun edit(transform: (Project) -> Project) {
        preview(transform)
        commit()
    }

    fun rename(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == _project.value?.name) return
        edit { it.copy(name = trimmed) }
    }

    /** Saves what is on screen and re-arms alarms to match. Outlives the screen on purpose. */
    fun commit() {
        if (deleted) return
        dayOne.appScope.launch {
            saving.withLock {
                val project = _project.value ?: return@withLock
                repo.updateProject(project)
                ReminderScheduler.schedule(dayOne, project)
            }
        }
    }

    fun setExactFrame(exact: Boolean) {
        settings.setSavesExactFrame(loadedProjectId, exact)
        _exactFrame.value = exact
    }

    fun delete() {
        deleted = true
        _project.value?.let { dayOne.deleteProject(it) }
    }
}
