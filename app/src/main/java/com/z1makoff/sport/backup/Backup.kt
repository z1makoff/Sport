package com.z1makoff.sport.backup

import android.app.Activity
import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.z1makoff.sport.core.RemoteFile
import com.z1makoff.sport.core.mediaSha256
import com.z1makoff.sport.core.driveName
import com.z1makoff.sport.core.logicalMedia
import com.z1makoff.sport.core.mediaToDownload
import com.z1makoff.sport.core.mediaToUpload
import com.z1makoff.sport.core.snapshotName
import com.z1makoff.sport.core.snapshotsToDelete
import com.z1makoff.sport.core.sortedSnapshots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class BackupState(
    val connected: Boolean = false,
    val email: String? = null,
    val auto: Boolean = false,
    val lastBackupAt: Long = 0,
    val lastError: String? = null,
    /** Text of the operation in progress, null when idle. */
    val progress: String? = null,
    /** Drive has a copy and this phone has not chosen yet: restore it or start fresh. */
    val remoteFoundAt: Long? = null,
    /** Google wants the user to sign in again (shown as a button). */
    val needsSignIn: Boolean = false,
)

/**
 * Google Drive backup: one visible folder «Sport backup» in the user's Drive.
 * Runs automatically (after leaving the app and every 12 hours) and on demand.
 */
object Backup {
    private const val FOLDER = "Sport backup"
    private const val MEDIA_FOLDER = "media"
    private const val WORK_PERIODIC = "drive-backup-periodic"
    private const val WORK_SOON = "drive-backup-soon"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val _state = MutableStateFlow(BackupState())
    val state: StateFlow<BackupState> = _state.asStateFlow()

    private fun prefs(c: Context) = c.getSharedPreferences(LocalData.BACKUP_PREFS, Context.MODE_PRIVATE)

    private fun load(c: Context) {
        val p = prefs(c)
        _state.value = _state.value.copy(
            connected = p.getBoolean("connected", false),
            email = p.getString("email", null),
            auto = p.getBoolean("auto", false),
            lastBackupAt = p.getLong("lastAt", 0),
            lastError = p.getString("lastError", null),
            needsSignIn = p.getBoolean("needsSignIn", false),
        )
    }

    private fun setError(c: Context, message: String?, needsSignIn: Boolean = false) {
        prefs(c).edit().putString("lastError", message).putBoolean("needsSignIn", needsSignIn).apply()
        load(c)
    }

    private fun progress(text: String?) {
        _state.value = _state.value.copy(progress = text)
    }

    /** Call from Application.onCreate, before any database is opened. */
    fun install(app: Application) {
        if (LocalData.hasPendingRestore(app)) com.z1makoff.sport.health.WeightSync.pauseForRestore(app)
        if (!LocalData.applyPendingRestore(app)) {
            prefs(app).edit().putBoolean("auto", false)
                .putString("lastError", "Восстановление прервано. Исходные данные возвращены, автокопирование приостановлено.").commit()
        }
        load(app)
        schedule(app)
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var started = 0
            override fun onActivityStarted(a: Activity) { started++ }
            override fun onActivityStopped(a: Activity) {
                started--
                if (started == 0 && !a.isChangingConfigurations) backupSoon(app)
            }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    private fun autoOn(c: Context): Boolean {
        val p = prefs(c)
        return p.getBoolean("connected", false) && p.getBoolean("auto", false) && p.getBoolean("decided", false)
    }

    private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedule(c: Context) {
        val wm = WorkManager.getInstance(c)
        if (autoOn(c)) {
            wm.enqueueUniquePeriodicWork(
                WORK_PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<BackupWorker>(12, TimeUnit.HOURS).setConstraints(network).build(),
            )
        } else {
            wm.cancelUniqueWork(WORK_PERIODIC)
            wm.cancelUniqueWork(WORK_SOON)
        }
    }

    /** A backup a minute after the app goes to the background (restarted if the user comes back). */
    private fun backupSoon(c: Context) {
        if (!autoOn(c)) return
        WorkManager.getInstance(c).enqueueUniqueWork(
            WORK_SOON, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<BackupWorker>().setInitialDelay(1, TimeUnit.MINUTES).setConstraints(network).build(),
        )
    }

    // ---- token handling ----

    /** A Drive client, or null when the user has to sign in on a Google screen. */
    private suspend fun drive(c: Context): DriveApi? = when (val r = DriveAuth.authorize(c)) {
        is DriveAuth.Result.Token -> DriveApi(r.token)
        is DriveAuth.Result.NeedsConsent -> {
            setError(c, "Нужно снова войти в Google", needsSignIn = true)
            null
        }
        is DriveAuth.Result.Failed -> throw IOException(r.message)
    }

    /** Runs [block] with Drive; on an expired token clears it and tries once more. */
    private suspend fun <T> withDrive(c: Context, block: (DriveApi) -> T): T? {
        val first = drive(c) ?: return null
        return try {
            block(first)
        } catch (e: DriveAuthException) {
            val token = (DriveAuth.authorize(c) as? DriveAuth.Result.Token)?.token
            if (token != null) DriveAuth.clearToken(c, token)
            val second = drive(c) ?: return null
            block(second)
        }
    }

    private fun folders(c: Context, d: DriveApi): Pair<String, String> {
        val root = d.folder(FOLDER, null)
        val media = d.folder(MEDIA_FOLDER, root)
        return root to media
    }

    // ---- user actions ----

    /** After the Google screen granted access. */
    fun onConnected(c: Context, token: String) = launch(c, "Подключаю Google Drive…") {
        val d = DriveApi(token)
        val email = d.accountEmail()
        val (root, _) = folders(c, d)
        val latest = sortedSnapshots(d.list(root)).firstOrNull()?.second
        val p = prefs(c).edit().putBoolean("connected", true).putString("email", email)
            .putString("lastError", null).putBoolean("needsSignIn", false)
        val decided = prefs(c).getBoolean("decided", false)
        if (latest != null && !decided) {
            p.apply()
            load(c)
            _state.value = _state.value.copy(remoteFoundAt = latest)
        } else {
            p.putBoolean("decided", true).putBoolean("auto", true).apply()
            load(c)
            schedule(c)
            backupLocked(c)
        }
    }

    /** The user chose to keep this phone's data and start backing it up. */
    fun startFresh(c: Context) {
        prefs(c).edit().putBoolean("decided", true).putBoolean("auto", true).apply()
        _state.value = _state.value.copy(remoteFoundAt = null)
        load(c)
        schedule(c)
        backupNow(c)
    }

    fun setAuto(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("auto", on).putBoolean("decided", true).apply()
        load(c)
        schedule(c)
    }

    fun disconnect(c: Context) {
        prefs(c).edit().clear().apply()
        _state.value = BackupState()
        schedule(c)
    }

    fun backupNow(c: Context) = launch(c, "Сохраняю в Google Drive…") { backupLocked(c) }

    fun restoreFromDrive(c: Context) = launch(c, "Восстанавливаю из Google Drive…") {
        _state.value = _state.value.copy(remoteFoundAt = null)
        val ok = withDrive(c) { d ->
            val (root, mediaId) = folders(c, d)
            val latest = sortedSnapshots(d.list(root)).firstOrNull()?.first ?: throw IOException("В Google Drive нет резервной копии")
            val zip = File(c.cacheDir, "backup-download.zip")
            try {
                d.download(latest, zip)
                zip.inputStream().use { input ->
                    LocalData.stageRestore(c, input) { expected, dir ->
                        val remote = d.list(mediaId)
                        val byName = (if (expected == null) remote else remote.map { it.logicalMedia() })
                            .groupBy { it.name }
                        val selected = expected?.map { m ->
                            byName[m.path].orEmpty().firstOrNull { it.size == m.size && it.sha256 == m.sha256 }
                                ?: throw IOException("В копии отсутствует нужная версия ${m.path}")
                        } ?: byName.filterKeys { it.startsWith("files/selfies/") }.values.map {
                            it.singleOrNull() ?: throw IOException("Неоднозначная версия старого видео")
                        }
                        val missing = mediaToDownload(selected, LocalData.listMedia(c)).toSet()
                        selected.forEachIndexed { i, f ->
                            val source = LocalData.mediaFile(c, f.name)
                            val dest = File(dir, f.name)
                            progress("Проверяю фото и видео: ${i + 1} из ${selected.size}")
                            if (f in missing) d.download(f, dest) else source.copyTo(dest)
                        }
                    }
                }
            } finally { zip.delete() }
        }
        if (ok == null) return@launch
        prefs(c).edit().putBoolean("decided", true).putBoolean("auto", true).putString("lastHash", null)
            .putString("lastError", null).commit()
        LocalData.restartApp(c)
    }

    fun exportToFile(c: Context, uri: Uri) = launch(c, "Сохраняю в файл…") {
        val out = c.contentResolver.openOutputStream(uri) ?: throw IOException("Не удалось открыть файл")
        out.use { LocalData.writeDataZip(c, it, includeMedia = true) }
        progress(null)
        _state.value = _state.value.copy(lastError = null)
    }

    fun importFromFile(c: Context, uri: Uri) = launch(c, "Восстанавливаю из файла…") {
        val input = c.contentResolver.openInputStream(uri) ?: throw IOException("Не удалось открыть файл")
        val ok = input.use { LocalData.stageRestore(c, it) }
        if (!ok) throw IOException("Это не резервная копия Sport")
        prefs(c).edit().putBoolean("decided", true).putString("lastHash", null).commit()
        LocalData.restartApp(c)
    }

    /** Background run (WorkManager). */
    suspend fun runInBackground(c: Context) {
        if (!autoOn(c)) return
        lock.withLock {
            withContext(Dispatchers.IO) {
                try {
                    backupLocked(c)
                } catch (e: IOException) {
                    setError(c, e.message ?: e.toString())
                    throw e
                } finally {
                    progress(null)
                }
            }
        }
    }

    private fun launch(c: Context, text: String, block: suspend () -> Unit) {
        val app = c.applicationContext
        scope.launch {
            if (!lock.tryLock()) return@launch
            try {
                progress(text)
                block()
            } catch (e: Exception) {
                setError(app, e.message ?: e.toString())
            } finally {
                progress(null)
                lock.unlock()
            }
        }
    }

    // ---- the backup itself (caller holds the lock) ----

    private suspend fun backupLocked(c: Context) {
        if (!prefs(c).getBoolean("decided", false)) return
        val done = withDrive(c) { d ->
            val (root, mediaId) = folders(c, d)

            // Preserve old versions until no snapshot references them.
            val media = LocalData.listMedia(c)
            val zip = File(c.cacheDir, "backup-upload.zip")
            try {
                val hash = zip.outputStream().use { LocalData.writeDataZip(c, it, media = media) }
                val todo = mediaToUpload(media, d.list(mediaId).map { it.logicalMedia() })
                todo.forEachIndexed { i, m ->
                    progress("Загружаю фото и видео: ${i + 1} из ${todo.size}")
                    d.uploadFile(mediaId, m.driveName(), LocalData.mediaFile(c, m.path), expectedSha256 = m.sha256)
                }
                val snapshots = d.list(root)
                if (hash != prefs(c).getString("lastHash", null) || sortedSnapshots(snapshots).isEmpty()) {
                    progress("Сохраняю данные…")
                    val name = snapshotName(System.currentTimeMillis())
                    val id = d.uploadFile(root, name, zip, "application/zip", mediaSha256(zip))
                    prefs(c).edit().putString("lastHash", hash).apply()
                    snapshotsToDelete(snapshots + RemoteFile(id, name, zip.length())).forEach { d.delete(it.id) }
                }
            } finally { zip.delete() }
        }
        if (done != null) {
            prefs(c).edit().putLong("lastAt", System.currentTimeMillis())
                .putString("lastError", null).putBoolean("needsSignIn", false).apply()
            load(c)
        }
    }
}

class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        Backup.runInBackground(applicationContext)
        Result.success()
    } catch (e: IOException) {
        if (runAttemptCount < 3) Result.retry() else Result.failure()
    }
}
