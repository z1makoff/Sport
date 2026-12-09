package com.z1makoff.sport.body

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Spannable
import android.text.SpannableString
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import androidx.annotation.OptIn
import androidx.core.content.FileProvider
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.z1makoff.sport.core.SELFIE_CLIP_END_MS
import com.z1makoff.sport.core.SELFIE_CLIP_START_MS
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.time.LocalDate

sealed interface TimelapseState {
    data object Idle : TimelapseState
    data class Working(val percent: Int, val clips: Int) : TimelapseState
    data class Done(val file: File, val clips: Int) : TimelapseState
    data class Failed(val message: String) : TimelapseState
}

private val MONTHS_GEN = arrayOf("янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")
private fun label(d: LocalDate) = "${d.dayOfMonth} ${MONTHS_GEN[d.monthValue - 1]} ${d.year}"

/**
 * Glues the daily clips into one video: one second per day, 720×1280, the date on each clip,
 * no sound. Runs on the main looper (Media3 Transformer needs one) and keeps going if you
 * leave the screen; the result is written to cache and shared from there, not to the gallery.
 */
@OptIn(UnstableApi::class)
object TimelapseExporter {
    private val _state = MutableStateFlow<TimelapseState>(TimelapseState.Idle)
    val state: StateFlow<TimelapseState> = _state

    private var transformer: Transformer? = null
    private val handler = Handler(Looper.getMainLooper())

    fun reset() {
        if (_state.value !is TimelapseState.Working) _state.value = TimelapseState.Idle
    }

    fun cancel() {
        transformer?.cancel()
        transformer = null
        handler.removeCallbacksAndMessages(null)
        _state.value = TimelapseState.Idle
    }

    /** Must be called on the main thread. */
    fun start(context: Context, dates: List<LocalDate>, withDates: Boolean) {
        if (_state.value is TimelapseState.Working) return
        val app = context.applicationContext
        val clips = dates.filter { SelfieStore.video(app, it).exists() }
        if (clips.isEmpty()) {
            _state.value = TimelapseState.Failed("Нет видео за этот период")
            return
        }
        val outDir = File(app.cacheDir, "timelapse").apply { mkdirs() }
        outDir.listFiles()?.forEach { it.delete() }
        val out = File(outDir, "timelapse_${clips.first()}_${clips.last()}.mp4")

        val items = clips.map { date ->
            val media = MediaItem.Builder()
                .setUri(Uri.fromFile(SelfieStore.video(app, date)))
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(SELFIE_CLIP_START_MS)
                        .setEndPositionMs(SELFIE_CLIP_END_MS)
                        .build()
                )
                .build()
            val effects = buildList<Effect> {
                add(Presentation.createForWidthAndHeight(720, 1280, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
                if (withDates) add(OverlayEffect(listOf<TextureOverlay>(dateOverlay(label(date)))))
            }
            EditedMediaItem.Builder(media)
                .setRemoveAudio(true)
                .setEffects(Effects(emptyList(), effects))
                .build()
        }
        val composition = Composition.Builder(EditedMediaItemSequence(items)).build()

        val t = Transformer.Builder(app)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    handler.removeCallbacksAndMessages(null)
                    transformer = null
                    _state.value = TimelapseState.Done(out, clips.size)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    handler.removeCallbacksAndMessages(null)
                    transformer = null
                    _state.value = TimelapseState.Failed(exportException.message ?: "Не удалось собрать видео")
                }
            })
            .build()
        transformer = t
        _state.value = TimelapseState.Working(0, clips.size)
        t.start(composition, out.absolutePath)
        pollProgress(clips.size)
    }

    private fun pollProgress(clips: Int) {
        val holder = ProgressHolder()
        handler.post(object : Runnable {
            override fun run() {
                val t = transformer ?: return
                if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    _state.value = TimelapseState.Working(holder.progress, clips)
                }
                handler.postDelayed(this, 300)
            }
        })
    }

    private fun dateOverlay(text: String): TextOverlay {
        val s = SpannableString(text)
        s.setSpan(ForegroundColorSpan(Color.WHITE), 0, s.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(AbsoluteSizeSpan(52), 0, s.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        return TextOverlay.createStaticTextOverlay(
            s,
            OverlaySettings.Builder().setBackgroundFrameAnchor(0f, -0.85f).build(),
        )
    }

    fun share(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("video/mp4")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Таймлапс").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /**
     * Only the finished timelapse, and only when you press the button, goes to Movies/Sport.
     * Daily clips never do. Android 10+ only (older phones: use «Поделиться»).
     */
    fun saveToGallery(context: Context, file: File): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Sport")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        return try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } catch (_: Exception) {
            resolver.delete(uri, null, null)
            false
        }
    }
}
