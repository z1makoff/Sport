package com.z1makoff.sport.core

import java.io.File
import java.security.MessageDigest
import java.util.Calendar
import java.util.TimeZone

/*
 * Pure rules for the Google Drive backup, kept free of Android so they can be unit tested.
 *
 * Drive layout (one visible folder in the user's Drive):
 *   Sport backup/
 *     sport-data-<epochMillis>.zip   databases + settings, one file per snapshot
 *     media/<relative path>          each photo/video uploaded once, as is
 */

const val SNAPSHOT_PREFIX = "sport-data-"
const val SNAPSHOT_SUFFIX = ".zip"

fun snapshotName(createdAt: Long): String = "$SNAPSHOT_PREFIX$createdAt$SNAPSHOT_SUFFIX"

/** Time stamp from a snapshot file name, or null if the name is not a snapshot. */
fun snapshotTime(name: String): Long? =
    if (name.startsWith(SNAPSHOT_PREFIX) && name.endsWith(SNAPSHOT_SUFFIX))
        name.removePrefix(SNAPSHOT_PREFIX).removeSuffix(SNAPSHOT_SUFFIX).toLongOrNull()
    else null

data class RemoteFile(val id: String, val name: String, val size: Long, val sha256: String? = null)

/** Newest snapshot first. Files that are not snapshots are ignored. */
fun sortedSnapshots(files: List<RemoteFile>): List<Pair<RemoteFile, Long>> =
    files.mapNotNull { f -> snapshotTime(f.name)?.let { f to it } }.sortedByDescending { it.second }

/**
 * Which snapshots to delete: keep the [keepLatest] newest ones, and for anything
 * older keep the newest snapshot of each calendar month, so there is always a way back
 * to an old state even after many syncs.
 */
fun snapshotsToDelete(
    files: List<RemoteFile>,
    keepLatest: Int = 10,
    zone: TimeZone = TimeZone.getDefault(),
): List<RemoteFile> {
    val sorted = sortedSnapshots(files)
    val keptMonths = HashSet<Int>()
    val cal = Calendar.getInstance(zone)
    return sorted.withIndex().mapNotNull { (i, pair) ->
        val (file, time) = pair
        cal.timeInMillis = time
        val month = cal.get(Calendar.YEAR) * 12 + cal.get(Calendar.MONTH)
        val firstOfMonth = keptMonths.add(month)
        if (i < keepLatest || firstOfMonth) null else file
    }
}

data class LocalMedia(val path: String, val size: Long, val sha256: String)

// A legacy archive refers to the plain path. Never overwrite or shadow that revision.
fun LocalMedia.driveName() = "revisions/$sha256/$path"

fun RemoteFile.logicalMedia(): RemoteFile {
    if (sha256 == null) return this
    return copy(name = name.removePrefix("revisions/$sha256/"))
}

fun mediaSha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/** A retake can have the same name and length. A missing checksum cannot prove equality. */
private fun RemoteFile.matches(local: LocalMedia): Boolean =
    size == local.size && sha256 != null && sha256.equals(local.sha256, ignoreCase = true)

fun mediaToUpload(local: List<LocalMedia>, remote: List<RemoteFile>): List<LocalMedia> {
    val byPath = remote.groupBy { it.name }
    return local.filter { file -> byPath[file.path].orEmpty().none { it.matches(file) } }
}

/** During restore the snapshot determines which version belongs on this phone. */
fun mediaToDownload(remote: List<RemoteFile>, local: List<LocalMedia>): List<RemoteFile> {
    val byPath = local.associateBy { it.path }
    return remote.filter { file ->
        isSafeRelativePath(file.name) && byPath[file.name]?.let { file.matches(it) } != true
    }
}

/** Older copies of the same media path on Drive (left after a file was re-uploaded). */
fun duplicateMedia(remote: List<RemoteFile>, keepIds: Set<String>): List<RemoteFile> =
    remote.groupBy { it.name }.values.flatMap { same ->
        if (same.size < 2) emptyList()
        else {
            val keep = same.firstOrNull { it.id in keepIds } ?: same.first()
            same.filter { it.id != keep.id }
        }
    }

/** A path from a backup is only written if it cannot escape the app's folders. */
fun isSafeRelativePath(path: String): Boolean {
    if (path.isEmpty() || path.startsWith("/") || path.contains('\\') || path.contains('\u0000')) return false
    return path.split('/').none { it.isEmpty() || it == "." || it == ".." }
}

/** Human readable size, e.g. "12,3 МБ". */
fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes Б"
    val units = listOf("КБ", "МБ", "ГБ")
    var v = bytes / 1024.0
    var i = 0
    while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
    val s = if (v >= 100) "%.0f".format(v) else "%.1f".format(v)
    return s.replace('.', ',') + " " + units[i]
}
