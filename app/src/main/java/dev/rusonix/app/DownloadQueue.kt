package dev.rusonix.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.rusonix.library.AudioHttp
import dev.rusonix.library.DirectAudio
import dev.rusonix.library.LibraryDatabase
import dev.rusonix.library.LocalLibrary
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.map

data class Transfer(
    val key: String, val title: String, val state: WorkInfo.State,
    val received: Long, val total: Long?, val error: String?, val paused: Boolean,
)

class DownloadQueue(private val context: Context) {
    private val manager = WorkManager.getInstance(context)
    private val requests = context.getSharedPreferences("download_requests", Context.MODE_PRIVATE)

    val transfers = manager.getWorkInfosByTagFlow(WORK_TAG).map { records ->
        records.mapNotNull { work ->
            val key = work.tags.field("source") ?: return@mapNotNull null
            val whenQueued = work.tags.field("time")?.toLongOrNull() ?: 0L
            whenQueued to Transfer(
                key, work.tags.field("title") ?: "Audio file", work.state,
                work.progress.getLong("bytes", 0), work.progress.getLong("total", -1).takeIf { it > 0 },
                work.outputData.getString("error"), requests.getBoolean("$key:paused", false),
            )
        }.sortedByDescending { it.first }.map { it.second }.distinctBy { it.key }
    }

    fun enqueue(address: String) {
        val uri = AudioHttp.url(address)
        val normalized = AudioHttp.canonicalSource(address)
        require(normalized.length <= 3000) { "The audio link is too long." }
        val key = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray())
            .joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
        val label = context.getSharedPreferences("catalog", Context.MODE_PRIVATE).getString("title:$normalized", null)
        val name = (label ?: android.net.Uri.parse(normalized).lastPathSegment.orEmpty())
            .filterNot(Char::isISOControl).take(90).ifBlank { uri.host }
        requests.edit().putString(key, normalized).remove("$key:paused").apply()
        val task = OneTimeWorkRequestBuilder<OfflineWorker>()
            .addTag(WORK_TAG).addTag("source:$key").addTag("title:$name")
            .addTag("time:${System.currentTimeMillis()}")
            .setInputData(workDataOf("url" to normalized, "title" to name, "key" to key))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        manager.enqueueUniqueWork(key, ExistingWorkPolicy.KEEP, task)
    }

    fun pause(key: String) {
        requests.edit().putBoolean("$key:paused", true).apply()
        manager.cancelUniqueWork(key)
    }

    suspend fun cancel(key: String) {
        requests.edit().remove("$key:paused").apply()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { manager.cancelUniqueWork(key).result.get() }
        DirectAudio(LocalLibrary(context), LibraryDatabase.dao(context)).discard(key)
    }

    fun retry(key: String) {
        requests.getString(key, null)?.let(::enqueue)
    }
}

private fun Set<String>.field(name: String): String? =
    firstOrNull { it.startsWith("$name:") }?.substringAfter(':')

private const val WORK_TAG = "rusonix-audio-transfer"

class OfflineWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val url = inputData.getString("url") ?: return Result.failure()
        val title = inputData.getString("title") ?: "Audio file"
        val key = inputData.getString("key") ?: return Result.failure()
        return try {
            setForeground(foreground(title, 0, null))
            val library = LocalLibrary(applicationContext)
            val catalog = applicationContext.getSharedPreferences("catalog", Context.MODE_PRIVATE)
            val tags = catalog.getString("title:$url", null)?.let {
                dev.rusonix.library.DownloadTags(it, catalog.getString("artist:$url", null),
                    catalog.getString("album:$url", null), catalog.getString("cover:$url", null))
            }
            val cached = DirectAudio(library, LibraryDatabase.dao(applicationContext)).download(url, key, tags) { received, total ->
                setProgressAsync(workDataOf("bytes" to received, "total" to (total ?: -1)))
                setForegroundAsync(foreground(title, received, total))
            }
            catalog.getString("credit:$url", null)?.let { credit ->
                val titleFromCatalog = catalog.getString("title:$url", null)
                if (!titleFromCatalog.isNullOrBlank()) {
                    LibraryDatabase.dao(applicationContext).save(cached.copy(title = titleFromCatalog,
                        artist = cached.artist.ifBlank { catalog.getString("artist:$url", null).orEmpty() }))
                }
                catalog.edit().putString("credit:${cached.uri}", credit).apply()
            }
            applicationContext.getSharedPreferences("download_requests", Context.MODE_PRIVATE)
                .edit().remove(key).remove("$key:paused").apply()
            val missing = tags?.cover != null && run {
                val reader = android.media.MediaMetadataRetriever()
                try {
                    reader.setDataSource(android.net.Uri.parse(cached.uri).path)
                    reader.embeddedPicture == null
                } catch (_: RuntimeException) { true }
                finally { reader.release() }
            }
            val status = if (missing) "Downloaded · cover unavailable" else "Downloaded"
            val manager = applicationContext.getSystemService(NotificationManager::class.java)
            if (androidx.core.app.NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()) {
                val done = NotificationCompat.Builder(applicationContext, "offline_audio")
                    .setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle(title)
                    .setContentText(status).setAutoCancel(true).build()
                try { manager.notify("completed", key.hashCode(), done) } catch (_: SecurityException) { }
            }
            Result.success(workDataOf("error" to status))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: IOException) {
            if (runAttemptCount < 2) Result.retry() else failed("The audio host could not finish the transfer.")
        } catch (failure: IllegalStateException) {
            failed(failure.message?.takeIf { it.length < 150 && !it.contains("://") } ?: "Could not save this audio file.")
        } catch (failure: IllegalArgumentException) {
            failed(failure.message ?: "Choose a supported direct audio file.")
        } catch (_: Exception) {
            failed("Could not save this audio file.")
        }
    }

    private fun failed(message: String) = Result.failure(workDataOf("error" to message))

    private fun foreground(title: String, received: Long, total: Long?): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("offline_audio", "Offline downloads", NotificationManager.IMPORTANCE_LOW))
        val percent = if (total != null && total > 0) (received * 100L / total).toInt().coerceIn(0, 100) else 0
        val notification = NotificationCompat.Builder(applicationContext, "offline_audio")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText("Saving offline audio")
            .setProgress(100, percent, total == null).setOnlyAlertOnce(true).setOngoing(true)
            .build()
        val notificationId = id.hashCode() and Int.MAX_VALUE
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(notificationId, notification)
    }
}
