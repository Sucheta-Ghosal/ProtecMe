package com.protecme.app.service

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Records microphone audio in fixed-length chunks (AAC inside an MP4/`.m4a` container)
 * for Active-Mode SOS evidence. Each finished chunk is handed back through [onChunk] so
 * the caller can upload it to the backend (POST /api/evidence/upload) and then delete it.
 *
 * The microphone can only be held by one client at a time, so the caller MUST stop any
 * voice-code detection (Vosk) before starting this recorder. Recording runs while the
 * SOS screen is in the foreground, which is the case during an emergency.
 */
class EvidenceRecorder(private val context: Context) {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var job: Job? = null

    @Volatile
    private var recorder: MediaRecorder? = null

    @Volatile
    private var running = false

    /**
     * @param chunkMs length of each recorded clip before it is flushed and uploaded.
     * @param onChunk called on a background thread with each completed `.m4a` file and its 1-based index.
     * @param onError called on a background thread when recording cannot start/continue.
     */
    fun start(
        chunkMs: Long = 10_000L,
        onChunk: (File, Int) -> Unit,
        onError: (String) -> Unit
    ) {
        if (running) return
        running = true
        job = scope.launch {
            var index = 1
            while (isActive && running) {
                val file = File(context.cacheDir, "evidence-${System.currentTimeMillis()}-$index.m4a")
                val rec = newRecorder(file)
                if (rec == null) {
                    onError("Audio recorder could not be created.")
                    break
                }
                recorder = rec
                var started = false
                try {
                    rec.prepare()
                    rec.start()
                    started = true
                    delay(chunkMs)
                } catch (c: CancellationException) {
                    // stop() was requested mid-chunk — discard the partial clip.
                    if (started) safeStopRelease(rec) else safeRelease(rec)
                    recorder = null
                    file.delete()
                    throw c
                } catch (e: Exception) {
                    onError(e.message ?: "Audio recording failed.")
                    safeRelease(rec)
                    recorder = null
                    file.delete()
                    break
                }

                // Chunk finished normally — close it and hand it off for upload.
                val ok = safeStopRelease(rec)
                recorder = null
                if (ok && file.exists() && file.length() > 0) {
                    onChunk(file, index)
                    index++
                } else {
                    file.delete()
                }
            }
        }
    }

    fun stop() {
        running = false
        job?.cancel()
        job = null
        recorder?.let { safeRelease(it) }
        recorder = null
    }

    private fun newRecorder(file: File): MediaRecorder? = try {
        val r = if (Build.VERSION.SDK_INT >= 31) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioEncodingBitRate(64_000)
        r.setAudioSamplingRate(44_100)
        r.setOutputFile(file.absolutePath)
        r
    } catch (_: Exception) {
        null
    }

    private fun safeStopRelease(rec: MediaRecorder): Boolean = try {
        rec.stop()
        rec.release()
        true
    } catch (_: Exception) {
        safeRelease(rec)
        false
    }

    private fun safeRelease(rec: MediaRecorder) {
        try {
            rec.release()
        } catch (_: Exception) {
        }
    }
}
