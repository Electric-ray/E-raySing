package com.example.eraysing.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet

// ─────────────────────────── 엔티티 (Android 의 Room 엔티티와 같은 필드) ───────────────────────────

data class Song(
    val path: String,
    val songNo: Int?,
    val title: String,
    val singer: String,
    val category: String,
    val folder: String,
    val titleCho: String,
    val singerCho: String,
    val hasLyrics: Boolean,
    val modified: Long,
    val size: Long
)

data class QueueRow(
    val id: Long, val position: Int, val path: String, val songNo: Int?,
    val title: String, val singer: String, val isTempCopy: Boolean
)

data class PlaylistRow(val id: Long, val name: String, val createdAt: Long)

data class PlaylistItemRow(
    val id: Long, val playlistId: Long, val position: Int, val path: String, val songNo: Int?,
    val title: String, val singer: String, val isFileCopy: Boolean
)

data class PlaylistSummary(val id: Long, val name: String, val createdAt: Long, val cnt: Int)
data class FileState(val path: String, val modified: Long, val size: Long, val title: String = "")
data class LyricsLogRow(val id: Long = 0, val songNo: Int, val title: String, val action: String, val changedAt: Long)
data class SingerCount(val singer: String, val cnt: Int)

// ─────────────────────────── 저수준 SQLite 헬퍼 ───────────────────────────

class Db(file: File) {
    private val conn: Connection

    init {
        file.parentFile?.mkdirs()
        Class.forName("org.sqlite.JDBC")
        conn = DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}")
        conn.createStatement().use { s ->
            s.execute("PRAGMA journal_mode=WAL")
            s.execute("PRAGMA synchronous=NORMAL")
            s.execute("""CREATE TABLE IF NOT EXISTS songs(
                path TEXT PRIMARY KEY NOT NULL, songNo INTEGER, title TEXT NOT NULL, singer TEXT NOT NULL,
                category TEXT NOT NULL, folder TEXT NOT NULL, titleCho TEXT NOT NULL, singerCho TEXT NOT NULL,
                hasLyrics INTEGER NOT NULL, modified INTEGER NOT NULL, size INTEGER NOT NULL)""")
            for (c in listOf("songNo", "title", "singer", "titleCho", "singerCho", "category"))
                s.execute("CREATE INDEX IF NOT EXISTS index_songs_$c ON songs($c)")
            s.execute("""CREATE TABLE IF NOT EXISTS reservations(
                id INTEGER PRIMARY KEY NOT NULL, position INTEGER NOT NULL, path TEXT NOT NULL, songNo INTEGER,
                title TEXT NOT NULL, singer TEXT NOT NULL, isTempCopy INTEGER NOT NULL)""")
            s.execute("CREATE TABLE IF NOT EXISTS playlists(id INTEGER PRIMARY KEY NOT NULL, name TEXT NOT NULL, createdAt INTEGER NOT NULL)")
            s.execute("""CREATE TABLE IF NOT EXISTS playlist_items(
                id INTEGER PRIMARY KEY NOT NULL, playlistId INTEGER NOT NULL, position INTEGER NOT NULL, path TEXT NOT NULL,
                songNo INTEGER, title TEXT NOT NULL, singer TEXT NOT NULL, isFileCopy INTEGER NOT NULL)""")
            s.execute("CREATE INDEX IF NOT EXISTS index_playlist_items_playlistId ON playlist_items(playlistId)")
            s.execute("""CREATE TABLE IF NOT EXISTS lyrics_log(
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, songNo INTEGER NOT NULL, title TEXT NOT NULL,
                action TEXT NOT NULL, changedAt INTEGER NOT NULL)""")
            s.execute("CREATE INDEX IF NOT EXISTS index_lyrics_log_songNo ON lyrics_log(songNo)")
            s.execute("CREATE INDEX IF NOT EXISTS index_lyrics_log_changedAt ON lyrics_log(changedAt)")
        }
    }

    private fun bind(ps: java.sql.PreparedStatement, args: List<Any?>) {
        args.forEachIndexed { i, a ->
            val idx = i + 1
            when (a) {
                null -> ps.setObject(idx, null)
                is Boolean -> ps.setInt(idx, if (a) 1 else 0)
                is Int -> ps.setInt(idx, a)
                is Long -> ps.setLong(idx, a)
                else -> ps.setString(idx, a.toString())
            }
        }
    }

    @Synchronized
    fun <T> query(sql: String, args: List<Any?> = emptyList(), map: (ResultSet) -> T): List<T> =
        conn.prepareStatement(sql).use { ps ->
            bind(ps, args)
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(map(rs)) } }
        }

    @Synchronized
    fun exec(sql: String, args: List<Any?> = emptyList()): Int =
        conn.prepareStatement(sql).use { ps -> bind(ps, args); ps.executeUpdate() }

    /** 같은 문장을 여러 번 실행 (배치) */
    @Synchronized
    fun execBatch(sql: String, rows: List<List<Any?>>) {
        if (rows.isEmpty()) return
        conn.prepareStatement(sql).use { ps ->
            for (r in rows) { bind(ps, r); ps.addBatch() }
            ps.executeBatch()
        }
    }

    @Synchronized
    fun <T> tx(block: () -> T): T {
        conn.autoCommit = false
        try {
            val r = block()
            conn.commit()
            return r
        } catch (t: Throwable) {
            runCatching { conn.rollback() }
            throw t
        } finally {
            conn.autoCommit = true
        }
    }

    fun close() = runCatching { conn.close() }
}

private fun marks(n: Int) = List(n) { "?" }.joinToString(",")
private fun ResultSet.intOrNull(col: String): Int? = getInt(col).takeUnless { wasNull() }

// ─────────────────────────── DAO (Android Room DAO 와 같은 메서드 이름) ───────────────────────────

class SongDao(private val db: Db) {
    private val cols = "path, songNo, title, singer, category, folder, titleCho, singerCho, hasLyrics, modified, size"
    private fun song(r: ResultSet) = Song(
        r.getString("path"), r.intOrNull("songNo"), r.getString("title"), r.getString("singer"),
        r.getString("category"), r.getString("folder"), r.getString("titleCho"), r.getString("singerCho"),
        r.getInt("hasLyrics") != 0, r.getLong("modified"), r.getLong("size")
    )

    suspend fun fileStates(): List<FileState> = withContext(Dispatchers.IO) {
        db.query("SELECT path, modified, size, title FROM songs") { FileState(it.getString(1), it.getLong(2), it.getLong(3), it.getString(4) ?: "") }
    }

    suspend fun upsertAll(songs: List<Song>) = withContext(Dispatchers.IO) {
        db.tx {
            db.execBatch(
                "INSERT OR REPLACE INTO songs($cols) VALUES(${marks(11)})",
                songs.map { listOf(it.path, it.songNo, it.title, it.singer, it.category, it.folder,
                    it.titleCho, it.singerCho, it.hasLyrics, it.modified, it.size) }
            )
        }
    }

    suspend fun deleteByPaths(paths: List<String>) = withContext(Dispatchers.IO) {
        if (paths.isNotEmpty()) db.exec("DELETE FROM songs WHERE path IN (${marks(paths.size)})", paths)
        Unit
    }

    suspend fun count(): Int = withContext(Dispatchers.IO) { db.query("SELECT COUNT(*) FROM songs") { it.getInt(1) }.first() }
    suspend fun countWithLyrics(): Int = withContext(Dispatchers.IO) {
        db.query("SELECT COUNT(*) FROM songs WHERE hasLyrics = 1") { it.getInt(1) }.first()
    }

    suspend fun clearLyricsFlag() = withContext(Dispatchers.IO) { db.exec("UPDATE songs SET hasLyrics = 0"); Unit }
    suspend fun markLyrics(nos: List<Int>) = withContext(Dispatchers.IO) {
        if (nos.isNotEmpty()) db.exec("UPDATE songs SET hasLyrics = 1 WHERE songNo IN (${marks(nos.size)})", nos)
        Unit
    }
    suspend fun setHasLyrics(songNo: Int, has: Boolean) = withContext(Dispatchers.IO) {
        db.exec("UPDATE songs SET hasLyrics = ? WHERE songNo = ?", listOf(has, songNo)); Unit
    }

    suspend fun byNumber(no: Int): List<Song> = withContext(Dispatchers.IO) {
        db.query("SELECT * FROM songs WHERE songNo = ? ORDER BY path", listOf(no), ::song)
    }

    suspend fun search(q: String, limit: Int): List<Song> = withContext(Dispatchers.IO) {
        db.query(
            """SELECT * FROM songs
               WHERE title LIKE '%' || ? || '%' OR singer LIKE '%' || ? || '%'
                  OR titleCho LIKE '%' || ? || '%' OR singerCho LIKE '%' || ? || '%'
                  OR CAST(songNo AS TEXT) LIKE ? || '%'
               ORDER BY title LIMIT ?""", listOf(q, q, q, q, q, limit), ::song
        )
    }

    suspend fun allSongs(): List<Song> = withContext(Dispatchers.IO) { db.query("SELECT * FROM songs", emptyList(), ::song) }

    suspend fun searchTitle(q: String, limit: Int): List<Song> = withContext(Dispatchers.IO) {
        db.query(
            """SELECT * FROM songs
               WHERE title LIKE '%' || ? || '%' OR titleCho LIKE '%' || ? || '%'
               ORDER BY title LIMIT ?""", listOf(q, q, limit), ::song
        )
    }

    suspend fun singers(): List<SingerCount> = withContext(Dispatchers.IO) {
        db.query("SELECT singer, COUNT(*) AS cnt FROM songs WHERE singer <> '' GROUP BY singer ORDER BY singer") {
            SingerCount(it.getString(1), it.getInt(2))
        }
    }

    suspend fun bySinger(singer: String): List<Song> = withContext(Dispatchers.IO) {
        db.query("SELECT * FROM songs WHERE singer = ? ORDER BY title", listOf(singer), ::song)
    }
}

class QueueDao(private val db: Db) {
    suspend fun all(): List<QueueRow> = withContext(Dispatchers.IO) {
        db.query("SELECT * FROM reservations ORDER BY position") {
            QueueRow(it.getLong("id"), it.getInt("position"), it.getString("path"), it.intOrNull("songNo"),
                it.getString("title"), it.getString("singer"), it.getInt("isTempCopy") != 0)
        }
    }

    suspend fun replaceAll(rows: List<QueueRow>) = withContext(Dispatchers.IO) {
        db.tx {
            db.exec("DELETE FROM reservations")
            db.execBatch(
                "INSERT INTO reservations(id, position, path, songNo, title, singer, isTempCopy) VALUES(?,?,?,?,?,?,?)",
                rows.map { listOf(it.id, it.position, it.path, it.songNo, it.title, it.singer, it.isTempCopy) }
            )
        }
    }
}

class LyricsLogDao(private val db: Db) {
    suspend fun insert(row: LyricsLogRow) = withContext(Dispatchers.IO) {
        db.exec("INSERT INTO lyrics_log(songNo, title, action, changedAt) VALUES(?,?,?,?)",
            listOf(row.songNo, row.title, row.action, row.changedAt)); Unit
    }
    suspend fun recentAll(): List<LyricsLogRow> = withContext(Dispatchers.IO) {
        db.query("SELECT * FROM lyrics_log ORDER BY changedAt DESC LIMIT 500") {
            LyricsLogRow(it.getLong("id"), it.getInt("songNo"), it.getString("title"), it.getString("action"), it.getLong("changedAt"))
        }
    }
    suspend fun count(): Int = withContext(Dispatchers.IO) { db.query("SELECT COUNT(*) FROM lyrics_log") { it.getInt(1) }.first() }
    suspend fun deleteAll() = withContext(Dispatchers.IO) { db.exec("DELETE FROM lyrics_log"); Unit }
    suspend fun trimOld() = withContext(Dispatchers.IO) {
        db.exec("DELETE FROM lyrics_log WHERE id NOT IN (SELECT id FROM lyrics_log ORDER BY changedAt DESC LIMIT 1000)"); Unit
    }
}

class PlaylistDao(private val db: Db) {
    suspend fun summaries(): List<PlaylistSummary> = withContext(Dispatchers.IO) {
        db.query(
            """SELECT p.id AS id, p.name AS name, p.createdAt AS createdAt,
                      (SELECT COUNT(*) FROM playlist_items i WHERE i.playlistId = p.id) AS cnt
               FROM playlists p ORDER BY p.createdAt DESC"""
        ) { PlaylistSummary(it.getLong("id"), it.getString("name"), it.getLong("createdAt"), it.getInt("cnt")) }
    }

    suspend fun items(id: Long): List<PlaylistItemRow> = withContext(Dispatchers.IO) {
        db.query("SELECT * FROM playlist_items WHERE playlistId = ? ORDER BY position", listOf(id)) {
            PlaylistItemRow(it.getLong("id"), it.getLong("playlistId"), it.getInt("position"), it.getString("path"),
                it.intOrNull("songNo"), it.getString("title"), it.getString("singer"), it.getInt("isFileCopy") != 0)
        }
    }

    suspend fun findByName(name: String): PlaylistRow? = withContext(Dispatchers.IO) {
        db.query("SELECT * FROM playlists WHERE name = ? LIMIT 1", listOf(name)) {
            PlaylistRow(it.getLong("id"), it.getString("name"), it.getLong("createdAt"))
        }.firstOrNull()
    }

    suspend fun rename(id: Long, name: String) = withContext(Dispatchers.IO) {
        db.exec("UPDATE playlists SET name = ? WHERE id = ?", listOf(name, id)); Unit
    }

    suspend fun save(p: PlaylistRow, items: List<PlaylistItemRow>) = withContext(Dispatchers.IO) {
        db.tx {
            db.exec("DELETE FROM playlist_items WHERE playlistId = ?", listOf(p.id))
            db.exec("INSERT OR REPLACE INTO playlists(id, name, createdAt) VALUES(?,?,?)", listOf(p.id, p.name, p.createdAt))
            db.execBatch(
                "INSERT INTO playlist_items(id, playlistId, position, path, songNo, title, singer, isFileCopy) VALUES(?,?,?,?,?,?,?,?)",
                items.map { listOf(it.id, it.playlistId, it.position, it.path, it.songNo, it.title, it.singer, it.isFileCopy) }
            )
        }
    }

    suspend fun remove(id: Long) = withContext(Dispatchers.IO) {
        db.tx {
            db.exec("DELETE FROM playlist_items WHERE playlistId = ?", listOf(id))
            db.exec("DELETE FROM playlists WHERE id = ?", listOf(id))
        }
    }
}

/** Room 의 AppDatabase 대응: 같은 접근자(songDao() 등)를 제공한다. */
class AppDatabase private constructor(file: File) {
    private val db = Db(file)
    private val song = SongDao(db)
    private val queue = QueueDao(db)
    private val playlist = PlaylistDao(db)
    private val lyricsLog = LyricsLogDao(db)

    fun songDao() = song
    fun queueDao() = queue
    fun playlistDao() = playlist
    fun lyricsLogDao() = lyricsLog
    fun close() = db.close()

    companion object {
        @Volatile private var inst: AppDatabase? = null
        fun get(): AppDatabase = inst ?: synchronized(this) {
            inst ?: AppDatabase(File(com.example.eraysing.AppDirs.root, "eraysing.db")).also { inst = it }
        }
    }
}
