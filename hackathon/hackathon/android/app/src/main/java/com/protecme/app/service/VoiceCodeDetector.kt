package com.protecme.app.service

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Offline voice-code detection using Vosk (no API key, no usage limits).
 *
 * On first use it downloads the small English model (~40 MB) into app storage and caches it.
 * Recognition is restricted to a one-phrase grammar (the user's selected voice code) so it is
 * accurate and light. When the phrase is heard, [onDetected] fires on the main thread.
 */
class VoiceCodeDetector(private val context: Context) {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val main = Handler(Looper.getMainLooper())

    private var audioRecord: AudioRecord? = null

    @Volatile
    private var running = false

    /**
     * Starts ONE microphone capture (16 kHz mono PCM) and fans the same audio out to:
     *  1) the Vosk recognizer for voice-code detection, and
     *  2) fixed-length WAV chunks handed back via [onChunk] for backend upload.
     *
     * This single-capturer design is what lets voice detection and evidence recording run at
     * the same time without fighting over the mic. Runs from a foreground service so it keeps
     * going in the background / with the screen off.
     *
     * @param chunkMs length of each evidence chunk before it is flushed to [onChunk].
     * @param onChunk called on a background thread with each finished `.wav` file. Pass null to
     *               only detect the voice code without recording.
     */
    @SuppressLint("MissingPermission") // PowerButtonService verifies RECORD_AUDIO before calling
    fun start(
        phrase: String,
        onDetected: () -> Unit,
        onLog: (String) -> Unit,
        chunkMs: Long = 10_000L,
        onChunk: ((File) -> Unit)? = null
    ) {
        if (running) return
        running = true
        scope.launch {
            var m: Model? = null
            var rec: Recognizer? = null
            try {
                val modelPath = ensureModel(onLog)
                if (modelPath == null) {
                    running = false
                    onLog("Voice model unavailable — voice code disabled.")
                    return@launch
                }
                if (!running) return@launch

                val target = phrase.trim().lowercase()
                val grammar = JSONArray(listOf(target, "[unk]")).toString()

                val model = Model(modelPath)
                m = model
                val recognizer = Recognizer(model, SAMPLE_RATE.toFloat(), grammar)
                rec = recognizer

                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBuf <= 0) {
                    running = false
                    onLog("Microphone buffer unavailable — recording disabled.")
                    return@launch
                }
                val record = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuf, SAMPLE_RATE * 2)
                )
                if (record.state != AudioRecord.STATE_INITIALIZED) {
                    record.release()
                    running = false
                    onLog("Microphone unavailable — it may be in use by another app.")
                    return@launch
                }
                audioRecord = record
                record.startRecording()
                onLog("Listening for \"$phrase\" + recording evidence in ${chunkMs / 1000}s chunks")

                val readBuf = ByteArray(4096)
                val bytesPerChunk = SAMPLE_RATE * 2 * (chunkMs / 1000L).toInt() // 16-bit mono PCM
                var chunkOut: FileOutputStream? = null
                var chunkFile: File? = null
                var chunkBytes = 0

                fun openChunk() {
                    if (onChunk == null) return
                    val f = File(context.cacheDir, "evidence-${System.currentTimeMillis()}.wav")
                    chunkFile = f
                    chunkOut = FileOutputStream(f).apply { write(ByteArray(WAV_HEADER_SIZE)) }
                    chunkBytes = 0
                }

                fun closeChunk() {
                    val out = chunkOut ?: return
                    val f = chunkFile
                    try { out.flush(); out.close() } catch (_: Exception) {}
                    chunkOut = null
                    chunkFile = null
                    if (f != null && chunkBytes > 0) {
                        writeWavHeader(f, chunkBytes)
                        onChunk?.invoke(f)
                    } else {
                        f?.delete()
                    }
                    chunkBytes = 0
                }

                openChunk()
                while (running) {
                    val n = record.read(readBuf, 0, readBuf.size)
                    if (n <= 0) continue
                    // 1) feed the same audio to the voice-code recognizer
                    if (recognizer.acceptWaveForm(readBuf, n)) {
                        matchPhrase(recognizer.result, "text", target, onDetected)
                    } else {
                        matchPhrase(recognizer.partialResult, "partial", target, onDetected)
                    }
                    // 2) tee the same audio into the current evidence chunk
                    if (onChunk != null) {
                        chunkOut?.write(readBuf, 0, n)
                        chunkBytes += n
                        if (chunkBytes >= bytesPerChunk) {
                            closeChunk()
                            openChunk()
                        }
                    }
                }
                closeChunk()
            } catch (e: Exception) {
                onLog("Voice/recording failed: ${e.message}")
            } finally {
                cleanupAudio()
                try { rec?.close() } catch (_: Exception) {}
                try { m?.close() } catch (_: Exception) {}
            }
        }
    }

    private fun matchPhrase(hypothesis: String?, key: String, target: String, onDetected: () -> Unit) {
        if (hypothesis == null) return
        val text = try {
            JSONObject(hypothesis).optString(key, "")
        } catch (_: Exception) {
            ""
        }
        if (text.isNotEmpty() && text.lowercase().contains(target)) {
            main.post { onDetected() }
        }
    }

    fun stop() {
        running = false
        // Unblock the read loop; the recording coroutine releases AudioRecord and closes the
        // recognizer + model in its finally block.
        try { audioRecord?.stop() } catch (_: Exception) {}
    }

    private fun cleanupAudio() {
        val r = audioRecord
        audioRecord = null
        try {
            if (r != null && r.recordingState == AudioRecord.RECORDSTATE_RECORDING) r.stop()
        } catch (_: Exception) {}
        try { r?.release() } catch (_: Exception) {}
    }

    /** Back-patches a 44-byte PCM WAV header onto a finished chunk file. */
    private fun writeWavHeader(file: File, dataBytes: Int) {
        val channels = 1
        val bitsPerSample = 16
        val byteRate = SAMPLE_RATE * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val h = ByteArray(WAV_HEADER_SIZE)
        fun le32(off: Int, v: Int) {
            h[off] = (v and 0xff).toByte()
            h[off + 1] = ((v shr 8) and 0xff).toByte()
            h[off + 2] = ((v shr 16) and 0xff).toByte()
            h[off + 3] = ((v shr 24) and 0xff).toByte()
        }
        fun le16(off: Int, v: Int) {
            h[off] = (v and 0xff).toByte()
            h[off + 1] = ((v shr 8) and 0xff).toByte()
        }
        fun ascii(off: Int, s: String) { for (i in s.indices) h[off + i] = s[i].code.toByte() }
        ascii(0, "RIFF"); le32(4, 36 + dataBytes); ascii(8, "WAVE")
        ascii(12, "fmt "); le32(16, 16); le16(20, 1); le16(22, channels)
        le32(24, SAMPLE_RATE); le32(28, byteRate); le16(32, blockAlign); le16(34, bitsPerSample)
        ascii(36, "data"); le32(40, dataBytes)
        try {
            RandomAccessFile(file, "rw").use { raf -> raf.seek(0); raf.write(h) }
        } catch (_: Exception) {}
    }

    /** Returns the path to a ready Vosk model, downloading + unzipping it once if needed. */
    private fun ensureModel(onLog: (String) -> Unit): String? {
        val root = File(context.filesDir, "voskmodel")
        val modelDir = File(root, MODEL_FOLDER)
        if (File(modelDir, "conf").exists()) return modelDir.absolutePath

        return try {
            onLog("Downloading voice model (~40 MB, one time)...")
            root.mkdirs()
            val zipFile = File(context.cacheDir, "vosk-model.zip")

            val conn = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 60000
                instanceFollowRedirects = true
            }
            conn.inputStream.use { input ->
                FileOutputStream(zipFile).use { output -> input.copyTo(output, 64 * 1024) }
            }
            conn.disconnect()

            unzip(zipFile, root)
            zipFile.delete()

            if (File(modelDir, "conf").exists()) {
                onLog("Voice model ready.")
                modelDir.absolutePath
            } else {
                onLog("Voice model unpacked but invalid.")
                null
            }
        } catch (e: Exception) {
            onLog("Voice model download failed: ${e.message}")
            null
        }
    }

    private fun unzip(zip: File, targetDir: File) {
        ZipInputStream(zip.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val outFile = File(targetDir, entry.name)
                // Guard against zip-slip
                if (!outFile.canonicalPath.startsWith(targetDir.canonicalPath + File.separator)) {
                    throw SecurityException("Bad zip entry: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos -> zis.copyTo(fos, 64 * 1024) }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    companion object {
        private const val SAMPLE_RATE = 16000
        private const val WAV_HEADER_SIZE = 44
        private const val MODEL_FOLDER = "vosk-model-small-en-us-0.15"
        private const val MODEL_URL =
            "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
    }
}
