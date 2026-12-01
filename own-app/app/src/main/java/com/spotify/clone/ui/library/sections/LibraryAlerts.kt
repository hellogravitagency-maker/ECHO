package com.spotify.clone.ui.library.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAlert
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonStyle

@Composable
internal fun NewPlaylistAlert(name: String, onNameChange: (String) -> Unit, onDismiss: () -> Unit, onCreate: () -> Unit) {
    EchoAlert(
        onDismiss = onDismiss,
        title = "New Playlist",
        confirmLabel = "Create",
        onConfirm = onCreate,
        confirmEnabled = name.trim().isNotEmpty(),
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = onNameChange,
            label = { Text("Playlist name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun EditPlaylistAlert(
    name: String,
    description: String,
    onNameChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    EchoAlert(
        onDismiss = onDismiss,
        title = "Edit Playlist",
        confirmLabel = "Save",
        onConfirm = onSave,
        confirmEnabled = name.trim().isNotEmpty(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)) {
            OutlinedTextField(
                value = name,
                onValueChange = onNameChange,
                label = { Text("Playlist name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = description,
                onValueChange = onDescriptionChange,
                label = { Text("Description (optional)") },
                maxLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun DeletePlaylistAlert(name: String, onDismiss: () -> Unit, onDelete: () -> Unit) {
    EchoAlert(
        onDismiss = onDismiss,
        title = "Delete Playlist?",
        message = "\"$name\" will be deleted permanently.",
        confirmLabel = "Delete",
        onConfirm = onDelete,
        destructive = true,
    )
}

@Composable
internal fun ImportAlert(
    url: String,
    isImporting: Boolean,
    onUrlChange: (String) -> Unit,
    onPickFile: () -> Unit,
    onDismiss: () -> Unit,
    onImport: () -> Unit,
) {
    EchoAlert(
        onDismiss = { if (!isImporting) onDismiss() },
        title = "Import Playlist",
        message = "Import from a Spotify playlist URL or pick a local CSV / M3U / M3U8 file.",
        confirmLabel = "Import Spotify",
        confirmEnabled = !isImporting && url.isNotBlank(),
        onConfirm = { if (!isImporting && url.isNotBlank()) onImport() },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)) {
            OutlinedTextField(
                value = url,
                onValueChange = onUrlChange,
                label = { Text("Spotify Playlist URL or URI") },
                singleLine = true,
                enabled = !isImporting,
                modifier = Modifier.fillMaxWidth(),
            )
            EchoButton(
                "Pick CSV / M3U / M3U8 File",
                onPickFile,
                style = EchoButtonStyle.Tinted,
                leadingIcon = Icons.Filled.FileOpen,
                enabled = !isImporting,
                modifier = Modifier.fillMaxWidth(),
            )
            if (isImporting) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s3)) {
                    CircularProgressIndicator(Modifier.size(Echo.spacing.space20), strokeWidth = Echo.spacing.space2, color = Echo.colors.textSecondary)
                    Text("Importing playlist...", style = Echo.type.footnote, color = Echo.colors.textSecondary)
                }
            }
        }
    }
}
