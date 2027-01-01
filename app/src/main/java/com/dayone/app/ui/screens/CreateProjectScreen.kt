package com.dayone.app.ui.screens

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dayone.app.DayOneApp
import com.dayone.app.data.AppSettings
import com.dayone.app.data.Birthdays
import com.dayone.app.data.db.Project
import com.dayone.app.data.db.Weekdays
import com.dayone.app.notify.ReminderScheduler
import com.dayone.app.ui.components.AccentPalette
import com.dayone.app.ui.components.AccentPicker
import com.dayone.app.ui.components.BirthdayDialog
import com.dayone.app.ui.components.SectionHeader
import com.dayone.app.ui.components.SettingRow
import com.dayone.app.ui.components.SettingsCard
import com.dayone.app.ui.components.TimePickerDialog
import com.dayone.app.ui.components.WeekdayPicker
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateProjectScreen(
    onDone: () -> Unit,
    onCancel: () -> Unit,
    viewModel: CreateProjectViewModel = viewModel()
) {
    val defaults by viewModel.settings.collectAsStateWithLifecycle()

    var name by rememberSaveable { mutableStateOf("") }
    var color by rememberSaveable { mutableIntStateOf(AccentPalette.first().first) }
    var reminderMinute by rememberSaveable { mutableIntStateOf(defaults.defaultReminderMinuteOfDay) }
    var daysMask by rememberSaveable {
        mutableIntStateOf(defaults.defaultActiveDaysMask.takeIf { Weekdays.count(it) > 0 } ?: Weekdays.ALL)
    }
    var birthDateMillis by rememberSaveable { mutableStateOf<Long?>(null) }
    var showTimePicker by remember { mutableStateOf(false) }
    var showBirthdayPicker by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("New instance") },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name (e.g. Me, Group photo, Mum)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            SectionHeader("Accent colour")
            AccentPicker(selected = color, onSelect = { color = it })

            SectionHeader("Schedule")
            SettingsCard {
                SettingRow(
                    title = "Reminder time",
                    subtitle = "%02d:%02d".format(reminderMinute / 60, reminderMinute % 60),
                    icon = Icons.Default.Alarm,
                    onClick = { showTimePicker = true }
                )
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text("Which days?", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        Weekdays.label(daysMask),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    WeekdayPicker(
                        mask = daysMask,
                        onMaskChange = { if (Weekdays.count(it) > 0) daysMask = it }
                    )
                }
                SettingRow(
                    title = "Birthday (optional)",
                    subtitle = birthDateMillis
                        ?.let { Birthdays.toDate(it).format(DateTimeFormatter.ofPattern("d MMMM yyyy")) }
                        ?: "Lets videos show an age counter",
                    icon = Icons.Default.Cake,
                    onClick = { showBirthdayPicker = true }
                )
            }

            Spacer(Modifier.height(28.dp))

            Button(
                onClick = {
                    if (creating) return@Button
                    creating = true
                    viewModel.create(
                        name = name.trim().ifBlank { "Untitled" },
                        colorArgb = color,
                        reminderMinuteOfDay = reminderMinute,
                        activeDaysMask = daysMask,
                        birthDateMillis = birthDateMillis,
                        onCreated = onDone
                    )
                },
                enabled = name.isNotBlank() && !creating,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) { Text("Create") }

            Spacer(Modifier.height(32.dp))
        }
    }

    if (showTimePicker) {
        TimePickerDialog(
            title = "Reminder time",
            initialMinuteOfDay = reminderMinute,
            onDismiss = { showTimePicker = false },
            onConfirm = { minute ->
                reminderMinute = minute
                showTimePicker = false
            }
        )
    }

    if (showBirthdayPicker) {
        BirthdayDialog(
            initialMillis = birthDateMillis,
            onDismiss = { showBirthdayPicker = false },
            onClear = {
                birthDateMillis = null
                showBirthdayPicker = false
            },
            onConfirm = { millis ->
                birthDateMillis = millis
                showBirthdayPicker = false
            }
        )
    }
}

class CreateProjectViewModel(app: Application) : AndroidViewModel(app) {

    private val repo get() = getApplication<DayOneApp>().repository
    private val settingsRepo get() = getApplication<DayOneApp>().settingsRepository

    val settings: StateFlow<AppSettings> get() = settingsRepo.settings

    fun create(
        name: String,
        colorArgb: Int,
        reminderMinuteOfDay: Int,
        activeDaysMask: Int,
        birthDateMillis: Long?,
        onCreated: () -> Unit
    ) {
        viewModelScope.launch {
            val defaults = settingsRepo.current
            val project: Project = repo.createProject(
                name = name,
                birthDateMillis = birthDateMillis,
                reminderMinuteOfDay = reminderMinuteOfDay,
                colorArgb = colorArgb,
                activeDaysMask = activeDaysMask,
                nagIntervalMinutes = defaults.defaultNagIntervalMinutes,
                nagUntilMinuteOfDay = defaults.defaultNagUntilMinuteOfDay
            )
            // Nothing to stay consistent with yet, so a new project saves what the frame shows.
            settingsRepo.setSavesExactFrame(project.id, true)
            withContext(Dispatchers.IO) { ReminderScheduler.schedule(getApplication(), project) }
            onCreated()
        }
    }
}
