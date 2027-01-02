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
import android.util.Log
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject

// Real time voice: mic sound goes out while you speak, AI voice comes back at once.
object LiveVoice {

    private const val MIC_RATE = 16000
    private const val VOICE_RATE = 24000

    interface Listener {
        fun onReady()
        fun onHeard(text: String)
        fun onSay(text: String)
        fun onSpeaking()
        fun onTurnDone()
        fun onEnded(wasReady: Boolean)
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var current: Call? = null

    // Mic sound level 0 to 1, for the animation
    @Volatile
    var level = 0f
        private set

    fun start(listener: Listener) {
        cancel()
        val call = Call(listener)
        current = call
        thread { call.connect() }
    }

    // Answer now, without waiting for silence
    fun sendNow() {
        current?.sendNow()
    }

    fun interrupt() {
        current?.interrupt()
    }

    fun cancel() {
        current?.close()
        current = null
        level = 0f
    }

    private class Call(private val listener: Listener) : WebSocketListener() {

        private val sounds = LinkedBlockingQueue<ByteArray>()

        @Volatile
        private var open = true

        @Volatile
        private var ready = false

        @Volatile
        private var speaking = false

        @Volatile
        private var turnFinished = false

        @Volatile
        private var skipReply = false

        @Volatile
        private var socket: WebSocket? = null

        private fun tell(action: () -> Unit) {
            mainHandler.post { if (open) action() }
        }

        fun connect() {
            val token = Backend.token()
            if (!open) return
            if (token == null) {
                end()
                return
            }
            val request = Request.Builder()
                .url(Backend.URL + "/api/live")
                .header("Authorization", "Bearer $token")
                .build()
            socket = client.newWebSocket(request, this)
            if (!open) socket?.cancel()
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val json = JSONObject(text)
            when {
                json.has("ready") -> if (!ready) {
                    ready = true
                    thread { record() }
                    thread { play() }
                    tell { listener.onReady() }
                }
                json.has("heard") -> tell { listener.onHeard(json.optString("heard")) }
                json.has("say") -> if (!skipReply) tell { listener.onSay(json.optString("say")) }
                json.has("interrupted") -> {
                    sounds.clear()
                    turnFinished = true
                }
                json.has("done") -> {
                    skipReply = false
                    turnFinished = true
                }
                json.has("error") -> Log.w("LiveVoice", json.optString("error"))
            }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            if (!skipReply) sounds.add(bytes.toByteArray())
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            end()
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            Log.w("LiveVoice", "Connection failed: ${response?.code} ${t.message}")
            end()
        }

        private fun end() {
            tell {
                val wasReady = ready
                close()
                listener.onEnded(wasReady)
            }
        }

        fun sendNow() {
            socket?.send("{\"sendNow\":true}")
        }

        fun interrupt() {
            if (!speaking) return
            skipReply = !turnFinished
            sounds.clear()
            turnFinished = true
        }

        fun close() {
            open = false
            sounds.clear()
            socket?.close(1000, null)
        }

        @SuppressLint("MissingPermission")
        private fun record() {
            var recorder: AudioRecord? = null
            try {
                val minimum = AudioRecord.getMinBufferSize(
                    MIC_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
                )
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    MIC_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    max(minimum, 6400)
                )
                check(recorder.state == AudioRecord.STATE_INITIALIZED) { "Microphone is not available" }
                recorder.startRecording()

                val samples = ShortArray(MIC_RATE / 10)
                while (open) {
                    val count = recorder.read(samples, 0, samples.size)
                    check(count > 0) { "Microphone stopped" }

                    // The AI must not hear its own voice from the speaker
                    val muted = speaking
                    val bytes = ByteArray(count * 2)
                    var sum = 0.0
                    if (!muted) {
                        for (i in 0 until count) {
                            val value = samples[i].toInt()
                            bytes[i * 2] = value.toByte()
                            bytes[i * 2 + 1] = (value shr 8).toByte()
                            sum += value.toDouble() * value
                        }
                    }
                    level = min(1.0, sqrt(sum / count) / 4000.0).toFloat()
                    socket?.send(bytes.toByteString())
                }
            } catch (e: Exception) {
                Log.e("LiveVoice", "Microphone failed", e)
                end()
            } finally {
                recorder?.release()
                level = 0f
            }
        }

        private fun play() {
            val minimum = AudioTrack.getMinBufferSize(
                VOICE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val track = AudioTrack.Builder()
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
                .setBufferSizeInBytes(max(minimum, 9600))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            try {
                track.play()
                var endTime = 0L
                while (open) {
                    val sound = sounds.poll(50, TimeUnit.MILLISECONDS)
                    if (sound != null) {
                        if (!speaking) {
                            speaking = true
                            tell { listener.onSpeaking() }
                        }
                        endTime = write(track, sound, endTime)
                    } else if (turnFinished) {
                        if (speaking) {
                            // Silence pushes the last words out of the buffer
                            endTime = write(track, ByteArray(9600), endTime)
                            while (open && SystemClock.elapsedRealtime() < endTime) Thread.sleep(20)
                            speaking = false
                        }
                        turnFinished = false
                        tell { listener.onTurnDone() }
                    }
                }
            } catch (e: Exception) {
                Log.e("LiveVoice", "Speaker failed", e)
                end()
            } finally {
                track.release()
            }
        }

        // Writes small pieces so that an interrupt stops the voice quickly
        private fun write(track: AudioTrack, sound: ByteArray, lastEnd: Long): Long {
            var endTime = lastEnd
            var offset = 0
            while (open && offset < sound.size) {
                val size = min(2400, sound.size - offset)
                endTime = max(endTime, SystemClock.elapsedRealtime()) + size * 1000L / (VOICE_RATE * 2)
                val written = track.write(sound, offset, size)
                if (written <= 0) break
                offset += written
            }
            return endTime
        }
    }
}
