package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.SavedProjectSummary
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.StatusError
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCardElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.utils.TimeFormatter
import com.example.viewmodel.EditorUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProjectManagerPanel(
    uiState: EditorUiState,
    savedProjects: List<SavedProjectSummary>,
    onRenameProject: (String) -> Unit,
    onSaveProject: () -> Unit,
    onNewProject: () -> Unit,
    onLoadProject: (String) -> Unit,
    onDeleteProject: (String) -> Unit
) {
    val dateFmt = SimpleDateFormat("MMM d, HH:mm", Locale.US)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(StudioCardElevated)
                .border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Current Project", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            OutlinedTextField(
                value = uiState.project.name,
                onValueChange = onRenameProject,
                label = { Text("Project Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = "Duration: ${TimeFormatter.formatTimestamp(uiState.project.totalTimelineDurationMs, true)} • ${uiState.project.storyboardAssets.size} asset(s) • ${uiState.project.timelineClips.size} timeline clip(s)",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            uiState.lastSavedAtMs?.let { savedAt ->
                Text(
                    text = "Autosaved locally at ${dateFmt.format(Date(savedAt))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentBlue
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onSaveProject,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save Now")
                }
                OutlinedButton(
                    onClick = onNewProject,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("New Project")
                }
            }
        }

        Text(
            text = "Saved Local Projects (${savedProjects.size})",
            style = MaterialTheme.typography.titleSmall,
            color = TextPrimary
        )

        if (savedProjects.isEmpty()) {
            Text(
                text = "No saved projects yet. Your edits autosave locally into Room SQLite storage.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        } else {
            savedProjects.forEach { summary ->
                val isCurrent = summary.id == uiState.project.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(StudioCardElevated)
                        .border(1.dp, if (isCurrent) AccentBlue else StudioBorder, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = summary.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${TimeFormatter.formatTimestamp(summary.durationMs)} • ${summary.clipCount} clips • ${dateFmt.format(Date(summary.updatedAtMs))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    OutlinedButton(onClick = { onLoadProject(summary.id) }) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Load")
                    }
                    IconButton(onClick = { onDeleteProject(summary.id) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete Project", tint = StatusError)
                    }
                }
            }
        }
    }
}
