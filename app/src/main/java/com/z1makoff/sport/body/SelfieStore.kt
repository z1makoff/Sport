package com.z1makoff.sport.body

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/**
 * Daily selfie clips are kept only in the app's private storage (filesDir/selfies),
 * so they never show up in the phone gallery or Google Photos.
 * Uninstalling the app removes them.
 */
object SelfieStore {
    private fun dir(context: Context): File = File(context.filesDir, "selfies").apply { mkdirs() }

    fun video(context: Context, date: LocalDate): File = File(dir(context), "$date.mp4")
    fun thumb(context: Context, date: LocalDate): File = File(dir(context), "$date.jpg")

    /** Where the camera writes before you press «Сохранить». */
    fun draft(context: Context): File = File(context.cacheDir, "selfie-draft.mp4")

    /** Moves the draft into place for [date] and makes its thumbnail. */
    suspend fun keepDraft(context: Context, date: LocalDate): Boolean = withContext(Dispatchers.IO) {
        val src = draft(context)
        if (!src.exists() || src.length() == 0L) return@withContext false
        val dst = video(context, date)
        dst.delete()
        if (!src.renameTo(dst)) {
            src.copyTo(dst, overwrite = true)
            src.delete()
        }
        writeThumb(dst, thumb(context, date))
        true
    }

    suspend fun delete(context: Context, date: LocalDate) = withContext(Dispatchers.IO) {
        video(context, date).delete()
        thumb(context, date).delete()
    }

    /** A frame from the middle of the clip, so the gallery and the alignment ghost load fast. */
    private fun writeThumb(video: File, out: File) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(video.absolutePath)
            val frame = r.getFrameAtTime(700_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: r.frameAtTime ?: return
            val scaled = Bitmap.createScaledBitmap(frame, 360, (360f * frame.height / frame.width).toInt().coerceAtLeast(1), true)
            out.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        } catch (_: Exception) {
        } finally {
            r.release()
        }
    }
}
