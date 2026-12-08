package com.exerciseinstructor.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.exerciseinstructor.data.Equipment
import com.exerciseinstructor.data.WorkdaySettings
import com.exerciseinstructor.domain.formatLiftingDayShort
import com.exerciseinstructor.ui.AppUiState
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: AppUiState,
    canScheduleExactAlarms: Boolean,
    onUpdateSettings: ((WorkdaySettings) -> WorkdaySettings) -> Unit,
    onAddLiftingSession: (Int, Int, Int, Int, Int, String) -> Unit,
    onRemoveLiftingSession: (String) -> Unit,
    onRefreshCalendars: () -> Unit,
    onSendTestNotification: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings = uiState.userState.settings
    var showAddSessionDialog by remember { mutableStateOf(false) }

    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onRefreshCalendars()
        if (granted) {
            onUpdateSettings { it.copy(calendarCheckEnabled = true) }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        onSendTestNotification()
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Notifications & Quick Test
        item {
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Workday Break Reminders",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = uiState.nextBreakFormatted?.let { "Next: $it" } ?: "Currently paused",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Switch(
                            checked = settings.notificationsEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateSettings { it.copy(notificationsEnabled = enabled) }
                            }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    onSendTestNotification()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.NotificationsActive,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Send Test Notification")
                        }
                    }

                    if (!canScheduleExactAlarms && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        TextButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                                    )
                                }
                            }
                        ) {
                            Text("Grant exact alarm access for on-time breaks")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Timer audio chimes", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = settings.soundEnabled,
                            onCheckedChange = { on -> onUpdateSettings { it.copy(soundEnabled = on) } }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Vibration / haptic cues", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = settings.vibrationEnabled,
                            onCheckedChange = { on -> onUpdateSettings { it.copy(vibrationEnabled = on) } }
                        )
                    }
                }
            }
        }

        // 2. Workday Window & Cadence
        item {
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Workday Schedule",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    Text("Active Workdays", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..7).forEach { dow ->
                            val label = DayOfWeek.of(dow).getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
                            FilterChip(
                                selected = dow in settings.workDays,
                                onClick = {
                                    onUpdateSettings { s ->
                                        val next = if (dow in s.workDays) s.workDays - dow else s.workDays + dow
                                        s.copy(workDays = next)
                                    }
                                },
                                label = { Text(label) }
                            )
                        }
                    }

                    // Work hours quick adjusters
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Start: %02d:%02d".format(settings.startHour, settings.startMinute))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = {
                                onUpdateSettings { s ->
                                    val total = (s.startHour * 60 + s.startMinute - 30).coerceAtLeast(5 * 60)
                                    s.copy(startHour = total / 60, startMinute = total % 60)
                                }
                            }) { Text("-30m") }
                            OutlinedButton(onClick = {
                                onUpdateSettings { s ->
                                    val total = (s.startHour * 60 + s.startMinute + 30).coerceAtMost(12 * 60)
                                    s.copy(startHour = total / 60, startMinute = total % 60)
                                }
                            }) { Text("+30m") }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("End: %02d:%02d".format(settings.endHour, settings.endMinute))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = {
                                onUpdateSettings { s ->
                                    val total = (s.endHour * 60 + s.endMinute - 30).coerceAtLeast(12 * 60)
                                    s.copy(endHour = total / 60, endMinute = total % 60)
                                }
                            }) { Text("-30m") }
                            OutlinedButton(onClick = {
                                onUpdateSettings { s ->
                                    val total = (s.endHour * 60 + s.endMinute + 30).coerceAtMost(21 * 60)
                                    s.copy(endHour = total / 60, endMinute = total % 60)
                                }
                            }) { Text("+30m") }
                        }
                    }

                    Text("Break Interval", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(45, 60, 75, 90, 120).forEach { mins ->
                            FilterChip(
                                selected = settings.intervalMinutes == mins,
                                onClick = { onUpdateSettings { it.copy(intervalMinutes = mins) } },
                                label = { Text("${mins}m") }
                            )
                        }
                    }

                    Text("Daily Break Goal", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(2, 3, 4, 5, 6).forEach { goal ->
                            FilterChip(
                                selected = settings.dailyBreakGoal == goal,
                                onClick = { onUpdateSettings { it.copy(dailyBreakGoal = goal) } },
                                label = { Text("$goal / day") }
                            )
                        }
                    }
                }
            }
        }

        // 3. Local Android Calendar Meeting Check
        item {
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.CalendarMonth, contentDescription = null)
                            Column {
                                Text(
                                    text = "Calendar Meeting Check",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Auto-delay reminders during synced work meetings (local-only, never uploaded).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = settings.calendarCheckEnabled && uiState.hasCalendarPermission,
                            onCheckedChange = { wantEnable ->
                                if (wantEnable && !uiState.hasCalendarPermission) {
                                    calendarPermissionLauncher.launch(Manifest.permission.READ_CALENDAR)
                                } else {
                                    onUpdateSettings { it.copy(calendarCheckEnabled = wantEnable) }
                                }
                            }
                        )
                    }

                    if (settings.calendarCheckEnabled && uiState.hasCalendarPermission) {
                        if (uiState.deviceCalendars.isEmpty()) {
                            Text(
                                text = "No visible calendars found on this device yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            HorizontalDivider()
                            Text(
                                text = "Select calendars to check (leave all unchecked to check all):",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            uiState.deviceCalendars.forEach { cal ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = cal.id in settings.selectedCalendarIds,
                                        onCheckedChange = { checked ->
                                            onUpdateSettings { s ->
                                                val next = if (checked) {
                                                    s.selectedCalendarIds + cal.id
                                                } else {
                                                    s.selectedCalendarIds - cal.id
                                                }
                                                s.copy(selectedCalendarIds = next)
                                            }
                                        }
                                    )
                                    Column {
                                        Text(cal.displayName, style = MaterialTheme.typography.bodyMedium)
                                        if (cal.accountName.isNotBlank()) {
                                            Text(
                                                cal.accountName,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Olympic Weightlifting Weekly Schedule
        item {
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Olympic Weightlifting Schedule",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Drives Pre-Lifting & Post-Lifting Recovery days automatically.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { showAddSessionDialog = true }) {
                            Icon(Icons.Default.Add, contentDescription = "Add lifting session")
                        }
                    }

                    settings.liftingSchedule.sortedBy { it.dayOfWeek }.forEach { session ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = formatLiftingDayShort(session),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = session.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onRemoveLiftingSession(session.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove session")
                            }
                        }
                    }

                    HorizontalDivider()
                    Text(
                        text = "Planned for Iteration 2: Google Sheets sync to parse your Finnish training logs (e.g. Tempaus / Rinnalleveto % peaks) directly into recovery priorities.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 5. Home Equipment Toggles
        item {
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "My Home Equipment",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Only exercises matching your enabled equipment will be planned for breaks.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Equipment.entries.forEach { eq ->
                            FilterChip(
                                selected = eq in settings.enabledEquipment,
                                onClick = {
                                    onUpdateSettings { s ->
                                        val next = if (eq in s.enabledEquipment) {
                                            s.enabledEquipment - eq
                                        } else {
                                            s.enabledEquipment + eq
                                        }
                                        s.copy(enabledEquipment = next)
                                    }
                                },
                                label = { Text(eq.displayName) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddSessionDialog) {
        AddLiftingSessionDialog(
            onDismiss = { showAddSessionDialog = false },
            onAdd = { dow, sh, sm, eh, em, label ->
                onAddLiftingSession(dow, sh, sm, eh, em, label)
                showAddSessionDialog = false
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddLiftingSessionDialog(
    onDismiss: () -> Unit,
    onAdd: (dayOfWeek: Int, startHour: Int, startMinute: Int, endHour: Int, endMinute: Int, label: String) -> Unit
) {
    var selectedDay by remember { mutableIntStateOf(1) }
    var startHourText by remember { mutableStateOf("18") }
    var endHourText by remember { mutableStateOf("20") }
    var label by remember { mutableStateOf("Olympic Weightlifting") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Lifting Session", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..7).forEach { dow ->
                        FilterChip(
                            selected = selectedDay == dow,
                            onClick = { selectedDay = dow },
                            label = {
                                Text(DayOfWeek.of(dow).getDisplayName(TextStyle.SHORT, Locale.ENGLISH))
                            }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startHourText,
                        onValueChange = { startHourText = it.filter(Char::isDigit).take(2) },
                        label = { Text("Start Hr (0-23)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endHourText,
                        onValueChange = { endHourText = it.filter(Char::isDigit).take(2) },
                        label = { Text("End Hr (0-23)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val sh = (startHourText.toIntOrNull() ?: 18).coerceIn(0, 23)
                    val eh = (endHourText.toIntOrNull() ?: (sh + 2)).coerceIn(0, 23)
                    onAdd(selectedDay, sh, 0, eh, 0, label)
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
