package com.z1makoff.sport.core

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

data class RemoteFile(val id: String, val name: String, val size: Long)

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

data class LocalMedia(val path: String, val size: Long)

/** Local media that Drive does not have yet, or has with a different size. */
fun mediaToUpload(local: List<LocalMedia>, remote: List<RemoteFile>): List<LocalMedia> {
    val remoteSizes = remote.associate { it.name to it.size }
    return local.filter { remoteSizes[it.path] != it.size }
}

/** Remote media that is missing on this phone, or differs in size. */
fun mediaToDownload(remote: List<RemoteFile>, local: List<LocalMedia>): List<RemoteFile> {
    val localSizes = local.associate { it.path to it.size }
    return remote.filter { isSafeRelativePath(it.name) && localSizes[it.name] != it.size }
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
