package com.example.data.repository

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.audio.M4aCodec
import com.example.audio.NoiseAudioProcessor
import com.example.audio.NoiseProfiler
import com.example.audio.NoiseReductionLevel
import com.example.data.model.VideoPart
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private const val GALLERY_FOLDER = "Movies/SekaliTake"

/** Nama album sebelum aplikasi berganti nama. Videonya tetap harus muncul di riwayat. */
private const val OLD_GALLERY_FOLDER = "Movies/NaraStudio"

fun VideoPart.toMediaItem(): MediaItem = MediaItem.Builder()
    .setUri(Uri.fromFile(File(clipPath!!)))
    .setClippingConfiguration(
        MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs).build()
    )
    .build()

/** Menggabungkan klip menjadi satu MP4 1080p lalu menyimpannya ke Galeri. Klip asli tidak diubah. */
@OptIn(UnstableApi::class)
class VideoExporter(private val context: Context) {

    /** Harus dipanggil dari main thread, sesuai syarat Transformer. */
    suspend fun export(
        parts: List<VideoPart>, isLandscape: Boolean, title: String, noise: NoiseReductionLevel?, onProgress: (Float) -> Unit
    ): Uri {
        val items = parts.map { part ->
            val reducer = noise?.let { level -> noiseProfile(File(part.clipPath!!))?.let { NoiseAudioProcessor(it, level) } }
            EditedMediaItem.Builder(part.toMediaItem()).setEffects(Effects(listOfNotNull(reducer), emptyList())).build()
        }
        val (width, height) = if (isLandscape) 1920 to 1080 else 1080 to 1920
        val frame = Presentation.createForWidthAndHeight(width, height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
        val sequence = EditedMediaItemSequence.Builder(items).build()
        return run(Composition.Builder(sequence).setEffects(Effects(emptyList(), listOf(frame))).build(), title, MimeTypes.VIDEO_H264, onProgress)
    }

    /** Memasang [voice] ke video impor. Gambarnya disalin apa adanya, jadi cepat dan mutunya tidak turun. */
    suspend fun exportDub(source: File, voice: File, sourceVolume: Float, title: String, onProgress: (Float) -> Unit): Uri {
        fun composition(copyVideo: Boolean): Composition {
            val quieter = if (sourceVolume < 1f) ChannelMixingAudioProcessor().apply {
                for (n in 1..8) putChannelMixingMatrix(
                    ChannelMixingMatrix(n, n, FloatArray(n * n) { if (it / n == it % n) sourceVolume else 0f })
                )
            } else null
            val video = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(source)))
                .setRemoveAudio(sourceVolume == 0f)
                .setEffects(Effects(listOfNotNull(quieter), emptyList()))
                .build()
            val speech = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(voice))).build()
            return Composition.Builder(listOf(video, speech).map { EditedMediaItemSequence.Builder(listOf(it)).build() })
                .setTransmuxVideo(copyVideo)
                .build()
        }
        return try {
            run(composition(copyVideo = true), title, null, onProgress)
        } catch (e: IOException) {
            // Sebagian format kamera tidak bisa disalin langsung ke MP4, jadi gambarnya dibuat ulang
            run(composition(copyVideo = false), title, MimeTypes.VIDEO_H264, onProgress)
        }
    }

    private suspend fun run(composition: Composition, title: String, videoMime: String?, onProgress: (Float) -> Unit): Uri {
        val folder = File(context.cacheDir, "video").apply { mkdirs() }
        val output = File(folder, "SekaliTake_${System.currentTimeMillis()}.mp4")
        val finished = CompletableDeferred<Unit>()
        val transformer = Transformer.Builder(context)
            .apply { if (videoMime != null) setVideoMimeType(videoMime) }
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    finished.complete(Unit)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    finished.completeExceptionally(
                        IOException("Video gagal digabungkan (${exportException.errorCodeName})", exportException)
                    )
                }
            })
            .build()
        try {
            transformer.start(composition, output.path)
            val progress = ProgressHolder()
            while (!finished.isCompleted) {
                if (transformer.getProgress(progress) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(progress.progress / 100f)
                delay(200)
            }
            finished.await()
            return withContext(Dispatchers.IO) { publish(output, title) }
        } catch (t: Throwable) {
            transformer.cancel()
            output.delete()
            throw t
        }
    }

    /** Dipelajari dari klip utuh, karena jeda di ujung yang dipotong justru berisi noise murni. Null bila tidak ada. */
    private suspend fun noiseProfile(clip: File): FloatArray? = withContext(Dispatchers.Default) {
        NoiseProfiler().apply { M4aCodec.decode(clip, { ensureActive() }, {}) { feed(it, it.size) } }.buildProfile()
    }

    private fun publish(file: File, title: String): Uri {
        // shortcut: di Android 9 ke bawah video hanya bisa dibagikan, tambah izin penyimpanan bila ada yang butuh
        if (Build.VERSION.SDK_INT < 29) {
            return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "${title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, GALLERY_FOLDER)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Galeri tidak bisa ditulisi")
        try {
            resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
        file.delete()
        return uri
    }
}

data class MergedVideo(val uri: Uri, val title: String, val durationMs: Long, val createdAt: Long)

/** Riwayat dibaca langsung dari Galeri, jadi selalu cocok dengan video yang benar-benar masih ada. */
fun mergedVideos(context: Context): List<MergedVideo> {
    if (Build.VERSION.SDK_INT < 29) return emptyList()
    val columns = arrayOf(
        MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME,
        MediaStore.Video.Media.DURATION, MediaStore.Video.Media.DATE_ADDED
    )
    return context.contentResolver.query(
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI, columns,
        "${MediaStore.Video.Media.RELATIVE_PATH} IN (?, ?)", arrayOf("$GALLERY_FOLDER/", "$OLD_GALLERY_FOLDER/"),
        "${MediaStore.Video.Media.DATE_ADDED} DESC"
    )?.use { row ->
        List(row.count) {
            row.moveToNext()
            MergedVideo(
                ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, row.getLong(0)),
                row.getString(1).removeSuffix(".mp4"), row.getLong(2), row.getLong(3) * 1000
            )
        }
    }.orEmpty()
}
