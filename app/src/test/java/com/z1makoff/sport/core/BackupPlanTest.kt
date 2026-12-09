package com.z1makoff.sport.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class BackupPlanTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private fun at(y: Int, m: Int, d: Int, h: Int = 12): Long =
        Calendar.getInstance(utc).apply { clear(); set(y, m - 1, d, h, 0) }.timeInMillis
    private fun snap(t: Long) = RemoteFile("id$t", snapshotName(t), 100)

    @Test fun snapshotNames() {
        assertEquals(1234L, snapshotTime(snapshotName(1234)))
        assertNull(snapshotTime("photo.jpg"))
        assertNull(snapshotTime("sport-data-abc.zip"))
    }

    @Test fun newestFirst() {
        val files = listOf(snap(1), RemoteFile("x", "notes.txt", 1), snap(3), snap(2))
        assertEquals(listOf(3L, 2L, 1L), sortedSnapshots(files).map { it.second })
    }

    @Test fun keepsLatestAndOnePerMonth() {
        // 12 snapshots in December, 3 in November, 2 in October.
        val dec = (1..12).map { snap(at(2026, 12, it)) }
        val nov = listOf(snap(at(2026, 11, 3)), snap(at(2026, 11, 20)), snap(at(2026, 11, 28)))
        val oct = listOf(snap(at(2026, 10, 1)), snap(at(2026, 10, 5)))
        val deleted = snapshotsToDelete(dec + nov + oct, keepLatest = 10, zone = utc).map { it.name }.toSet()
        // December: newest 10 kept, the 2 oldest deleted (month already represented).
        assertTrue(snapshotName(at(2026, 12, 1)) in deleted)
        assertTrue(snapshotName(at(2026, 12, 2)) in deleted)
        // November and October: only the newest of each month survives.
        assertFalse(snapshotName(at(2026, 11, 28)) in deleted)
        assertTrue(snapshotName(at(2026, 11, 20)) in deleted)
        assertTrue(snapshotName(at(2026, 11, 3)) in deleted)
        assertFalse(snapshotName(at(2026, 10, 5)) in deleted)
        assertTrue(snapshotName(at(2026, 10, 1)) in deleted)
        assertEquals(5, deleted.size)
    }

    @Test fun fewSnapshotsAreNeverDeleted() {
        assertTrue(snapshotsToDelete(listOf(snap(1), snap(2)), zone = utc).isEmpty())
    }

    @Test fun mediaSyncBySize() {
        val local = listOf(LocalMedia("files/selfies/a.mp4", 10), LocalMedia("files/selfies/b.mp4", 20), LocalMedia("files/selfies/c.jpg", 5))
        val remote = listOf(
            RemoteFile("1", "files/selfies/a.mp4", 10),
            RemoteFile("2", "files/selfies/b.mp4", 19),
            RemoteFile("3", "files/selfies/old.mp4", 7),
            RemoteFile("4", "../evil", 1),
        )
        assertEquals(listOf("files/selfies/b.mp4", "files/selfies/c.jpg"), mediaToUpload(local, remote).map { it.path })
        assertEquals(listOf("2", "3"), mediaToDownload(remote, local).map { it.id })
    }

    @Test fun duplicatesKeepNewUpload() {
        val remote = listOf(RemoteFile("old", "files/a", 1), RemoteFile("new", "files/a", 2), RemoteFile("x", "files/b", 1))
        assertEquals(listOf("old"), duplicateMedia(remote, setOf("new")).map { it.id })
        assertEquals(listOf("new"), duplicateMedia(remote, emptySet()).map { it.id })
    }

    @Test fun safePaths() {
        assertTrue(isSafeRelativePath("files/selfies/2026-12-09.mp4"))
        assertFalse(isSafeRelativePath("../x"))
        assertFalse(isSafeRelativePath("/etc/passwd"))
        assertFalse(isSafeRelativePath("files//x"))
        assertFalse(isSafeRelativePath("files/./x"))
        assertFalse(isSafeRelativePath(""))
    }

    @Test fun bytes() {
        assertEquals("512 Б", formatBytes(512))
        assertEquals("1,5 КБ", formatBytes(1536))
        assertEquals("120 МБ", formatBytes(120L * 1024 * 1024))
    }
}
