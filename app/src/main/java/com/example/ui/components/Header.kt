package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.AccentBlueContainer
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusErrorContainer
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCard
import com.example.ui.theme.StudioCardElevated
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun StudioHeader(
    projectName: String,
    isWorkspace: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onBackToImport: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onOpenProjects: () -> Unit,
    onSaveProject: () -> Unit,
    onNewProject: () -> Unit
) {
    Surface(
        color = StudioSurface,
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    if (isWorkspace) {
                        IconButton(
                            onClick = onBackToImport,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("back_to_import_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back to Import",
                                tint = TextPrimary
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(AccentBlueContainer)
                                .border(1.dp, AccentBlue.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MovieCreation,
                                contentDescription = "AutoEditor V2 Logo",
                                tint = AccentBlue,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isWorkspace) projectName else "AutoEditor V2",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isWorkspace) "Local Studio Workspace" else "On-device • Nothing uploaded",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (isWorkspace) {
                        IconButton(
                            onClick = onUndo,
                            enabled = canUndo,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("undo_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Undo,
                                contentDescription = "Undo",
                                tint = if (canUndo) TextPrimary else TextMuted
                            )
                        }
                        IconButton(
                            onClick = onRedo,
                            enabled = canRedo,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("redo_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Redo,
                                contentDescription = "Redo",
                                tint = if (canRedo) TextPrimary else TextMuted
                            )
                        }
                    }

                    IconButton(
                        onClick = onSaveProject,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("save_project_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Save,
                            contentDescription = "Save Project Locally",
                            tint = AccentBlue
                        )
                    }

                    IconButton(
                        onClick = onOpenProjects,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("open_projects_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = "Saved Projects",
                            tint = TextPrimary
                        )
                    }

                    IconButton(
                        onClick = onNewProject,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("new_project_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "New Project",
                            tint = TextSecondary
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(StudioBorder)
            )
        }
    }
}

@Composable
fun FeedbackBanners(
    errorBanner: String?,
    statusBanner: String?,
    lowMemoryWarning: String?,
    onDismissError: () -> Unit,
    onDismissStatus: () -> Unit,
    onDismissMemory: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (lowMemoryWarning != null) {
            BannerCard(
                message = lowMemoryWarning,
                accent = StatusWarning,
                bg = Color(0xFF2B200B),
                onDismiss = onDismissMemory
            )
        }
        if (errorBanner != null) {
            BannerCard(
                message = errorBanner,
                accent = StatusError,
                bg = StatusErrorContainer,
                onDismiss = onDismissError
            )
        }
        if (statusBanner != null) {
            BannerCard(
                message = statusBanner,
                accent = StatusSuccess,
                bg = Color(0xFF102A1C),
                onDismiss = onDismissStatus
            )
        }
    }
}

@Composable
private fun BannerCard(
    message: String,
    accent: Color,
    bg: Color,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = TextPrimary,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = "Dismiss notification",
            tint = TextSecondary,
            modifier = Modifier
                .size(20.dp)
                .clickable(onClick = onDismiss)
        )
    }
}

@Composable
fun WaveformCanvas(
    peaks: List<Float>,
    barColor: Color,
    playedFraction: Float = 0f,
    playedColor: Color = AccentBlue,
    modifier: Modifier = Modifier
) {
    val safePeaks = if (peaks.isEmpty()) List(48) { 0.25f } else peaks
    Canvas(modifier = modifier) {
        val count = safePeaks.size
        if (count == 0) return@Canvas
        val barWidth = (size.width / (count * 1.45f)).coerceAtLeast(2f)
        val step = size.width / count.toFloat()
        val midY = size.height / 2f

        safePeaks.forEachIndexed { index, amp ->
            val clamped = amp.coerceIn(0.08f, 1f)
            val barHeight = (size.height * 0.86f * clamped).coerceAtLeast(4f)
            val x = index * step + (step - barWidth) / 2f
            val y = midY - barHeight / 2f
            val frac = index.toFloat() / count.toFloat()
            val color = if (playedFraction > 0f && frac <= playedFraction) playedColor else barColor
            drawRoundRect(
                color = color,
                topLeft = Offset(x, y),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

@Composable
fun SectionPillBadge(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.4f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
    }
}
