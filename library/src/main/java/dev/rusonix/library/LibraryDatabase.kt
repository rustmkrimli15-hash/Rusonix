package dev.rusonix.library

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(primaryKeys = ["uri"])
data class SavedTrack(
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val mime: String,
    val offlineFile: String?,
    @ColumnInfo(defaultValue = "0") val addedAt: Long = System.currentTimeMillis(),
)

@Entity(primaryKeys = ["profile", "uri"])
data class Favorite(val profile: String, val uri: String, @ColumnInfo(defaultValue = "0") val likedAt: Long = System.currentTimeMillis())

@Entity(primaryKeys = ["source"], indices = [Index("uri")], foreignKeys = [
    ForeignKey(entity = SavedTrack::class, parentColumns = ["uri"], childColumns = ["uri"], onDelete = ForeignKey.CASCADE)
])
data class OfflineSource(val source: String, val uri: String)

@Entity(primaryKeys = ["uri"])
data class TrackTags(val uri: String, val title: String, val artist: String, val album: String)

@Entity(primaryKeys = ["name"])
data class ListenerProfile(val name: String)

@Entity(primaryKeys = ["name", "profile"])
data class DspPreset(val name: String, val profile: String, val settings: String)

@Entity(primaryKeys = ["id"], indices = [Index(value = ["profile", "name"], unique = true)])
data class Playlist(val id: String, val profile: String, val name: String)

@Entity(
    primaryKeys = ["playlistId", "uri"],
    foreignKeys = [ForeignKey(
        entity = Playlist::class,
        parentColumns = ["id"],
        childColumns = ["playlistId"],
        onDelete = ForeignKey.CASCADE,
    )],
)
data class PlaylistEntry(val playlistId: String, val uri: String, val addedAt: Long)

@Entity(primaryKeys = ["profile", "uri"])
data class TrackListening(
    val profile: String,
    val uri: String,
    val playStarts: Long,
    val listeningMs: Long,
    val lastPlayed: Long,
    val title: String,
    val artist: String,
)

@Dao
abstract class LibraryDao {
    @Query("SELECT * FROM SavedTrack ORDER BY title COLLATE NOCASE")
    abstract fun saved(): Flow<List<SavedTrack>>

    @Upsert abstract suspend fun save(track: SavedTrack)

    @Query("DELETE FROM SavedTrack WHERE uri = :uri")
    abstract suspend fun forget(uri: String)

    @Query("SELECT * FROM OfflineSource")
    abstract fun sources(): Flow<List<OfflineSource>>

    @Query("SELECT SavedTrack.* FROM SavedTrack JOIN OfflineSource USING(uri) WHERE source = :source")
    abstract suspend fun offline(source: String): SavedTrack?

    @Upsert abstract suspend fun mapSource(mapping: OfflineSource)

    @androidx.room.Transaction
    open suspend fun saveDownload(saved: SavedTrack, source: String) {
        save(saved)
        mapSource(OfflineSource(source, saved.uri))
    }

    @Query("SELECT EXISTS(SELECT 1 FROM Favorite WHERE uri = :uri AND profile = :profile)")
    abstract suspend fun isLiked(profile: String, uri: String): Boolean

    @androidx.room.Transaction
    open suspend fun toggleLike(profile: String, uri: String, online: SavedTrack?) {
        if (isLiked(profile, uri)) removeFavorite(profile, uri)
        else {
            if (online != null) save(online)
            saveFavorite(Favorite(profile, uri))
        }
    }

    @Query("SELECT * FROM Favorite ORDER BY likedAt DESC, uri")
    abstract fun favorites(): Flow<List<Favorite>>

    @Upsert abstract suspend fun saveFavorite(favorite: Favorite)

    @Query("DELETE FROM Favorite WHERE profile = :profile AND uri = :uri")
    abstract suspend fun removeFavorite(profile: String, uri: String)

    @Query("SELECT * FROM TrackTags")
    abstract fun tags(): Flow<List<TrackTags>>

    @Upsert abstract suspend fun saveTags(tags: TrackTags)

    @Query("SELECT * FROM ListenerProfile ORDER BY name COLLATE NOCASE")
    abstract fun profiles(): Flow<List<ListenerProfile>>

    @Upsert abstract suspend fun saveProfile(profile: ListenerProfile)

    @Query("SELECT * FROM DspPreset ORDER BY name COLLATE NOCASE")
    abstract fun presets(): Flow<List<DspPreset>>

    @Upsert abstract suspend fun savePreset(preset: DspPreset)

    @Query("DELETE FROM DspPreset WHERE profile = :profile AND name = :name")
    abstract suspend fun deletePreset(profile: String, name: String)

    @Query("SELECT * FROM Playlist ORDER BY name COLLATE NOCASE")
    abstract fun playlists(): Flow<List<Playlist>>

    @Insert abstract suspend fun createPlaylist(playlist: Playlist)

    @Query("DELETE FROM Playlist WHERE id = :id")
    abstract suspend fun deletePlaylist(id: String)

    @Query("SELECT * FROM PlaylistEntry ORDER BY addedAt, uri")
    abstract fun playlistEntries(): Flow<List<PlaylistEntry>>

    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    abstract suspend fun add(entry: PlaylistEntry)

    @Query("DELETE FROM PlaylistEntry WHERE playlistId = :playlistId AND uri = :uri")
    abstract suspend fun remove(playlistId: String, uri: String)

    @Query("SELECT * FROM TrackListening ORDER BY listeningMs DESC")
    abstract fun listening(): Flow<List<TrackListening>>

    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    abstract suspend fun insertListening(record: TrackListening): Long

    @Query(
        """
        UPDATE TrackListening SET playStarts = playStarts + :starts,
            listeningMs = listeningMs + :timeMs, lastPlayed = :timestamp, title = :title, artist = :artist
        WHERE profile = :profile AND uri = :uri
        """
    )
    abstract suspend fun updateListening(
        profile: String, uri: String, starts: Long, timeMs: Long, timestamp: Long, title: String, artist: String,
    )

    @androidx.room.Transaction
    open suspend fun record(record: TrackListening) {
        if (insertListening(record) == -1L) {
            updateListening(
                record.profile, record.uri, record.playStarts, record.listeningMs,
                record.lastPlayed, record.title, record.artist,
            )
        }
    }
}

@Database(
    entities = [
        SavedTrack::class, TrackTags::class, ListenerProfile::class, DspPreset::class,
        Playlist::class, PlaylistEntry::class, TrackListening::class, Favorite::class, OfflineSource::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao

    companion object {
        @Volatile private var instance: LibraryDatabase? = null

        fun dao(context: Context): LibraryDao = get(context).dao()

        private fun get(context: Context): LibraryDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                LibraryDatabase::class.java,
                "rusonix.db",
            ).addMigrations(object : androidx.room.migration.Migration(1, 2) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE SavedTrack ADD COLUMN addedAt INTEGER NOT NULL DEFAULT 0")
                    db.execSQL("CREATE TABLE IF NOT EXISTS Favorite (profile TEXT NOT NULL, uri TEXT NOT NULL, PRIMARY KEY(profile, uri))")
                }
            }, object : androidx.room.migration.Migration(2, 3) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE Favorite ADD COLUMN likedAt INTEGER NOT NULL DEFAULT 0")
                    db.execSQL("CREATE TABLE OfflineSource (source TEXT NOT NULL, uri TEXT NOT NULL, PRIMARY KEY(source), FOREIGN KEY(uri) REFERENCES SavedTrack(uri) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    db.execSQL("CREATE INDEX index_OfflineSource_uri ON OfflineSource(uri)")
                }
            }).build().also { instance = it }
        }
    }
}
