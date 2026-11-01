package com.ss2ux.mplater

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

/** 플레이리스트 하나 */
@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: Long,
    val name: String,
    val createdAt: Long
)

/** 플레이리스트에 담긴 항목. kind: 0 = 곡, 1 = 앨범(폴더). itemKey: 곡 = 폴더경로+파일이름, 앨범 = 폴더경로 */
@Entity(tableName = "playlist_items", primaryKeys = ["playlistId", "kind", "itemKey"])
data class PlaylistItemEntity(
    val playlistId: Long,
    val kind: Int,
    val itemKey: String,
    val addedAt: Long
)

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists")
    suspend fun allPlaylists(): List<PlaylistEntity>

    @Query("SELECT * FROM playlist_items")
    suspend fun allItems(): List<PlaylistItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(e: PlaylistEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItem(e: PlaylistItemEntity)

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Query("DELETE FROM playlist_items WHERE playlistId = :id")
    suspend fun deleteItemsOf(id: Long)

    @Query("DELETE FROM playlist_items WHERE playlistId = :id AND kind = :kind AND itemKey = :key")
    suspend fun deleteItem(id: Long, kind: Int, key: String)
}

@Database(
    entities = [PlaylistEntity::class, PlaylistItemEntity::class],
    version = 1,
    exportSchema = false
)
abstract class PlaylistDb : RoomDatabase() {
    abstract fun dao(): PlaylistDao

    companion object {
        @Volatile
        private var instance: PlaylistDb? = null

        fun get(context: Context): PlaylistDb {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PlaylistDb::class.java,
                    "playlists.db"
                ).build().also { instance = it }
            }
        }
    }
}
