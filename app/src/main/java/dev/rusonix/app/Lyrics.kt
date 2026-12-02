package dev.rusonix.app

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

class LocalLyrics(private val context: Context) {
    private fun storage(trackId: String): AtomicFile {
        val name = MessageDigest.getInstance("SHA-256").digest(trackId.toByteArray())
            .joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
        val directory = File(context.filesDir, "lyrics").apply { mkdirs() }
        return AtomicFile(File(directory, "$name.txt"))
    }

    suspend fun read(trackId: String): String? = withContext(Dispatchers.IO) {
        runCatching { storage(trackId).readFully().decodeToString() }.getOrNull()
    }

    suspend fun import(trackId: String, uri: Uri) = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openInputStream(uri) ?: error("Could not open the lyrics file.")
        val limit = 128_000
        val payload = ByteArray(limit + 1)
        var length = 0
        stream.use { input ->
            while (length < payload.size) {
                val read = input.read(payload, length, payload.size - length)
                if (read < 0) break
                length += read
            }
        }
        require(length in 1..limit) { "Choose a lyrics file smaller than 128 KB." }
        val text = payload.decodeToString(0, length, throwOnInvalidSequence = true)
            .lineSequence().map { it.replace(lrcStamp, "").trimEnd() }.joinToString("\n").trim()
        require(text.isNotBlank() && '\u0000' !in text) { "Choose a UTF-8 lyrics file." }
        val destination = storage(trackId)
        val output = destination.startWrite()
        try {
            output.write(text.toByteArray())
            destination.finishWrite(output)
        } catch (failure: Exception) {
            destination.failWrite(output)
            throw failure
        }
    }

    private companion object {
        val lrcStamp = Regex("""\[(?:\d{1,3}:\d{2}(?:[.:]\d{1,3})?|[a-zA-Z]{2,8}:[^]]*)]""")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsDialog(item: QueueItem, revision: Int, choose: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var lyrics by remember(item.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(item.id, revision) { lyrics = LocalLyrics(context).read(item.id) }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
            Text(item.artist, style = MaterialTheme.typography.labelLarge)
            Text(item.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Lyrics", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = choose) { Text("Choose file") }
                TextButton(onClick = close) { Text("Close") }
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
                Text(lyrics ?: "Choose a local TXT or LRC lyrics file.", style = if (lyrics == null)
                    MaterialTheme.typography.bodyLarge else MaterialTheme.typography.headlineMedium,
                    fontWeight = if (lyrics == null) FontWeight.Normal else FontWeight.Bold)
            }
        }
    }
}
