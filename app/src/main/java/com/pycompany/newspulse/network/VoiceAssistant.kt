package com.pycompany.newspulse.network

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object VoiceAssistant {

    private const val VOICE_URL = Backend.URL + "/api/voice"
    private const val SAMPLE_RATE = 16000
    private const val VOICE_RATE = 24000
    private const val MAX_SECONDS = 20.0
    private const val WAIT_FOR_SPEECH_SECONDS = 9.0
    private const val SILENCE_SECONDS = 1.2

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var recording = false

    @Volatile
    private var session = 0

    // Mic sound level 0 to 1, voice animation-kku
    @Volatile
    var level = 0f
        private set

    @Volatile
    private var player: AudioTrack? = null

    @Volatile
    private var connection: HttpURLConnection? = null

    interface Listener {
        fun onThinking()
        fun onHeard(text: String)
        fun onReply(text: String)
        fun onSpeaking()
        fun onPhoneVoice()
        fun onDone()
        fun onError(message: String)
        fun onSilence()
    }

    // Pesi mudichitten nu solla
    fun stop() {
        recording = false
    }

    fun cancel() {
        session++
        recording = false
        level = 0f
        try {
            player?.pause()
            player?.flush()
        } catch (e: IllegalStateException) {
            // Already stopped
        }
        val open = connection
        connection = null
        if (open != null) Thread { open.disconnect() }.start()
    }

    fun start(listener: Listener) {
        val id = ++session
        recording = true

        fun tell(action: () -> Unit) {
            mainHandler.post { if (id == session) action() }
        }

        executor.execute {
            try {
                if (id != session) return@execute
                val sound = record(id)
                level = 0f
                if (id != session) return@execute
                if (sound == null) {
                    tell { listener.onSilence() }
                } else {
                    tell { listener.onThinking() }
                    val speaker = Speaker(id)
                    try {
                        send(toWav(sound), id) { json ->
                            when {
                                json.has("heard") ->
                                    tell { listener.onHeard(json.optString("heard")) }
                                json.has("say") ->
                                    tell { listener.onReply(json.optString("say")) }
                                json.has("audio") -> {
                                    if (!speaker.started) tell { listener.onSpeaking() }
                                    speaker.play(Base64.decode(json.optString("audio"), Base64.DEFAULT))
                                }
                                json.has("phone") -> tell { listener.onPhoneVoice() }
                                json.has("error") -> throw Exception(json.optString("error"))
                                json.has("done") -> {
                                    speaker.finish()
                                    tell { listener.onDone() }
                                }
                            }
                        }
                    } finally {
                        speaker.release()
                    }
                }
            } catch (e: Exception) {
                tell { listener.onError(e.message ?: "Unknown error") }
            } finally {
                level = 0f
            }
        }
    }

    // Gemini anuppura human voice-a play pannum
    private class Speaker(private val id: Int) {

        private val minimum = AudioTrack.getMinBufferSize(
            VOICE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        private val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(VOICE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(max(minimum, 24000))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        var started = false
            private set
        private var endTime = 0L

        fun play(sound: ByteArray) {
            if (!started) {
                started = true
                player = track
                track.play()
            }
            var offset = 0
            while (offset < sound.size && id == session) {
                val size = min(4800, sound.size - offset)
                val now = SystemClock.elapsedRealtime()
                endTime = max(endTime, now) + size * 1000L / (VOICE_RATE * 2)
                val written = track.write(sound, offset, size)
                if (written <= 0) break
                offset += written
            }
        }

        // Full-ah pesi mudikkura varaikkum wait pannum
        fun finish() {
            if (!started || id != session) return
            track.stop()
            while (id == session && SystemClock.elapsedRealtime() < endTime + 250) {
                Thread.sleep(50)
            }
        }

        fun release() {
            player = null
            track.release()
        }
    }

    @SuppressLint("MissingPermission")
    private fun record(id: Int): ByteArray? {
        val minimum = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            max(minimum, 8192)
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            throw Exception("Microphone is not available")
        }

        val output = ByteArrayOutputStream()
        val buffer = ShortArray(1600)
        var seconds = 0.0
        var silence = 0.0
        var voiced = 0.0
        var peak = 1
        var quietest = 2000.0

        try {
            recorder.startRecording()
            while (recording && id == session && seconds < MAX_SECONDS) {
                val count = recorder.read(buffer, 0, buffer.size)
                if (count <= 0) throw Exception("Microphone stopped")

                var sum = 0.0
                for (i in 0 until count) {
                    val value = buffer[i].toInt()
                    peak = max(peak, abs(value))
                    output.write(value and 0xFF)
                    output.write((value shr 8) and 0xFF)
                    sum += value.toDouble() * value
                }

                val volume = sqrt(sum / count)
                level = min(1.0, volume / 4000.0).toFloat()
                val duration = count.toDouble() / SAMPLE_RATE
                seconds += duration
                quietest = min(quietest, max(volume, 60.0))

                // Room sound-a vida konjam sathama irundha pechu
                if (volume > (quietest * 2.2).coerceIn(150.0, 1500.0)) {
                    voiced += duration
                    silence = 0.0
                } else {
                    silence += duration
                }

                // Chinna click sound-a pechu nu eduthukka koodaadhu
                val spoke = voiced >= 0.3
                if (spoke && silence > SILENCE_SECONDS) break
                if (!spoke && seconds > WAIT_FOR_SPEECH_SECONDS) break
            }
            recorder.stop()
        } finally {
            recorder.release()
        }

        // Circle click panni stop pannina udane anuppum
        val stoppedByUser = !recording && seconds > 0.6
        recording = false
        return if (voiced >= 0.1 || stoppedByUser) louder(output.toByteArray(), peak) else null
    }

    // Mic sound kammiya irundha perusa aakkum
    private fun louder(sound: ByteArray, peak: Int): ByteArray {
        val gain = min(8.0, 26000.0 / peak)
        if (gain <= 1.2) return sound
        val samples = ByteBuffer.wrap(sound).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until sound.size / 2) {
            samples.putShort(i * 2, (samples.getShort(i * 2) * gain).toInt().toShort())
        }
        return sound
    }

    private fun toWav(sound: ByteArray): ByteArray {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray())
        header.putInt(36 + sound.size)
        header.put("WAVEfmt ".toByteArray())
        header.putInt(16)
        header.putShort(1.toShort())
        header.putShort(1.toShort())
        header.putInt(SAMPLE_RATE)
        header.putInt(SAMPLE_RATE * 2)
        header.putShort(2.toShort())
        header.putShort(16.toShort())
        header.put("data".toByteArray())
        header.putInt(sound.size)
        return header.array() + sound
    }

    private fun send(wav: ByteArray, id: Int, onLine: (JSONObject) -> Unit) {
        val http = URL(VOICE_URL).openConnection() as HttpURLConnection
        connection = http
        try {
            http.requestMethod = "POST"
            Backend.authorize(http)
            http.connectTimeout = 10000
            http.readTimeout = 90000
            http.doOutput = true
            http.setRequestProperty("Content-Type", "audio/wav")
            http.outputStream.use { it.write(wav) }

            val code = http.responseCode
            if (code == 404) throw Exception("Voice route missing. Restart the backend.")
            if (code !in 200..299) {
                val body = http.errorStream?.bufferedReader()?.use { it.readText() } ?: "{}"
                throw Exception(JSONObject(body).optString("reply", "Server error $code"))
            }

            http.inputStream.bufferedReader().use { reader ->
                while (id == session) {
                    val line = reader.readLine() ?: break
                    if (line.isNotBlank()) onLine(JSONObject(line))
                }
            }
        } finally {
            http.disconnect()
        }
    }
}