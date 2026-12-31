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
    private var health = false
    private var phase: String? = null
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        health = arguments?.getString("health") == "disposable-emulator"
        phase = arguments?.getString("phase")
        start()
    }

    override fun onStart() {
        if (health) {
            val result = runCatching {
                check(android.os.Build.HARDWARE in listOf("ranchu", "goldfish"))
                runBlocking {
                    val app = targetContext.applicationContext as SportApp
                    when (phase) {
                        "activities" -> checkActivities(app)
                        "external" -> checkExternal(app)
                        else -> checkWeightSync(app,phase)
                    }
                }
            }
            finish(if (result.isSuccess) -1 else 0, Bundle().apply {
                putString("stream", result.exceptionOrNull()?.stackTraceToString() ?: "PASS: Health Connect ${phase ?: "weight sync"}")
            })
            return
        }
        val root = java.nio.file.Files.createTempDirectory(targetContext.cacheDir.toPath(), "restore-check").toFile()
        val c = object : ContextWrapper(targetContext) {
            override fun getFilesDir() = File(root, "files").apply { mkdirs() }
            override fun getDatabasePath(name: String): File =
                if (File(name).isAbsolute) File(name) else File(root, "db/$name")
        }
        val result = runCatching {
            c.getDatabasePath("sport.db").parentFile!!.mkdirs()
            val testPath = File(root, "migration.db").path
            val strengthPath = File(root, "strength-check.db").path
            val previous = StrengthDatabase.create(c, strengthPath)
            try {
                runBlocking { previous.dao().seedIfEmpty() }
                previous.openHelper.writableDatabase.apply {
                    execSQL("UPDATE days SET name='Pull' WHERE id=2")
                    execSQL("UPDATE days SET name='Push B' WHERE id=3")
                    execSQL("UPDATE sessions SET day_id=3 WHERE id=3")
                    execSQL("ALTER TABLE entries DROP COLUMN set_times")
                    execSQL("ALTER TABLE entries DROP COLUMN target_reps_max")
                    execSQL("ALTER TABLE day_exercises DROP COLUMN target_reps_max")
                    execSQL("ALTER TABLE sessions DROP COLUMN rpe")
                    execSQL("UPDATE days SET name='Push A', note='Наклонная скамья' WHERE id=1")
                    execSQL("UPDATE day_exercises SET name='Брусья', weight_kg=17.5 WHERE day_id=1 AND position=1")
                    execSQL("UPDATE entries SET name='Брусья' WHERE position=1 AND session_id=1")
                    version = 3
                }
            } finally { previous.close() }
            val upgraded = StrengthDatabase.create(c, strengthPath)
            try {
                runBlocking {
                    val dao = upgraded.dao()
                    check(dao.dayOnce(1)?.name == "Push Day")
                    check(dao.dayExercisesOnce(1)[1].let { it.name == "Dips" && it.weightKg == 20.0 })
                    check(dao.entriesOnce(1)[1].name == "Dips")
                    check(dao.dayCount() == 3)
                    check(dao.sessionOnce(3)?.dayId == 1L)
                    check(dao.dayExercisesOnce(3).first().name == "Squats")
                }
            } finally { upgraded.close() }
            val first = BodyDatabase.create(c, testPath)
            try {
                runBlocking { first.dao().setWeight(java.time.LocalDate.of(2025, 1, 2), 73.0) }
                first.openHelper.writableDatabase.apply {
                    execSQL("DROP TABLE weight_queue")
                    execSQL("DROP TABLE day_marks")
                    for (column in listOf("weekly_goal", "weight_direction", "weight_target"))
                        execSQL("ALTER TABLE settings DROP COLUMN $column")
                    version = 1
                }
            } finally { first.close() }
            val migrated = BodyDatabase.create(c, testPath)
            try {
                runBlocking {
                    val body = migrated.dao()
                    val day = java.time.LocalDate.of(2025, 1, 2)
                    check(body.weightOn(day.toString())?.kg == 73.0)
                    body.syncSession = { "test" }
                    check(body.pending("test").isEmpty())
                    body.setWeight(day, 74.0)
                    val stale = body.pending("test").single()
                    body.deleteWeight(day.toString())
                    body.acknowledge(stale.token)
                    check(body.pending("test").single().token != stale.token)
                    check(body.pending("another-device").isEmpty())
                }
            } finally { migrated.close() }
            val reopened = BodyDatabase.create(c, testPath)
            try {
                runBlocking { check(reopened.dao().pending("test").size == 1) }
            } finally { reopened.close() }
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
