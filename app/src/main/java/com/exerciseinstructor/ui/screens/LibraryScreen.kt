package com.exerciseinstructor.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.exerciseinstructor.data.BodyRegion
import com.exerciseinstructor.data.Equipment
import com.exerciseinstructor.data.ExerciseCategory
import com.exerciseinstructor.data.ResolvedExercise
import com.exerciseinstructor.media.ExerciseVideoPanel
import java.io.File

@Composable
fun LibraryScreen(
    catalog: List<ResolvedExercise>,
    onToggleFavorite: (String) -> Unit,
    onToggleHidden: (String) -> Unit,
    onSaveYouTube: (exerciseId: String, rawInput: String, startSeconds: Int?) -> Unit,
    onImportLocalClip: (exerciseId: String, uri: Uri) -> Unit,
    onClearLocalClip: (exerciseId: String) -> Unit,
    onStartSingleExercise: (exerciseId: String) -> Unit,
    onAddCustomExercise: (
        name: String,
        equipment: Equipment,
        category: ExerciseCategory,
        targetRegions: List<BodyRegion>,
        durationSeconds: Int,
        isUnilateral: Boolean,
        requiresFloor: Boolean,
        setupNote: String,
        cues: List<String>,
        youtubeInput: String
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedEquipment by remember { mutableStateOf<Equipment?>(null) }
    var showHidden by remember { mutableStateOf(false) }
    var inspectedExerciseId by remember { mutableStateOf<String?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }

    val filtered = remember(catalog, searchQuery, selectedEquipment, showHidden) {
        catalog.filter { item ->
            val hiddenOk = showHidden || !item.isHidden
            val eqOk = selectedEquipment == null || item.exercise.equipment == selectedEquipment
            val q = searchQuery.trim().lowercase()
            val queryOk = q.isEmpty() ||
                item.exercise.name.lowercase().contains(q) ||
                item.exercise.equipment.displayName.lowercase().contains(q) ||
                item.exercise.targetRegions.any { it.displayName.lowercase().contains(q) }
            hiddenOk && eqOk && queryOk
        }.sortedWith(compareByDescending<ResolvedExercise> { it.isFavorite }.thenBy { it.exercise.name })
    }

    Scaffold(
        modifier = modifier,
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "Add custom exercise")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search puolapuut, foam roller, hips...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedEquipment == null,
                    onClick = { selectedEquipment = null },
                    label = { Text("All (${catalog.count { showHidden || !it.isHidden }})") }
                )
                Equipment.entries.forEach { eq ->
                    FilterChip(
                        selected = selectedEquipment == eq,
                        onClick = {
                            selectedEquipment = if (selectedEquipment == eq) null else eq
                        },
                        label = { Text(eq.shortLabel) }
                    )
                }
                FilterChip(
                    selected = showHidden,
                    onClick = { showHidden = !showHidden },
                    label = { Text("Show Hidden") }
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 84.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.exercise.id }) { item ->
                    ExerciseLibraryCard(
                        item = item,
                        onClick = { inspectedExerciseId = item.exercise.id },
                        onToggleFavorite = { onToggleFavorite(item.exercise.id) }
                    )
                }
            }
        }
    }

    val inspected = inspectedExerciseId?.let { id -> catalog.firstOrNull { it.exercise.id == id } }
    if (inspected != null) {
        ExerciseMediaDetailDialog(
            resolved = inspected,
            onDismiss = { inspectedExerciseId = null },
            onToggleFavorite = { onToggleFavorite(inspected.exercise.id) },
            onToggleHidden = { onToggleHidden(inspected.exercise.id) },
            onSaveYouTube = { raw, start -> onSaveYouTube(inspected.exercise.id, raw, start) },
            onImportLocalClip = { uri -> onImportLocalClip(inspected.exercise.id, uri) },
            onClearLocalClip = { onClearLocalClip(inspected.exercise.id) },
            onStartNow = {
                inspectedExerciseId = null
                onStartSingleExercise(inspected.exercise.id)
            }
        )
    }

    if (showAddDialog) {
        AddCustomExerciseDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { name, eq, cat, regions, duration, unilateral, floor, setup, cues, yt ->
                onAddCustomExercise(name, eq, cat, regions, duration, unilateral, floor, setup, cues, yt)
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun ExerciseLibraryCard(
    item: ResolvedExercise,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.exercise.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "${item.exercise.equipment.displayName} • ${item.exercise.category.displayName} • ${item.exercise.durationSeconds}s",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val mediaBadge = when {
                        item.effectiveLocalVideoPath != null -> "Local Clip"
                        !item.effectiveYoutubeId.isNullOrBlank() -> "YouTube Embedded"
                        else -> "Cues + YouTube Search"
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = mediaBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                    if (item.isHidden) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Text(
                                text = "Hidden",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (item.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Favorite",
                    tint = if (item.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun ExerciseMediaDetailDialog(
    resolved: ResolvedExercise,
    onDismiss: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleHidden: () -> Unit,
    onSaveYouTube: (rawInput: String, startSeconds: Int?) -> Unit,
    onImportLocalClip: (Uri) -> Unit,
    onClearLocalClip: () -> Unit,
    onStartNow: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var youtubeText by remember(resolved.exercise.id, resolved.effectiveYoutubeId) {
        mutableStateOf(resolved.effectiveYoutubeId.orEmpty())
    }
    var startSecText by remember(resolved.exercise.id, resolved.effectiveYoutubeStartSeconds) {
        mutableStateOf(
            if (resolved.effectiveYoutubeStartSeconds > 0) resolved.effectiveYoutubeStartSeconds.toString() else ""
        )
    }

    var pendingCaptureUri by remember { mutableStateOf<Uri?>(null) }

    val pickVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onImportLocalClip(uri)
    }

    val captureVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo()
    ) { success ->
        val captured = pendingCaptureUri
        if (success && captured != null) {
            onImportLocalClip(captured)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = resolved.exercise.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ExerciseVideoPanel(resolved = resolved)

                Text(
                    text = resolved.exercise.setupNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                resolved.exercise.cues.forEach { cue ->
                    Text(text = "• $cue", style = MaterialTheme.typography.bodySmall)
                }

                // Quick Favorite / Hide row
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (resolved.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (resolved.isFavorite) "Favorited" else "Favorite")
                    }
                    OutlinedButton(
                        onClick = onToggleHidden,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (resolved.isHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (resolved.isHidden) "Unhide" else "Hide")
                    }
                }

                // Custom YouTube Embed Editor
                Text(
                    text = "Embed YouTube Demo",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = youtubeText,
                    onValueChange = { youtubeText = it },
                    label = { Text("YouTube URL or Video ID") },
                    placeholder = { Text("https://youtu.be/... or Shorts link") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = startSecText,
                        onValueChange = { startSecText = it.filter(Char::isDigit) },
                        label = { Text("Start (sec)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            onSaveYouTube(youtubeText, startSecText.toIntOrNull())
                        }
                    ) {
                        Text("Save URL")
                    }
                }

                // Local Offline Clip Recorder / Picker
                Text(
                    text = "Offline Local Clip (Overrides YouTube)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val captureDir = File(context.cacheDir, "captures").apply { mkdirs() }
                            val tempFile = File(captureDir, "clip_${System.currentTimeMillis()}.mp4")
                            val uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                tempFile
                            )
                            pendingCaptureUri = uri
                            captureVideoLauncher.launch(uri)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.VideoCall, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Record")
                    }
                    OutlinedButton(
                        onClick = {
                            pickVideoLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.VideoFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Pick Clip")
                    }
                }
                if (resolved.effectiveLocalVideoPath != null) {
                    TextButton(onClick = onClearLocalClip) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Remove Local Clip")
                    }
                }
            }
        },
        confirmButton = {
            if (onStartNow != null) {
                Button(onClick = onStartNow) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Do Now")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("Done") }
            }
        },
        dismissButton = {
            if (onStartNow != null) {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddCustomExerciseDialog(
    onDismiss: () -> Unit,
    onAdd: (
        name: String,
        equipment: Equipment,
        category: ExerciseCategory,
        targetRegions: List<BodyRegion>,
        durationSeconds: Int,
        isUnilateral: Boolean,
        requiresFloor: Boolean,
        setupNote: String,
        cues: List<String>,
        youtubeInput: String
    ) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var equipment by remember { mutableStateOf(Equipment.STALL_BARS) }
    var category by remember { mutableStateOf(ExerciseCategory.MOBILITY) }
    var selectedRegions by remember { mutableStateOf(setOf(BodyRegion.SHOULDERS_THORACIC)) }
    var durationText by remember { mutableStateOf("90") }
    var isUnilateral by remember { mutableStateOf(false) }
    var requiresFloor by remember { mutableStateOf(false) }
    var setupNote by remember { mutableStateOf("") }
    var cuesText by remember { mutableStateOf("") }
    var youtubeInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Custom Exercise", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Exercise Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Equipment", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Equipment.entries.forEach { eq ->
                        FilterChip(
                            selected = equipment == eq,
                            onClick = { equipment = eq },
                            label = { Text(eq.shortLabel) }
                        )
                    }
                }

                Text("Category", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ExerciseCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.displayName) }
                        )
                    }
                }

                Text("Target Areas", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BodyRegion.entries.forEach { region ->
                        FilterChip(
                            selected = region in selectedRegions,
                            onClick = {
                                selectedRegions = if (region in selectedRegions) {
                                    selectedRegions - region
                                } else {
                                    selectedRegions + region
                                }
                            },
                            label = { Text(region.displayName) }
                        )
                    }
                }

                OutlinedTextField(
                    value = durationText,
                    onValueChange = { durationText = it.filter(Char::isDigit) },
                    label = { Text("Duration (seconds)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isUnilateral, onCheckedChange = { isUnilateral = it })
                    Text("Left & Right sides (halfway chime)", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = requiresFloor, onCheckedChange = { requiresFloor = it })
                    Text("Requires floor / mat", style = MaterialTheme.typography.bodySmall)
                }

                OutlinedTextField(
                    value = setupNote,
                    onValueChange = { setupNote = it },
                    label = { Text("Setup Note") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cuesText,
                    onValueChange = { cuesText = it },
                    label = { Text("Form Cues (one per line)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = youtubeInput,
                    onValueChange = { youtubeInput = it },
                    label = { Text("YouTube URL (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = name.trim().isNotEmpty(),
                onClick = {
                    onAdd(
                        name,
                        equipment,
                        category,
                        selectedRegions.toList(),
                        durationText.toIntOrNull() ?: 90,
                        isUnilateral,
                        requiresFloor,
                        setupNote,
                        cuesText.lines(),
                        youtubeInput
                    )
                }
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
