package dev.rusonix.app

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import android.net.Uri
import java.io.ByteArrayOutputStream
import javax.net.ssl.HttpsURLConnection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import dev.rusonix.library.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun RusonixTheme(appearance: Appearance, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = if (appearance.palette == Palette.LIGHT) androidx.compose.material3.lightColorScheme(
        primary = Color(0xFF176757), onPrimary = Color.White,
        secondaryContainer = Color(0xFFDCEBE3), onSecondaryContainer = Color(0xFF1D3E31),
        primaryContainer = Color(0xFFC6F1DD), onPrimaryContainer = Color(0xFF10392F),
        background = Color(0xFFF5F8F4), surface = Color(0xFFF5F8F4), surfaceContainer = Color(0xFFE9EFEB),
        surfaceContainerHigh = Color(0xFFDEE8E1), onBackground = Color(0xFF12221D),
        onSurface = Color(0xFF12221D), onSurfaceVariant = Color(0xFF42554C), outlineVariant = Color(0xFFA6BDB0)
    ) else originalColors
    val view = LocalView.current
    SideEffect {
        val window = (context as? Activity)?.window
        if (window != null) {
            val light = colors.background.luminance() > 0.5f
            val systemBars = WindowCompat.getInsetsController(window, view)
            systemBars.isAppearanceLightStatusBars = light
            systemBars.isAppearanceLightNavigationBars = light
        }
    }
    val standard = Typography()
    val defaultFont = standard.copy(
        headlineLarge = standard.headlineLarge.copy(fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-1).sp),
        headlineMedium = standard.headlineMedium.copy(fontSize = 25.sp, lineHeight = 30.sp),
        titleLarge = standard.titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp),
    )
    MaterialTheme(colorScheme = colors, typography = defaultFont, content = content)
}

private val originalColors = darkColorScheme(
    primary = Color(0xFFA0E3C5), onPrimary = Color(0xFF0D382B),
    primaryContainer = Color(0xFF234B40), onPrimaryContainer = Color(0xFFD7F8EA),
    secondary = Color(0xFFBDD8EC), onSecondary = Color(0xFF1C3446),
    secondaryContainer = Color(0xFF314941), onSecondaryContainer = Color(0xFFDDF1E7),
    tertiary = Color(0xFFA9E7E2), background = Color(0xFF101716),
    surface = Color(0xFF151E1C), surfaceContainer = Color(0xFF202D29),
    surfaceContainerHigh = Color(0xFF293A34), surfaceVariant = Color(0xFF34453D),
    onBackground = Color(0xFFF0F8F4), onSurface = Color(0xFFF0F8F4),
    onSurfaceVariant = Color(0xFFB8CCC2), outline = Color(0xFF92A89D),
    outlineVariant = Color(0xFF465A50),
)

@Composable
fun Backdrop(appearance: Appearance, modifier: Modifier = Modifier, album: Color? = null, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val target = album ?: colors.primary
    val animated by animateColorAsState(target, tween(if (appearance.motion) 320 else 0), label = "Album color")
    Box(modifier.background(colors.background)) {
        if (appearance.gradient && appearance.palette != Palette.AMOLED) {
            Canvas(Modifier.fillMaxSize().blur(appearance.blur.dp)) {
                drawRect(Brush.radialGradient(
                    listOf(animated.copy(alpha = if (album != null) 0.36f else if (appearance.palette == Palette.GLASS) .26f else .10f), Color.Transparent),
                    center = Offset(size.width * 0.88f, size.height * 0.12f), radius = size.width * 0.92f,
                ))
                drawRect(Brush.radialGradient(
                    listOf(colors.tertiary.copy(alpha = if (appearance.palette == Palette.GLASS) .22f else .06f), Color.Transparent),
                    center = Offset(size.width * 0.05f, size.height * 0.68f), radius = size.width * 0.98f,
                ))
            }
        }
        content()
    }
}

@Composable
fun panelColor(appearance: Appearance): Color = MaterialTheme.colorScheme.surfaceContainer.let {
    if (appearance.palette == Palette.GLASS) it.copy(alpha = appearance.opacity) else it
}

@Composable
fun Artwork(track: Track?, modifier: Modifier = Modifier, corner: Int = 16, round: Boolean = false) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, track?.id) {
        value = null
        if (track != null) value = withContext(Dispatchers.IO) { artwork(context, track) }
    }
    val theme = MaterialTheme.colorScheme
    val clipped = modifier.clip(if (round) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(corner.dp))
    val ready = bitmap
    if (ready != null) {
        Image(ready.asImageBitmap(), null, clipped, contentScale = ContentScale.Crop)
    } else {
        val hash = track?.id?.hashCode() ?: 0
        val hue = Math.floorMod(hash.toLong() * 137L, 360L).toFloat()
        val first = if (track == null) theme.primaryContainer else Color.hsl(hue, 0.46f, 0.24f)
        val second = if (track == null) theme.surfaceContainerHigh else Color.hsl((hue + 45f) % 360f, 0.5f, 0.13f)
        Canvas(clipped.background(Brush.linearGradient(listOf(first, second)))) {
            val center = Offset(size.width * 0.54f, size.height * 0.48f)
            val radius = size.minDimension * 0.36f
            for (ring in 1..4) {
                drawCircle(Color.White.copy(alpha = 0.12f - ring * 0.014f), radius * (0.67f + ring * 0.14f),
                    center, style = Stroke((size.minDimension * 0.009f).coerceAtLeast(1f)))
            }
            for (index in -3..3) {
                val height = radius * (0.34f + (1 - abs(index) / 4f) * 0.66f) *
                    (0.87f + sin(hash % 7 + index * 2f) * 0.12f)
                val x = center.x + index * radius / 4.6f
                drawLine(Color.White.copy(alpha = 0.74f), Offset(x, center.y - height * 0.5f),
                    Offset(x, center.y + height * 0.5f), (size.minDimension * 0.037f).coerceAtLeast(1f),
                    cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
    }
}

private val artworkCache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
}

private fun artwork(context: Context, track: Track): Bitmap? {
    artworkCache.get(track.id)?.let { return it }
    if (track.source == dev.rusonix.library.TrackSource.ONLINE) {

        val cover = context.getSharedPreferences("catalog", Context.MODE_PRIVATE).getString("cover:${track.id}", null)
        val uri = cover?.let(Uri::parse) ?: youtubeVideoId(track.id)?.let { Uri.parse("https://i.ytimg.com/vi/$it/hqdefault.jpg") }
        return uri?.takeIf { it.scheme == "https" }?.let(::getThumbnail)
    }
    val thumb = track.artwork?.let { uri ->
        if (Build.VERSION.SDK_INT >= 29 && uri.authority == "media") runCatching {
            context.contentResolver.loadThumbnail(uri, android.util.Size(512, 512), null)
        }.getOrNull() else if (uri.authority == "media" && uri != track.uri) runCatching {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull() else null
    }
    val embedded = thumb ?: runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            if (track.uri.scheme == "file") retriever.setDataSource(track.uri.path)
            else retriever.setDataSource(context, track.uri)
            val bytes = retriever.embeddedPicture ?: return@runCatching null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            var sample = 1
            val dimension = maxOf(options.outWidth, options.outHeight)
            while (dimension / sample > 768) sample *= 2
            options.inJustDecodeBounds = false
            options.inSampleSize = sample
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        } finally {
            retriever.release()
        }
    }.getOrNull()
    if (embedded != null) artworkCache.put(track.id, embedded)
    return embedded
}


@Composable
fun albumTint(track: Track?): Color? {
    val context = LocalContext.current
    val color by produceState<Color?>(null, track?.id) {
        value = null
        if (track != null) value = withContext(Dispatchers.IO) {
            runCatching {
                val image = artwork(context, track) ?: return@runCatching null
                val readable = if (image.config == Bitmap.Config.HARDWARE) {
                    image.copy(Bitmap.Config.ARGB_8888, false) ?: return@runCatching null
                } else image
                val pixels = (1..5).flatMap { y ->
                    (1..5).map { x -> Color(readable.getPixel(x * readable.width / 6, y * readable.height / 6)) }
                }
                if (readable !== image) readable.recycle()
                val vivid = pixels.filter { it.luminance() in 0.06f..0.85f }.ifEmpty { pixels }
                Color(vivid.map { it.red }.average().toFloat(), vivid.map { it.green }.average().toFloat(),
                    vivid.map { it.blue }.average().toFloat())
            }.getOrNull()
        }
    }
    return color
}

@Composable
fun DiscoveryArtwork(uri: Uri?, modifier: Modifier = Modifier) {
    val bitmap by produceState<Bitmap?>(null, uri) {
        value = null
        if (uri != null) value = withContext(Dispatchers.IO) { getThumbnail(uri) }
    }
    val clipped = modifier.clip(RoundedCornerShape(11.dp))
    val image = bitmap
    if (image != null) {
        Image(image.asImageBitmap(), null, clipped, contentScale = ContentScale.Crop)
    } else {
        Box(clipped.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MusicNote, null, Modifier.padding(8.dp).size(23.dp))
        }
    }
}

private fun getThumbnail(uri: Uri): Bitmap? {
    val key = uri.toString()
    artworkCache.get(key)?.let { return it }
    return runCatching {
        val connection = java.net.URL(key).openConnection() as HttpsURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        try {
            if (connection.responseCode != 200) return null
            val bytes = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (output.size() + read > 512_000) return null
                    output.write(buffer, 0, read)
                }
                output.toByteArray()
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth !in 1..1024 || bounds.outHeight !in 1..1024) return null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { artworkCache.put(key, it) }
        } finally {
            connection.disconnect()
        }
    }.getOrNull()
}
