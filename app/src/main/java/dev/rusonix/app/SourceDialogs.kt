package dev.rusonix.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.work.WorkInfo
import java.util.Locale

@UnstableApi
@Composable
fun DownloadDialog(model: RusonixModel, initialUrl: String, dismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var notifications by androidx.compose.runtime.remember {
        mutableStateOf(androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled())
    }
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted -> notifications = granted }
    val tasks by model.transfers.collectAsStateWithLifecycle()
    var url by rememberSaveable(initialUrl) { mutableStateOf(initialUrl) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = dismiss, title = { Text("Downloads") },
        text = {
            Column(
                Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Save an authorized HTTPS audio file. Completed downloads appear in Library → Offline.")
                if (android.os.Build.VERSION.SDK_INT >= 33 && !notifications) TextButton(
                    onClick = { permission.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
                ) { Text("Enable download notifications") }
                OutlinedTextField(url, { url = it.take(3000); error = null }, Modifier.fillMaxWidth(),
                    label = { Text("Audio file URL") }, singleLine = true, isError = error != null,
                    supportingText = error?.let { message -> { Text(message) } })
                for (task in tasks) {
                    HorizontalDivider()
                    Text(task.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    when (task.state) {
                        WorkInfo.State.RUNNING -> {
                            val total = task.total
                            if (total == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                            else LinearProgressIndicator({ (task.received.toFloat() / total).coerceIn(0f, 1f) },
                                Modifier.fillMaxWidth())
                            Text(String.format(Locale.getDefault(), "%.1f MB received", task.received / 1_000_000.0))
                        }
                        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> Text("Queued")
                        WorkInfo.State.SUCCEEDED -> Text(task.error ?: "Completed")
                        WorkInfo.State.CANCELLED -> Text(if (task.paused) "Paused" else "Cancelled")
                        WorkInfo.State.FAILED -> Text(task.error ?: "Could not save this audio file.",
                            color = MaterialTheme.colorScheme.error)
                    }
                    when (task.state) {
                        WorkInfo.State.CANCELLED, WorkInfo.State.FAILED -> Row {
                            TextButton(onClick = { model.retryDownload(task.key) }) { Text(if (task.paused) "Resume" else "Retry") }
                        }
                        WorkInfo.State.BLOCKED, WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING -> Row {
                            TextButton(onClick = { model.pauseDownload(task.key) }) { Text("Pause") }
                            TextButton(onClick = { model.cancelDownload(task.key) }) { Text("Cancel transfer") }
                        }
                        WorkInfo.State.SUCCEEDED -> Unit
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = url.isNotBlank(), onClick = {
                error = model.startDownload(url)
                if (error == null) {
                    url = ""
                }
            }) { Text("Start download") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Close") } },
    )
}

@UnstableApi
@Composable
fun DirectLinkDialog(model: RusonixModel, dismiss: () -> Unit) {
    var url by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    fun submit(play: Boolean) {
        error = model.addDirectTrack(url, title, play)
        if (error == null) dismiss()
    }
    AlertDialog(
        onDismissRequest = dismiss, title = { Text("Play an audio link") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Use an authorized direct HTTPS audio URL. Your link is saved in the Online library.")
                OutlinedTextField(url, { url = it.take(3000); error = null }, label = { Text("Audio file URL") },
                    singleLine = true, isError = error != null, supportingText = error?.let { message -> { Text(message) } })
                OutlinedTextField(title, { title = it.take(100) }, label = { Text("Display title") }, singleLine = true)
                TextButton(onClick = dismiss) { Text("Cancel") }
            }
        },
        confirmButton = { TextButton(enabled = url.isNotBlank(), onClick = { submit(true) }) { Text("Play now") } },
        dismissButton = { TextButton(enabled = url.isNotBlank(), onClick = { submit(false) }) { Text("Add to queue") } },
    )
}
