package com.z1makoff.sport

import android.app.Instrumentation
import android.content.ContextWrapper
import android.os.Bundle
import com.z1makoff.sport.backup.LocalData
import com.z1makoff.sport.body.BodyDatabase
import com.z1makoff.sport.data.SportDatabase
import com.z1makoff.sport.strength.StrengthDatabase
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Standalone emulator smoke test. Only touches disposable databases in cache. */
class BackupChecks : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val root = java.nio.file.Files.createTempDirectory(targetContext.cacheDir.toPath(), "restore-check").toFile()
        val c = object : ContextWrapper(targetContext) {
            override fun getFilesDir() = File(root, "files").apply { mkdirs() }
            override fun getDatabasePath(name: String): File =
                if (File(name).isAbsolute) File(name) else File(root, "db/$name")
        }
        val result = runCatching {
            c.getDatabasePath("sport.db").parentFile!!.mkdirs()
            val dbs = listOf(
                SportDatabase.create(c, c.getDatabasePath("sport.db").path),
                StrengthDatabase.create(c, c.getDatabasePath("strength.db").path),
                BodyDatabase.create(c, c.getDatabasePath("body.db").path),
            )
            val clip = LocalData.mediaFile(c, "files/selfies/2026-12-10.mp4")
            clip.parentFile!!.mkdirs()
            clip.writeText("abc")
            val bytes = ByteArrayOutputStream()
            try {
                dbs.forEach { it.openHelper.writableDatabase }
                runBlocking {
                    val dao = (dbs[1] as StrengthDatabase).dao()
                    dao.seedIfEmpty()
                    val ex = dao.dayExercisesOnce(3).first()
                    val now = System.currentTimeMillis()
                    dao.updateDayExercise(ex.copy(weightEditedAt = now, weightKg = 85.0))
                    val id = dao.startSession(3, now + 1)
                    check(dao.entriesOnce(id).first().weightKg == 85.0)
                }
                LocalData.writeDataZip(c, bytes, includeMedia = true)
            } finally { dbs.forEach { it.close() } }
            clip.writeText("xyz")
            val original = c.getDatabasePath("sport.db").readBytes()
            for (broken in listOf("db/strength.db", "media/files/selfies/2026-12-10.mp4", "db/body.db")) {
                val output = ByteArrayOutputStream()
                ZipOutputStream(output).use { out ->
                    ZipInputStream(bytes.toByteArray().inputStream()).use { input ->
                        while (true) {
                            val name = input.nextEntry?.name ?: break
                            if (name == broken && name == "db/strength.db") continue
                            out.putNextEntry(ZipEntry(name))
                            if (name == broken) out.write("xxx".toByteArray()) else input.copyTo(out)
                            out.closeEntry()
                        }
                    }
                }
                try {
                    LocalData.stageRestore(c, output.toByteArray().inputStream())
                    error("Accepted $broken")
                } catch (_: IOException) {}
                check(clip.readText() == "xyz" && original.contentEquals(c.getDatabasePath("sport.db").readBytes()))
            }
            try {
                LocalData.stageRestore(c, bytes.toByteArray().inputStream()) { files, dir ->
                    check(files?.size == 1)
                    File(dir, files!!.single().path).writeText("partial")
                    throw IOException("simulated transfer failure")
                }
                error("Interrupted transfer accepted")
            } catch (_: IOException) {}
            check(clip.readText() == "xyz")
            check(LocalData.stageRestore(c, bytes.toByteArray().inputStream()))
            check(clip.readText() == "xyz")
            check(LocalData.applyPendingRestore(c))
            check(clip.readText() == "abc")
        }
        root.deleteRecursively()
        finish(if (result.isSuccess) -1 else 0, Bundle().apply {
            putString("stream", result.exceptionOrNull()?.stackTraceToString() ?: "PASS: edited weight, three invalid archives rejected, interrupted transfer isolated, valid archive restored")
        })
    }
}
