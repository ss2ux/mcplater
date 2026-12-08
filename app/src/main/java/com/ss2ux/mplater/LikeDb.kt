package com.ss2ux.mplater

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

/** 좋아요한 곡. trackKey = 폴더경로 + 파일이름 */
@Entity(tableName = "liked_tracks")
data class LikedTrackEntity(
    @PrimaryKey val trackKey: String,
    @ColumnInfo(defaultValue = "0") val likedAt: Long = 0L   // 좋아요 누른 시각(ms)
)

/** 좋아요한 앨범. albumPath = 폴더경로(MediaStore RELATIVE_PATH) */
@Entity(tableName = "liked_albums")
data class LikedAlbumEntity(
    @PrimaryKey val albumPath: String,
    @ColumnInfo(defaultValue = "0") val likedAt: Long = 0L   // 좋아요 누른 시각(ms)
)

@Dao
interface LikeDao {
    @Query("SELECT trackKey FROM liked_tracks")
    suspend fun allTrackKeys(): List<String>

    @Query("SELECT albumPath FROM liked_albums")
    suspend fun allAlbumKeys(): List<String>

    @Query("SELECT * FROM liked_tracks")
    suspend fun allTracks(): List<LikedTrackEntity>

    @Query("SELECT * FROM liked_albums")
    suspend fun allAlbums(): List<LikedAlbumEntity>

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
    version = 2,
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
                ).addMigrations(MIGRATION_1_2).build().also { instance = it }
            }
        }
    }
}

/**
 * v1 -> v2: 좋아요 시각(likedAt) 열 추가.
 * 이미 있던 좋아요는 날짜를 알 수 없으므로, 기존에 눌렀던 순서(rowid)를 작은 값으로 넣어 둔다
 * (실제 시각보다 훨씬 작아서 새로 누른 것보다 항상 오래된 것으로 취급됨)
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE liked_tracks ADD COLUMN likedAt INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE liked_albums ADD COLUMN likedAt INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE liked_tracks SET likedAt = rowid")
        db.execSQL("UPDATE liked_albums SET likedAt = rowid")
    }
}
