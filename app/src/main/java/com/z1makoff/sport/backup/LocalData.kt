package com.z1makoff.sport.backup

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import com.z1makoff.sport.body.BodyDatabase
import com.z1makoff.sport.core.LocalMedia
import com.z1makoff.sport.core.mediaSha256
import com.z1makoff.sport.data.SportDatabase
import com.z1makoff.sport.strength.StrengthDatabase
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Only Sport-owned data participates. Settings live in body.db, Drive credentials stay local. */
object LocalData {
    const val BACKUP_PREFS = "backup"
    private const val STAGING = "backup-staging"
    private const val INDEX = "media-v1.tsv"
    private val databases = listOf("sport.db", "strength.db", "body.db")
    private val suffixes = listOf("", "-wal", "-shm", "-journal")
    private val mediaName = Regex("""files/selfies/\d{4}-\d{2}-\d{2}\.(mp4|jpg)""")

    fun mediaFile(context: Context, path: String): File {
        require(mediaName.matches(path)) { "Некорректный путь видео" }
        return File(context.filesDir, path.removePrefix("files/"))
    }

    fun listMedia(context: Context) = File(context.filesDir, "selfies").listFiles().orEmpty()
        .filter { it.isFile && mediaName.matches("files/selfies/${it.name}") }
        .sortedBy { it.name }
        .map { LocalMedia("files/selfies/${it.name}", it.length(), mediaSha256(it)) }

    private fun index(media: List<LocalMedia>) =
        media.joinToString("\n") { "${it.path}\t${it.size}\t${it.sha256}" }

    private fun readIndex(file: File) = file.readLines().map { line ->
        val fields = line.split('\t')
        require(fields.size == 3 && mediaName.matches(fields[0]) && fields[2].matches(Regex("[0-9a-f]{64}")))
        LocalMedia(fields[0], fields[1].toLong(), fields[2])
    }.also { files -> require(files.distinctBy { it.path }.size == files.size) }

    private fun checkMedia(file: File, expected: LocalMedia) {
        if (!file.isFile || file.length() != expected.size || mediaSha256(file) != expected.sha256)
            throw IOException("Не удалось проверить файл ${expected.path}")
    }

    private fun checkSelfies(db: File, paths: Set<String>) {
        SQLiteDatabase.openDatabase(db.path, null, SQLiteDatabase.OPEN_READONLY).use { sql ->
            sql.rawQuery("SELECT date FROM selfies", null).use { rows ->
                while (rows.moveToNext()) {
                    val date = rows.getString(0)
                    if ("files/selfies/$date.mp4" !in paths) throw IOException("Нет видео за $date")
                }
            }
        }
    }

    fun writeDataZip(context: Context, out: OutputStream, includeMedia: Boolean = false,
                     media: List<LocalMedia> = listMedia(context)): String {
        val digest = MessageDigest.getInstance("SHA-256")
        checkSelfies(context.getDatabasePath("body.db"), media.map { it.path }.toSet())
        ZipOutputStream(out.buffered()).use { zip ->
            fun put(name: String, file: File) {
                zip.putNextEntry(ZipEntry(name))
                digest.update(name.toByteArray())
                file.inputStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        zip.write(buf, 0, n)
                        digest.update(buf, 0, n)
                    }
                }
                zip.closeEntry()
            }
            for (name in databases) {
                val file = context.getDatabasePath(name)
                if (!file.isFile) throw IOException("База $name ещё не готова")
                SQLiteDatabase.openDatabase(file.path, null,
                    SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING).use { sql ->
                    sql.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use {
                        if (!it.moveToFirst() || it.getInt(0) != 0) throw IOException("База $name занята")
                    }
                    // Hold off writes while copying the checkpointed database and any new WAL.
                    sql.beginTransactionNonExclusive()
                    try {
                        put("db/$name", file)
                        val wal = File(file.path + "-wal")
                        if (wal.length() > 0) put("db/$name-wal", wal)
                    } finally { sql.endTransaction() }
                }
            }
            val bytes = index(media).toByteArray()
            zip.putNextEntry(ZipEntry(INDEX))
            zip.write(bytes)
            zip.closeEntry()
            digest.update(bytes)
            if (includeMedia) for (m in media) put("media/${m.path}", mediaFile(context, m.path))
            if (media != listMedia(context)) throw IOException("Видео изменились. Повторите сохранение")
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    // Room checks the schema and migrates old backups on the staged copy only.
    private fun validate(context: Context, dir: File, paths: Set<String>) {
        for (name in databases) {
            val file = File(dir, name)
            if (!file.isFile || file.length() < 512) throw IOException("Отсутствует база $name")
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { sql ->
                if (sql.version < 1) throw IOException("База $name не содержит данных Sport")
                sql.rawQuery("PRAGMA integrity_check", null).use {
                    if (!it.moveToFirst() || it.getString(0) != "ok") throw IOException("Повреждена база $name")
                }
            }
            val room = when (name) {
                "sport.db" -> SportDatabase.create(context, file.path)
                "body.db" -> BodyDatabase.create(context, file.path)
                else -> StrengthDatabase.create(context, file.path)
            }
            try {
                room.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use {
                    if (it.moveToFirst()) throw IOException("Нарушены связи в $name")
                }
            } finally { room.close() }
        }
        checkSelfies(File(dir, "body.db"), paths)
    }

    /** Fetch Drive files into staging. Older archives without a manifest can supply their own list. */
    fun stageRestore(context: Context, input: InputStream,
                     fetch: ((List<LocalMedia>?, File) -> Unit)? = null): Boolean {
        val root = File(context.filesDir, STAGING)
        if (File(root, "applying").exists() || File(root, "validated").exists())
            throw IOException("Сначала перезапустите Sport")
        if (root.exists() && !root.deleteRecursively()) throw IOException("Не удалось подготовить папку")
        root.mkdirs()
        try {
            val allowed = databases.flatMap { listOf("db/$it", "db/$it-wal") }.toSet()
            val seen = mutableSetOf<String>()
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val key = entry.name
                    if (entry.isDirectory) continue
                    if (key !in allowed && key != INDEX &&
                        !(key.startsWith("media/") && mediaName.matches(key.removePrefix("media/")))) continue
                    if (!seen.add(key)) throw IOException("Повтор файла в архиве")
                    val dest = File(root, key)
                    dest.parentFile!!.mkdirs()
                    dest.outputStream().use { zip.copyTo(it) }
                }
            }
            if (databases.any { "db/$it" !in seen }) throw IOException("В архиве нет всех трёх баз Sport")
            val manifest = File(root, INDEX)
            val expected = if (manifest.exists()) readIndex(manifest) else null
            val mediaDir = File(root, "media")
            fetch?.invoke(expected, mediaDir)
            val files = expected ?: mediaDir.walkTopDown().filter { it.isFile }.map { f ->
                LocalMedia(f.relativeTo(mediaDir).invariantSeparatorsPath, f.length(), mediaSha256(f))
            }.toList()
            for (m in files) {
                require(mediaName.matches(m.path))
                checkMedia(File(mediaDir, m.path), m)
            }
            validate(context, File(root, "db"), files.map { it.path }.toSet())
            manifest.writeText(index(files))
            RestoreBatch(root, emptyMap()).markReady()
            return true
        } catch (e: Exception) {
            root.deleteRecursively()
            throw IOException("Копия не применена. ${e.message}", e)
        }
    }

    fun hasPendingRestore(context: Context) = File(context.filesDir, STAGING).let {
        File(it, "validated").exists() || File(it, "applying").exists()
    }

    fun applyPendingRestore(context: Context): Boolean {
        val root = File(context.filesDir, STAGING)
        if (!root.exists()) return true
        if (!File(root, "validated").exists() && !File(root, "applying").exists()) {
            root.deleteRecursively()
            return true
        }
        val files = readIndex(File(root, INDEX))
        val targets = buildMap {
            for (name in databases) for (suffix in suffixes)
                put("db/$name$suffix", context.getDatabasePath(name + suffix))
            for (m in files) put("media/${m.path}", mediaFile(context, m.path))
        }
        return RestoreBatch(root, targets).apply {
            validate(context, context.getDatabasePath("sport.db").parentFile!!, files.map { it.path }.toSet())
            for (m in files) if (mediaFile(context, m.path).length() != m.size)
                throw IOException("Видео не восстановлено")
        }
    }

    fun restartApp(context: Context) {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        if (intent != null) context.startActivity(Intent.makeRestartActivityTask(intent.component))
        Runtime.getRuntime().exit(0)
    }
}
