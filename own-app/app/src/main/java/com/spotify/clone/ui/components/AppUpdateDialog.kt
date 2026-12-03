package com.spotify.clone.ui.components

import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.EchoSheetDetent
import com.spotify.clone.core.designsystem.tabular
import com.spotify.clone.core.legal.GravitLegalCatalog
import com.spotify.clone.core.update.AppUpdateManager
import com.spotify.clone.core.update.UpdateInfo
import kotlinx.coroutines.launch
import java.util.Locale

private val ProgressHeight = 4.dp

/** OTA update sheet: release notes, one download progress bar, and a resilient error fallback. */
@Composable
fun AppUpdateDialog(
    update: UpdateInfo,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val c = Echo.colors
    val scope = rememberCoroutineScope()

    var isDownloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    // Bumped when a dismissal is refused (mandatory or downloading) so the sheet re-opens.
    var refused by remember { mutableIntStateOf(0) }

    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(EchoMotion.Fade),
        label = "ota_progress"
    )

    val sizeLabel = remember(update.apkSize) {
        if (update.apkSize > 0L) String.format(Locale.US, "%.1f MB", update.apkSize / (1024.0 * 1024.0)) else null
    }

    fun startUpdateDownload() {
        if (!AppUpdateManager.canRequestPackageInstalls(context)) {
            Toast.makeText(context, "Allow echo to install app updates", Toast.LENGTH_LONG).show()
            AppUpdateManager.openInstallPermissionSettings(context)
            return
        }
        downloadError = null
        isDownloading = true
        progress = 0.04f
        scope.launch {
            val apkFile = AppUpdateManager.downloadApk(
                context = context,
                downloadUrl = update.downloadUrl,
                expectedSha256 = update.sha256
            ) { p -> progress = p }
            if (apkFile != null && apkFile.exists() && apkFile.length() > 1_000_000L) {
                runCatching { com.spotify.clone.core.data.backup.BackupRepository(context).saveRollingSnapshot() }
                isDownloading = false
                onDismiss()
                AppUpdateManager.installApk(context, apkFile)
            } else {
                isDownloading = false
                downloadError = "Couldn't finish download. Check connection or download directly."
            }
        }
    }

    key(refused) {
        EchoSheet(
            onDismiss = { if (!isDownloading && !update.isMandatory) onDismiss() else refused++ },
            title = update.releaseTitle.ifBlank { "Update Available" },
            detents = setOf(EchoSheetDetent.Large),
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)) {
                Text(
                    listOfNotNull("Version ${update.versionName}", sizeLabel).joinToString(" · "),
                    style = Echo.type.subhead.tabular(),
                    color = c.textSecondary,
                )

                Text("What's new", style = Echo.type.headline, color = c.textPrimary)
                Text(update.releaseNotes, style = Echo.type.callout, color = c.textSecondary)

                if (isDownloading) {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier.fillMaxWidth().height(ProgressHeight).clip(Echo.shapes.pill),
                        color = c.accent,
                        trackColor = c.fill,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            if (animatedProgress >= 0.99f) "Preparing installer…" else "Downloading update…",
                            style = Echo.type.footnote,
                            color = c.textSecondary,
                        )
                        Text("${(animatedProgress * 100).toInt()}%", style = Echo.type.footnote.tabular(), color = c.textSecondary)
                    }
                }

                if (downloadError != null && !isDownloading) {
                    Text(downloadError.orEmpty(), style = Echo.type.footnote, color = c.danger)
                }

                EchoButton(
                    text = when {
                        isDownloading -> "Downloading…"
                        downloadError != null -> "Retry Update"
                        else -> "Update"
                    },
                    onClick = { startUpdateDownload() },
                    leadingIcon = Icons.Outlined.SystemUpdate,
                    enabled = !isDownloading,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!isDownloading && downloadError != null) {
                    EchoButton(
                        "Download in Browser",
                        { AppUpdateManager.openBrowserDownload(context, update.downloadUrl) },
                        style = EchoButtonStyle.Tinted,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else if (!isDownloading && !update.isMandatory) {
                    EchoButton("Not now", onDismiss, style = EchoButtonStyle.Plain, modifier = Modifier.fillMaxWidth())
                }

                Text(
                    "Published by ${GravitLegalCatalog.OWNER_NAME} · ${GravitLegalCatalog.COPYRIGHT_NOTICE}",
                    style = Echo.type.caption1,
                    color = c.textTertiary,
                )
            }
        }
    }
}
