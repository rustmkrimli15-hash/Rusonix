package dev.rusonix.app

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.rusonix.audio.AudioSettings
import dev.rusonix.audio.EqFrequencies
import dev.rusonix.audio.SpatialPosition
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

enum class Palette(val label: String) {
    RUSONIX("Rusonix"), MATERIAL("Material You"), GLASS("Glass"), AMOLED("AMOLED"), LIGHT("Light"), CUSTOM("Custom"),
}

enum class LibraryOrder(val label: String) { TITLE("Title"), ARTIST("Artist"), ALBUM("Album"), RECENT("Recently added") }
enum class NavigationStyle(val label: String) { MATERIAL("Material"), FLOATING("Floating glass") }
enum class PlayerLayout(val label: String) { ARTWORK("Premium"), COMPACT("Minimal") }

enum class LibraryLayout(val label: String) { LIST("List"), GRID("Grid"), COMPACT("Compact") }

data class Appearance(
    val palette: Palette = Palette.GLASS,
    val layout: LibraryLayout = LibraryLayout.LIST,
    val hue: Float = 270f,
    val opacity: Float = 0.56f,
    val serif: Boolean = false,
    val navigation: NavigationStyle = NavigationStyle.FLOATING,
    val playerLayout: PlayerLayout = PlayerLayout.ARTWORK,
    val miniPrevious: Boolean = false,
    val albumColors: Boolean = true,
    val gradient: Boolean = true,
    val blur: Float = 16f,
    val rounding: Float = 22f,
    val roundArtwork: Boolean = false,
    val motion: Boolean = true,
    val libraryOrder: LibraryOrder = LibraryOrder.TITLE,
    val expertStudio: Boolean = false,
)

data class Preferences(
    val appearance: Appearance = Appearance(),
    val profile: String = "Personal",
    val audio: AudioSettings = AudioSettings(),
)

private val Context.preferencesStore by preferencesDataStore("rusonix_settings")

class SettingsStore(context: Context) {
    private val store = context.applicationContext.preferencesStore
    val settings = store.data.map { storage ->
        val profile = storage[PROFILE] ?: "Personal"
        Preferences(decodeAppearance(storage[APPEARANCE]), profile, decodeAudio(storage[audioKey(profile)]))
    }

    suspend fun profile(profile: String) { store.edit { it[PROFILE] = profile } }

    suspend fun appearance(appearance: Appearance) {
        store.edit { it[APPEARANCE] = encodeAppearance(appearance) }
    }

    suspend fun audio(profile: String, settings: AudioSettings) {
        store.edit { it[audioKey(profile)] = encodeAudio(settings) }
    }

    private companion object {
        val PROFILE = stringPreferencesKey("profile")
        val APPEARANCE = stringPreferencesKey("appearance")
        fun audioKey(profile: String) = stringPreferencesKey("audio_$profile")
    }
}

fun encodeAudio(settings: AudioSettings): String = JSONObject().apply {
    put("bands", JSONArray(settings.bands))
    put("bass", settings.bass)
    put("gain", settings.gain)
    put("speed", settings.speed)
    put("pitch", settings.pitch)
    put("spatial", settings.spatial.enabled)
    put("azimuth", settings.spatial.azimuth)
    put("elevation", settings.spatial.elevation)
    put("distance", settings.spatial.distance)
    put("room", settings.room)
    put("level", settings.level)
    put("protect", settings.protect)
}.toString()

fun decodeAudio(encoded: String?): AudioSettings {
    val json = runCatching { JSONObject(encoded.orEmpty()) }.getOrNull() ?: return AudioSettings()
    val bands = json.optJSONArray("bands")
    return AudioSettings(
        List(EqFrequencies.size) { finite(bands?.optDouble(it, 0.0) ?: 0.0, 0f, -12f..12f) },
        finite(json.optDouble("bass"), 0f, 0f..12f),
        finite(json.optDouble("gain"), 0f, -12f..6f),
        finite(json.optDouble("speed"), 1f, 0.5f..2f),
        finite(json.optDouble("pitch"), 0f, -12f..12f),
        SpatialPosition(
            json.optBoolean("spatial"),
            finite(json.optDouble("azimuth"), 0f, -180f..180f),
            finite(json.optDouble("elevation"), 0f, -40f..90f),
            finite(json.optDouble("distance"), 1f, 0.65f..3f),
        ),
        finite(json.optDouble("room"), 0f, 0f..0.65f),
        json.optBoolean("level"),
        json.optBoolean("protect", true),
    )
}

fun encodeAppearance(appearance: Appearance): String = JSONObject().apply {
    put("version", 2)
    put("palette", appearance.palette.name)
    put("layout", appearance.layout.name)
    put("hue", appearance.hue)
    put("opacity", appearance.opacity)
    put("serif", appearance.serif)
    put("navigation", appearance.navigation.name)
    put("playerLayout", appearance.playerLayout.name)
    put("miniPrevious", appearance.miniPrevious)
    put("albumColors", appearance.albumColors)
    put("gradient", appearance.gradient)
    put("blur", appearance.blur)
    put("rounding", appearance.rounding)
    put("roundArtwork", appearance.roundArtwork)
    put("motion", appearance.motion)
    put("libraryOrder", appearance.libraryOrder.name)
    put("expertStudio", appearance.expertStudio)
}.toString()

fun decodeAppearance(encoded: String?, strict: Boolean = false): Appearance {
    val json = runCatching { JSONObject(encoded.orEmpty()) }.getOrNull()
    if (json == null || json.optInt("version") !in 1..2) {
        if (strict) throw IOException("Choose a Rusonix theme file with version 1 or 2.")
        return Appearance()
    }
    return Appearance(
        Palette.entries.firstOrNull { it.name == json.optString("palette") } ?: Palette.RUSONIX,
        LibraryLayout.entries.firstOrNull { it.name == json.optString("layout") } ?: LibraryLayout.LIST,
        finite(json.optDouble("hue"), 270f, 0f..360f),
        finite(json.optDouble("opacity"), 0.56f, 0.34f..0.9f),
        json.optBoolean("serif"),
        NavigationStyle.entries.firstOrNull { it.name == json.optString("navigation") } ?: NavigationStyle.MATERIAL,
        PlayerLayout.entries.firstOrNull { it.name == json.optString("playerLayout") } ?: PlayerLayout.ARTWORK,
        json.optBoolean("miniPrevious"),
        json.optBoolean("albumColors", true),
        json.optBoolean("gradient", true),
        finite(json.optDouble("blur"), 16f, 0f..44f),
        finite(json.optDouble("rounding"), 22f, 8f..32f),
        json.optBoolean("roundArtwork"),
        json.optBoolean("motion", true),
        LibraryOrder.entries.firstOrNull { it.name == json.optString("libraryOrder") } ?: LibraryOrder.TITLE,
        json.optBoolean("expertStudio"),
    )
}

private fun finite(value: Double, fallback: Float, range: ClosedFloatingPointRange<Float>): Float =
    if (value.isFinite()) value.toFloat().coerceIn(range) else fallback
