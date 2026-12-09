package com.z1makoff.sport.backup

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import com.z1makoff.sport.core.LocalMedia
import com.z1makoff.sport.core.isSafeRelativePath
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/*
 * What is backed up, and how it is put back.
 *
 * Data (small, changes often) goes into one zip: every database in the app's
 * databases folder (sport.db, strength.db, body.db and any added later) plus
 * settings in shared_prefs, except the backup's own settings.
 *
 * Media (large, written once) are plain files under filesDir and the app's
 * external files folder. They are copied one by one, so a daily video is uploaded
 * only once. cacheDir is never backed up (drafts, rendered timelapses).
 *
 * A restore never overwrites an open database: the data zip is unpacked into a
 * staging folder, the app restarts, and [applyPendingRestore] moves the files into
 * place before any database is opened.
 */
object LocalData {
    private const val STAGING = "backup-staging"
    private const val READY = "ready"
    private const val DB = "db/"
    private const val PREFS = "prefs/"
    private const val MEDIA = "media/"
    const val BACKUP_PREFS = "backup"

    // ---- databases + settings ----

    private fun dbDir(context: Context): File = context.getDatabasePath("x").parentFile!!
    private fun prefsDir(context: Context): File = File(context.applicationInfo.dataDir, "shared_prefs")

    private fun dbFiles(context: Context): List<File> =
        dbDir(context).listFiles().orEmpty()
            .filter { it.isFile && !it.name.endsWith("-shm") && !it.name.endsWith("-journal") }
            .sortedBy { it.name }

    private fun prefFiles(context: Context): List<File> =
        prefsDir(context).listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".xml") && it.name != "$BACKUP_PREFS.xml" }
            .sortedBy { it.name }

    /** Moves everything from the write-ahead log into the main file, so the copy is complete. */
    private fun checkpoint(context: Context) {
        dbFiles(context).filter { it.name.endsWith(".db") }.forEach { f ->
            runCatching {
                SQLiteDatabase.openDatabase(
                    f.path, null,
                    SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING,
                ).use { db -> db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() } }
            }
        }
    }

    /**
     * Writes the data zip to [out]. Returns a fingerprint of the content, so an
     * unchanged state is not uploaded again.
     */
    fun writeDataZip(context: Context, out: OutputStream, includeMedia: Boolean = false): String {
        checkpoint(context)
        val digest = MessageDigest.getInstance("SHA-256")
        ZipOutputStream(out.buffered()).use { zip ->
            fun put(name: String, file: File, hash: Boolean) {
                zip.putNextEntry(ZipEntry(name).apply { time = file.lastModified() })
                file.inputStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        zip.write(buf, 0, n)
                        if (hash) digest.update(buf, 0, n)
                    }
                }
                zip.closeEntry()
                if (hash) digest.update(name.toByteArray())
            }
            dbFiles(context).forEach { f ->
                // An empty write-ahead log carries nothing; skip it so the fingerprint is stable.
                if (f.name.endsWith("-wal") && f.length() == 0L) return@forEach
                put(DB + f.name, f, hash = true)
            }
            prefFiles(context).forEach { put(PREFS + it.name, it, hash = true) }
            if (includeMedia) {
                listMedia(context).forEach { m -> mediaFile(context, m.path)?.let { put(MEDIA + m.path, it, hash = false) } }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Unpacks a zip made by [writeDataZip]. Databases and settings go to staging and
     * wait for a restart; media files are written straight into place.
     * Returns false if the zip has no databases (not a Sport backup).
     */
    fun stageRestore(context: Context, input: InputStream): Boolean {
        val staging = File(context.filesDir, STAGING)
        staging.deleteRecursively()
        staging.mkdirs()
        var hasDb = false
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                if (entry.isDirectory) continue
                val target: File? = when {
                    name.startsWith(DB) || name.startsWith(PREFS) -> {
                        val rest = name.substringAfter('/')
                        if (rest.contains('/') || !isSafeRelativePath(rest)) null
                        else {
                            if (name.startsWith(DB)) hasDb = true
                            File(staging, name)
                        }
                    }
                    name.startsWith(MEDIA) -> mediaFile(context, name.removePrefix(MEDIA))
                    else -> null
                }
                if (target != null) {
                    target.parentFile?.mkdirs()
                    val tmp = File(target.path + ".part")
                    tmp.outputStream().use { zip.copyTo(it) }
                    if (!tmp.renameTo(target)) {
                        target.delete()
                        tmp.renameTo(target)
                    }
                }
            }
        }
        if (!hasDb) {
            staging.deleteRecursively()
            return false
        }
        File(staging, READY).writeText("1")
        return true
    }

    /** Called first thing in Application.onCreate, before any database is opened. */
    fun applyPendingRestore(context: Context) {
        val staging = File(context.filesDir, STAGING)
        if (!File(staging, READY).exists()) {
            if (staging.exists()) staging.deleteRecursively()
            return
        }
        val stagedDb = File(staging, DB.trimEnd('/')).listFiles().orEmpty()
        if (stagedDb.isNotEmpty()) {
            val dir = dbDir(context).apply { mkdirs() }
            dir.listFiles().orEmpty().forEach { it.delete() }
            stagedDb.forEach { it.copyTo(File(dir, it.name), overwrite = true) }
        }
        val stagedPrefs = File(staging, PREFS.trimEnd('/')).listFiles().orEmpty()
        if (stagedPrefs.isNotEmpty()) {
            val dir = prefsDir(context).apply { mkdirs() }
            stagedPrefs.forEach { it.copyTo(File(dir, it.name), overwrite = true) }
        }
        staging.deleteRecursively()
    }

    /** Restarts the app so the staged restore is applied. */
    fun restartApp(context: Context) {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        if (intent != null) {
            context.startActivity(Intent.makeRestartActivityTask(intent.component))
        }
        Runtime.getRuntime().exit(0)
    }

    // ---- media ----

    private fun mediaRoots(context: Context): Map<String, File> = buildMap {
        put("files", context.filesDir)
        context.getExternalFilesDir(null)?.let { put("ext", it) }
    }

    /** Folders inside filesDir that are not user data. */
    private val skipped = setOf(STAGING, "profileInstaller", "profileinstaller_profileWrittenFor_lastUpdateTime.dat")

    fun listMedia(context: Context): List<LocalMedia> {
        val result = ArrayList<LocalMedia>()
        mediaRoots(context).forEach { (key, root) ->
            root.listFiles().orEmpty().filter { it.name !in skipped }.forEach { top ->
                top.walkTopDown().filter { it.isFile && !it.name.endsWith(".part") }.forEach { f ->
                    val rel = key + "/" + f.relativeTo(root).invariantSeparatorsPath
                    if (isSafeRelativePath(rel)) result += LocalMedia(rel, f.length())
                }
            }
        }
        return result.sortedBy { it.path }
    }

    /** Local file for a media path such as "files/selfies/2026-12-09.mp4", or null if unsafe. */
    fun mediaFile(context: Context, path: String): File? {
        if (!isSafeRelativePath(path)) return null
        val root = mediaRoots(context)[path.substringBefore('/')] ?: return null
        val rest = path.substringAfter('/', "")
        if (rest.isEmpty() || rest.substringBefore('/') in skipped) return null
        return File(root, rest)
    }
}
