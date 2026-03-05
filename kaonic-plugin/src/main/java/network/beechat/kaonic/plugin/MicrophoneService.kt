package network.beechat.kaonic.plugin

import android.Manifest
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Looper
import androidx.annotation.RequiresPermission
import java.util.concurrent.atomic.AtomicBoolean

class MicrophoneService(
    private val sampleRateHz: Int = 16_000,
    private val channelConfig: Int = AudioFormat.CHANNEL_IN_MONO,
    private val audioFormat: Int = AudioFormat.ENCODING_PCM_16BIT,
    private val audioSource: Int = MediaRecorder.AudioSource.MIC,
) {

    private val isListening = AtomicBoolean(false)
    private val stateLock = Any()
    @Volatile
    private var audioRecord: AudioRecord? = null
    @Volatile
    private var recordingThread: Thread? = null

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun startListening(onBytesCaptured: (ByteArray) -> Unit) {
        if (!isListening.compareAndSet(false, true)) return

        val minBufferSize = AudioRecord.getMinBufferSize(sampleRateHz, channelConfig, audioFormat)
        if (minBufferSize <= 0) {
            isListening.set(false)
            throw IllegalStateException("Unable to initialize microphone buffer")
        }

        val record = AudioRecord(
            audioSource,
            sampleRateHz,
            channelConfig,
            audioFormat,
            minBufferSize * 2,
        )

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            isListening.set(false)
            record.release()
            throw IllegalStateException("AudioRecord is not initialized")
        }

        synchronized(stateLock) {
            audioRecord = record
        }

        val worker = Thread {
            try {
                record.startRecording()
                val buffer = ByteArray(minBufferSize)

                while (isListening.get()) {
                    val read = record.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        onBytesCaptured(buffer.copyOf(read))
                    }
                }
            } finally {
                synchronized(stateLock) {
                    if (audioRecord === record) {
                        audioRecord = null
                    }
                    if (recordingThread === Thread.currentThread()) {
                        recordingThread = null
                    }
                }
                isListening.set(false)
                safeStopAndRelease(record)
            }
        }.apply {
            name = "MicrophoneServiceThread"
            isDaemon = true
            start()
        }

        synchronized(stateLock) {
            recordingThread = worker
        }
    }

    fun stopListening() {
        if (!isListening.getAndSet(false)) return

        val thread = synchronized(stateLock) {
            val currentThread = recordingThread
            recordingThread = null
            audioRecord?.let { requestStop(it) }
            currentThread
        }

        if (thread != null && thread !== Thread.currentThread() && Looper.myLooper() != Looper.getMainLooper()) {
            thread.join(500)
        }
    }

    fun isListening(): Boolean = isListening.get()

    fun close() {
        stopListening()
    }

    private fun requestStop(record: AudioRecord) {
        try {
            if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                record.stop()
            }
        } catch (_: IllegalStateException) {
        }
    }

    private fun safeStopAndRelease(record: AudioRecord) {
        try {
            if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                record.stop()
            }
        } catch (_: IllegalStateException) {
        } finally {
            record.release()
        }
    }
}