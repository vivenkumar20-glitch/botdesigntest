package com.vaultguard.applocker.ui.main.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vaultguard.applocker.core.util.AppIconCache
import com.vaultguard.applocker.domain.model.AppInfo
import com.vaultguard.applocker.domain.model.LockProfile
import com.vaultguard.applocker.domain.model.ProfilePreset
import com.vaultguard.applocker.domain.model.ScheduleWindow
import com.vaultguard.applocker.ui.components.AppIconImage
import com.vaultguard.applocker.ui.components.EmptyStateCard
import com.vaultguard.applocker.ui.main.viewmodel.ProfileItemUi
import com.vaultguard.applocker.ui.main.viewmodel.ProfilesUiState
import java.time.DayOfWeek
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProfilesScreen(
    state: ProfilesUiState,
    iconCache: AppIconCache,
    onToggleProfileActive: (Long, Boolean) -> Unit,
    onCreateProfile: (String, ProfilePreset, Set<String>) -> Unit,
    onUpdateProfileApps: (LockProfile, Set<String>) -> Unit,
    onDeleteProfile: (Long) -> Unit,
    onSaveSchedule: (Long, Long, Int, Int, Int, Int, Set<DayOfWeek>, Boolean) -> Unit,
    onToggleSchedule: (ScheduleWindow, Boolean) -> Unit,
    onDeleteSchedule: (Long) -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingAppsProfile by remember { mutableStateOf<LockProfile?>(null) }
    var addingScheduleProfile by remember { mutableStateOf<LockProfile?>(null) }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text("Lock Profiles", fontWeight = FontWeight.SemiBold) },
                subtitle = { Text("Group apps with manual or scheduled rules") },
                scrollBehavior = scrollBehavior
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreateDialog = true },
                icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                text = { Text("New profile") }
            )
        }
    ) { innerPadding ->
        if (state.profiles.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp)
            ) {
                EmptyStateCard(
                    icon = Icons.Rounded.Group,
                    title = "No profiles yet",
                    description = "Create Work, Sleep, Guest, or custom profiles to switch groups of locked apps automatically."
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding()),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(state.profiles, key = { it.profile.id }) { item ->
                    ProfileCard(
                        item = item,
                        onToggleManual = { active -> onToggleProfileActive(item.profile.id, active) },
                        onManageApps = { editingAppsProfile = item.profile },
                        onAddSchedule = { addingScheduleProfile = item.profile },
                        onDeleteProfile = { onDeleteProfile(item.profile.id) },
                        onToggleSchedule = onToggleSchedule,
                        onDeleteSchedule = onDeleteSchedule
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateProfileDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name, preset ->
                onCreateProfile(name, preset, emptySet())
                showCreateDialog = false
            }
        )
    }

    editingAppsProfile?.let { profile ->
        ProfileAppsPickerDialog(
            profile = profile,
            allApps = state.availableApps,
            iconCache = iconCache,
            onDismiss = { editingAppsProfile = null },
            onSave = { selected ->
                onUpdateProfileApps(profile, selected)
                editingAppsProfile = null
            }
        )
    }

    addingScheduleProfile?.let { profile ->
        AddScheduleDialog(
            profile = profile,
            onDismiss = { addingScheduleProfile = null },
            onSave = { sh, sm, eh, em, days ->
                onSaveSchedule(0L, profile.id, sh, sm, eh, em, days, true)
                addingScheduleProfile = null
            }
        )
    }
}

@Composable
private fun ProfileCard(
    item: ProfileItemUi,
    onToggleManual: (Boolean) -> Unit,
    onManageApps: () -> Unit,
    onAddSchedule: () -> Unit,
    onDeleteProfile: () -> Unit,
    onToggleSchedule: (ScheduleWindow, Boolean) -> Unit,
    onDeleteSchedule: (Long) -> Unit
) {
    val profile = item.profile
    val icon = when (profile.preset) {
        ProfilePreset.WORK -> Icons.Rounded.Work
        ProfilePreset.SLEEP -> Icons.Rounded.Bedtime
        ProfilePreset.GUEST -> Icons.Rounded.Group
        ProfilePreset.CUSTOM -> Icons.Rounded.Apps
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (item.isCurrentlyEffective) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (item.isCurrentlyEffective) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (item.isCurrentlyEffective) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = profile.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = buildString {
                            append("${profile.appPackages.size} apps")
                            if (item.isCurrentlyEffective) append(" • Active now")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (item.isCurrentlyEffective) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Switch(
                    checked = profile.isManuallyActive,
                    onCheckedChange = onToggleManual
                )
            }

            if (profile.schedules.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                profile.schedules.forEach { schedule ->
                    val timeRange = String.format(
                        Locale.US,
                        "%02d:%02d – %02d:%02d",
                        schedule.startHour,
                        schedule.startMinute,
                        schedule.endHour,
                        schedule.endMinute
                    )
                    val daysText = schedule.daysOfWeek
                        .sortedBy { it.value }
                        .joinToString(" ") { it.name.take(3).lowercase().replaceFirstChar(Char::uppercase) }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = timeRange, style = MaterialTheme.typography.labelLarge)
                            Text(
                                text = daysText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = schedule.isEnabled,
                            onCheckedChange = { onToggleSchedule(schedule, it) }
                        )
                        IconButton(onClick = { onDeleteSchedule(schedule.id) }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete schedule"
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onManageApps,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Apps (${profile.appPackages.size})")
                }
                OutlinedButton(
                    onClick = onAddSchedule,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Add schedule")
                }
                if (profile.preset == ProfilePreset.CUSTOM) {
                    IconButton(onClick = onDeleteProfile) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete profile",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateProfileDialog(
    onDismiss: () -> Unit,
    onCreate: (String, ProfilePreset) -> Unit
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Lock Profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Group apps for a specific context such as Focus, Study, or Kids.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Profile name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(name, ProfilePreset.CUSTOM) },
                enabled = name.isNotBlank()
            ) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ProfileAppsPickerDialog(
    profile: LockProfile,
    allApps: List<AppInfo>,
    iconCache: AppIconCache,
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit
) {
    val selected = remember(profile.id) {
        mutableStateListOf<String>().apply { addAll(profile.appPackages) }
    }
    var search by remember { mutableStateOf("") }
    val filtered = remember(allApps, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) allApps else allApps.filter {
            it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Apps in ${profile.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Filter apps") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                ) {
                    items(filtered, key = { it.packageName }) { app ->
                        val checked = app.packageName in selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (checked) selected.remove(app.packageName)
                                    else selected.add(app.packageName)
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AppIconImage(app.packageName, iconCache, size = 34.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = app.label,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { nowChecked ->
                                    if (nowChecked) {
                                        if (app.packageName !in selected) selected.add(app.packageName)
                                    } else {
                                        selected.remove(app.packageName)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(selected.toSet()) }) { Text("Save (${selected.size})") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddScheduleDialog(
    profile: LockProfile,
    onDismiss: () -> Unit,
    onSave: (Int, Int, Int, Int, Set<DayOfWeek>) -> Unit
) {
    var startHour by remember { mutableIntStateOf(9) }
    var startMinute by remember { mutableIntStateOf(0) }
    var endHour by remember { mutableIntStateOf(17) }
    var endMinute by remember { mutableIntStateOf(0) }
    val selectedDays = remember {
        mutableStateListOf(
            DayOfWeek.MONDAY,
            DayOfWeek.TUESDAY,
            DayOfWeek.WEDNESDAY,
            DayOfWeek.THURSDAY,
            DayOfWeek.FRIDAY
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Schedule for ${profile.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TimeStepperRow(
                    label = "Start",
                    hour = startHour,
                    minute = startMinute,
                    onChange = { h, m -> startHour = h; startMinute = m }
                )
                TimeStepperRow(
                    label = "End",
                    hour = endHour,
                    minute = endMinute,
                    onChange = { h, m -> endHour = h; endMinute = m }
                )
                Text("Repeat days", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DayOfWeek.entries.forEach { day ->
                        val active = day in selectedDays
                        FilterChip(
                            selected = active,
                            onClick = {
                                if (active) selectedDays.remove(day) else selectedDays.add(day)
                            },
                            label = {
                                Text(day.name.take(3).lowercase().replaceFirstChar(Char::uppercase))
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(startHour, startMinute, endHour, endMinute, selectedDays.toSet()) },
                enabled = selectedDays.isNotEmpty()
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun TimeStepperRow(
    label: String,
    hour: Int,
    minute: Int,
    onChange: (Int, Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MaterialTheme.typography.titleSmall)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(onClick = { onChange((hour + 23) % 24, minute) }) { Text("−1h") }
            Text(
                text = String.format(Locale.US, "%02d:%02d", hour, minute),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            OutlinedButton(onClick = { onChange((hour + 1) % 24, minute) }) { Text("+1h") }
            OutlinedButton(onClick = { onChange(hour, (minute + 15) % 60) }) { Text("+15m") }
        }
    }
}
