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

/** 좋아요한 곡. trackKey = 폴더경로 + 파일이름 */
@Entity(tableName = "liked_tracks")
data class LikedTrackEntity(@PrimaryKey val trackKey: String)

/** 좋아요한 앨범. albumPath = 폴더경로(MediaStore RELATIVE_PATH) */
@Entity(tableName = "liked_albums")
data class LikedAlbumEntity(@PrimaryKey val albumPath: String)

@Dao
interface LikeDao {
    @Query("SELECT trackKey FROM liked_tracks")
    suspend fun allTrackKeys(): List<String>

    @Query("SELECT albumPath FROM liked_albums")
    suspend fun allAlbumKeys(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrack(e: LikedTrackEntity)

    @Query("DELETE FROM liked_tracks WHERE trackKey = :k")
    suspend fun deleteTrack(k: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlbum(e: LikedAlbumEntity)

    @Query("DELETE FROM liked_albums WHERE albumPath = :k")
    suspend fun deleteAlbum(k: String)
}

@Database(
    entities = [LikedTrackEntity::class, LikedAlbumEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AppDb : RoomDatabase() {
    abstract fun likeDao(): LikeDao

    companion object {
        @Volatile
        private var instance: AppDb? = null

        fun get(context: Context): AppDb {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDb::class.java,
                    "mplater.db"
                ).build().also { instance = it }
            }
        }
    }
}
