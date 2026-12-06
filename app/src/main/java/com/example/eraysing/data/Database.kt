package com.example.eraysing.data

import android.content.Context
import androidx.room.*

/**
 * 곡 인덱스 한 행. 기본키는 파일 경로다 — 같은 곡번호의 파일이 여러 개이거나
 * 파일명 파싱에 실패한 파일(곡번호 없음, 주로 미분류)도 담아야 하기 때문.
 * 곡번호는 인덱스 컬럼으로 조회한다.
 */
@Entity(
    tableName = "songs",
    indices = [Index("songNo"), Index("title"), Index("singer"), Index("titleCho"), Index("singerCho"), Index("category")]
)
data class Song(
    @PrimaryKey val path: String,
    val songNo: Int?,
    val title: String,
    val singer: String,
    /** Categories.* */
    val category: String,
    /** 최상위 폴더명 (예: "ㄱ", "영문") */
    val folder: String,
    val titleCho: String,
    val singerCho: String,
    val hasLyrics: Boolean,
    val modified: Long,
    val size: Long
)

/**
 * 예약 목록 한 항목 (앱을 닫아도 유지). 파일 선택기로 추가한 곡은 앱 내부 저장소에 복사본을 두고
 * (isTempCopy = true) 재생을 시작하거나 목록에서 지울 때 복사본을 삭제한다.
 */
@Entity(tableName = "reservations")
data class QueueRow(
    @PrimaryKey val id: Long,
    val position: Int,
    val path: String,
    val songNo: Int?,
    val title: String,
    val singer: String,
    val isTempCopy: Boolean
)

/** 저장된 플레이리스트 */
@Entity(tableName = "playlists")
data class PlaylistRow(
    @PrimaryKey val id: Long,
    val name: String,
    val createdAt: Long
)

/**
 * 플레이리스트 항목. isFileCopy = true 면 파일 선택기로 추가했던 곡으로,
 * path 는 플레이리스트 전용 영구 복사본이다 (불러올 때 다시 임시 복사본을 만들어 쓴다).
 */
@Entity(tableName = "playlist_items", indices = [Index("playlistId")])
data class PlaylistItemRow(
    @PrimaryKey val id: Long,
    val playlistId: Long,
    val position: Int,
    val path: String,
    val songNo: Int?,
    val title: String,
    val singer: String,
    val isFileCopy: Boolean
)

data class PlaylistSummary(val id: Long, val name: String, val createdAt: Long, val cnt: Int)

data class FileState(val path: String, val modified: Long, val size: Long, val title: String = "")

/** 가사 변경 로그 */
@Entity(tableName = "lyrics_log", indices = [Index("songNo"), Index("changedAt")])
data class LyricsLogRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val songNo: Int,
    val title: String,
    val action: String,      // "추가" | "수정" | "삭제"
    val changedAt: Long      // System.currentTimeMillis()
)

data class SingerCount(val singer: String, val cnt: Int)

@Dao
interface SongDao {
    @Query("SELECT path, modified, size, title FROM songs")
    suspend fun fileStates(): List<FileState>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(songs: List<Song>)

    @Query("DELETE FROM songs WHERE path IN (:paths)")
    suspend fun deleteByPaths(paths: List<String>)

    @Query("SELECT COUNT(*) FROM songs")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM songs WHERE hasLyrics = 1")
    suspend fun countWithLyrics(): Int

    @Query("UPDATE songs SET hasLyrics = 0")
    suspend fun clearLyricsFlag()

    @Query("UPDATE songs SET hasLyrics = 1 WHERE songNo IN (:nos)")
    suspend fun markLyrics(nos: List<Int>)
    @Query("UPDATE songs SET hasLyrics = :has WHERE songNo = :songNo")
    suspend fun setHasLyrics(songNo: Int, has: Boolean)

    @Query("SELECT * FROM songs WHERE songNo = :no ORDER BY path")
    suspend fun byNumber(no: Int): List<Song>

    /** 임시 통합 검색 (M3에서 가수/제목/곡번호 3종 검색으로 분리) */
    @Query(
        """SELECT * FROM songs
           WHERE title LIKE '%' || :q || '%' OR singer LIKE '%' || :q || '%'
              OR titleCho LIKE '%' || :q || '%' OR singerCho LIKE '%' || :q || '%'
              OR CAST(songNo AS TEXT) LIKE :q || '%'
           ORDER BY title LIMIT :limit"""
    )
    suspend fun search(q: String, limit: Int): List<Song>

    /** 제목 목록 둘러보기용 전체 곡 */
    @Query("SELECT * FROM songs")
    suspend fun allSongs(): List<Song>

    /** 제목 검색: 부분 일치 + 초성 일치 */
    @Query(
        """SELECT * FROM songs
           WHERE title LIKE '%' || :q || '%' OR titleCho LIKE '%' || :q || '%'
           ORDER BY title LIMIT :limit"""
    )
    suspend fun searchTitle(q: String, limit: Int): List<Song>
    @Query("SELECT singer, COUNT(*) AS cnt FROM songs WHERE singer <> '' GROUP BY singer ORDER BY singer")
    suspend fun singers(): List<SingerCount>

    @Query("SELECT * FROM songs WHERE singer = :singer ORDER BY title")
    suspend fun bySinger(singer: String): List<Song>
}

@Dao
abstract class QueueDao {
    @Query("SELECT * FROM reservations ORDER BY position")
    abstract suspend fun all(): List<QueueRow>

    @Query("DELETE FROM reservations")
    abstract suspend fun deleteAll()

    @Insert
    abstract suspend fun insertAll(rows: List<QueueRow>)

    @Transaction
    open suspend fun replaceAll(rows: List<QueueRow>) {
        deleteAll()
        insertAll(rows)
    }
}

@Dao
abstract class LyricsLogDao {
    @Insert
    abstract suspend fun insert(row: LyricsLogRow)

    @Query("SELECT * FROM lyrics_log ORDER BY changedAt DESC LIMIT 500")
    abstract suspend fun recentAll(): List<LyricsLogRow>

    @Query("SELECT COUNT(*) FROM lyrics_log")
    abstract suspend fun count(): Int

    @Query("DELETE FROM lyrics_log")
    abstract suspend fun deleteAll()

    @Query("DELETE FROM lyrics_log WHERE id NOT IN (SELECT id FROM lyrics_log ORDER BY changedAt DESC LIMIT 1000)")
    abstract suspend fun trimOld()
}

@Dao
abstract class PlaylistDao {
    @Query(
        """SELECT p.id AS id, p.name AS name, p.createdAt AS createdAt,
                  (SELECT COUNT(*) FROM playlist_items i WHERE i.playlistId = p.id) AS cnt
           FROM playlists p ORDER BY p.createdAt DESC"""
    )
    abstract suspend fun summaries(): List<PlaylistSummary>

    @Query("SELECT * FROM playlist_items WHERE playlistId = :id ORDER BY position")
    abstract suspend fun items(id: Long): List<PlaylistItemRow>

    @Query("SELECT * FROM playlists WHERE name = :name LIMIT 1")
    abstract suspend fun findByName(name: String): PlaylistRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsert(p: PlaylistRow)

    @Insert
    abstract suspend fun insertItems(items: List<PlaylistItemRow>)

    @Query("DELETE FROM playlist_items WHERE playlistId = :id")
    abstract suspend fun deleteItems(id: Long)

    @Query("DELETE FROM playlists WHERE id = :id")
    abstract suspend fun deletePlaylist(id: Long)

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    abstract suspend fun rename(id: Long, name: String)

    @Transaction
    open suspend fun save(p: PlaylistRow, items: List<PlaylistItemRow>) {
        deleteItems(p.id)
        upsert(p)
        insertItems(items)
    }

    @Transaction
    open suspend fun remove(id: Long) {
        deleteItems(id)
        deletePlaylist(id)
    }
}

@Database(entities = [Song::class, QueueRow::class, PlaylistRow::class, PlaylistItemRow::class, LyricsLogRow::class], version = 4, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun songDao(): SongDao
    abstract fun queueDao(): QueueDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun lyricsLogDao(): LyricsLogDao

    companion object {
        /** v1 → v2: 예약 목록 테이블 추가 (곡 인덱스는 그대로 유지) */
        private val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `reservations` (`id` INTEGER NOT NULL, `position` INTEGER NOT NULL, " +
                    "`path` TEXT NOT NULL, `songNo` INTEGER, `title` TEXT NOT NULL, `singer` TEXT NOT NULL, " +
                    "`isTempCopy` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
            }
        }

        /** v2 → v3: 플레이리스트 테이블 추가 (곡 인덱스·예약은 그대로 유지) */
        private val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
                    "`createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `playlist_items` (`id` INTEGER NOT NULL, `playlistId` INTEGER NOT NULL, " +
                    "`position` INTEGER NOT NULL, `path` TEXT NOT NULL, `songNo` INTEGER, `title` TEXT NOT NULL, " +
                    "`singer` TEXT NOT NULL, `isFileCopy` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_items_playlistId` ON `playlist_items` (`playlistId`)")
            }
        }

        /** v3 → v4: 가사 변경 로그 테이블 추가 (기존 데이터는 그대로 유지) */
        private val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `lyrics_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`songNo` INTEGER NOT NULL, `title` TEXT NOT NULL, `action` TEXT NOT NULL, " +
                    "`changedAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lyrics_log_songNo` ON `lyrics_log` (`songNo`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lyrics_log_changedAt` ON `lyrics_log` (`changedAt`)")
            }
        }

        @Volatile private var inst: AppDatabase? = null
        fun get(ctx: Context): AppDatabase = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(ctx.applicationContext, AppDatabase::class.java, "eraysing.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build().also { inst = it }
        }
    }
}
