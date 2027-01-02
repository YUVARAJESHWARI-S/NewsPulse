package com.pycompany.newspulse

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.pycompany.newspulse.network.LiveVoice
import com.pycompany.newspulse.network.NewsPulseApi
import com.pycompany.newspulse.network.VoiceAssistant
import com.pycompany.newspulse.voice.VoiceOverlay
import java.util.Locale

class AIAssistantActivity : AppCompatActivity() {

    private lateinit var messageInput: EditText
    private lateinit var chatContainer: LinearLayout
    private lateinit var chatScrollView: ScrollView
    private lateinit var sendButton: TextView
    private lateinit var voiceButton: TextView
    private lateinit var voiceOverlay: VoiceOverlay

    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false
    private var statusView: TextView? = null

    private var voiceOpen = false
    private var live = false
    private var heardView: TextView? = null
    private var firstTurn = true
    private var unclearCount = 0
    private var replyView: TextView? = null
    private var replyFinished = false
    private var waitingSpeech = 0
    private var turn = 0

    private val micPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { allowed ->
        if (allowed) {
            openVoice()
        } else {
            Toast.makeText(this, "Microphone permission needed", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ai_assistant)

        // Status bar, camera, keyboard mela overlap aagaama irukka
        val root = findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        messageInput = findViewById(R.id.messageInput)
        chatContainer = findViewById(R.id.chatMessagesContainer)
        chatScrollView = findViewById(R.id.chatScrollView)
        sendButton = findViewById(R.id.sendButton)
        voiceButton = findViewById(R.id.voiceButton)

        textToSpeech = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
        }
        textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) = speechEnded(utteranceId)

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = speechEnded(utteranceId)
        })

        voiceOverlay = VoiceOverlay(this)
        voiceOverlay.visibility = View.GONE
        voiceOverlay.onClose = { closeVoice() }
        voiceOverlay.onOrbClick = { onOrbClick() }
        findViewById<ViewGroup>(android.R.id.content).addView(
            voiceOverlay,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        sendButton.setOnClickListener { sendMessage() }
        voiceButton.setOnClickListener { onVoiceClick() }
        findViewById<TextView>(R.id.closeAIButton).setOnClickListener { finish() }

        // Try asking buttons
        for (i in 2..4) {
            val suggestion = chatContainer.getChildAt(i) as TextView
            suggestion.setOnClickListener {
                if (sendButton.isEnabled) {
                    messageInput.setText(suggestion.text)
                    sendMessage()
                }
            }
        }
    }

    // ---------- Text chat ----------

    private fun sendMessage() {
        val message = messageInput.text.toString().trim()
        if (message.isEmpty()) {
            Toast.makeText(this, "Please enter a message", Toast.LENGTH_SHORT).show()
            return
        }

        textToSpeech?.stop()
        addMessage(message, true)
        messageInput.text.clear()
        setBusy(true)
        showStatus("Thinking...")

        NewsPulseApi.sendMessage(message) { reply, error ->
            if (isFinishing || isDestroyed) return@sendMessage
            hideStatus()
            setBusy(false)
            addMessage(reply ?: "Connection failed: ${error ?: "Unknown error"}", false)
        }
    }

    // ---------- Voice chat ----------

    private fun onVoiceClick() {
        if (!sendButton.isEnabled) return
        val permission = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
        if (permission == PackageManager.PERMISSION_GRANTED) {
            openVoice()
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun openVoice() {
        val keyboard = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        keyboard.hideSoftInputFromWindow(messageInput.windowToken, 0)
        voiceOpen = true
        firstTurn = true
        unclearCount = 0
        voiceOverlay.visibility = View.VISIBLE
        startLive()
    }

    private fun closeVoice() {
        voiceOpen = false
        live = false
        turn++
        LiveVoice.cancel()
        VoiceAssistant.cancel()
        textToSpeech?.stop()
        voiceOverlay.visibility = View.GONE
    }

    private fun onOrbClick() {
        when (voiceOverlay.mode) {
            VoiceOverlay.Mode.LISTENING -> if (live) LiveVoice.sendNow() else VoiceAssistant.stop()
            VoiceOverlay.Mode.SPEAKING -> if (live) LiveVoice.interrupt() else listen()
            VoiceOverlay.Mode.THINKING -> Unit
        }
    }

    // Real time voice. If it is not available, the older voice chat takes over.
    private fun startLive() {
        textToSpeech?.stop()
        heardView = null
        replyView = null
        live = true
        voiceOverlay.show(VoiceOverlay.Mode.THINKING, "Connecting...")

        LiveVoice.start(object : LiveVoice.Listener {
            override fun onReady() {
                voiceOverlay.show(VoiceOverlay.Mode.LISTENING, "Speak in any language")
            }

            override fun onHeard(text: String) {
                val current = heardView
                if (current != null) {
                    current.append(text)
                } else if (text.isNotBlank()) {
                    val added = addMessage(text.trimStart(), true)
                    heardView = added
                    // Your words can arrive after the reply has started
                    replyView?.let {
                        chatContainer.removeView(added)
                        chatContainer.addView(added, chatContainer.indexOfChild(it))
                    }
                }
            }

            override fun onSay(text: String) {
                val current = replyView
                if (current != null) {
                    current.append(text)
                    chatScrollView.post { chatScrollView.fullScroll(View.FOCUS_DOWN) }
                } else if (text.isNotBlank()) {
                    replyView = addMessage(text.trimStart(), false)
                }
                if (voiceOverlay.mode == VoiceOverlay.Mode.SPEAKING) showReply()
            }

            override fun onSpeaking() = showReply()

            override fun onTurnDone() {
                heardView = null
                replyView = null
                voiceOverlay.show(VoiceOverlay.Mode.LISTENING, "Speak in any language")
            }

            override fun onEnded(wasReady: Boolean) {
                live = false
                if (wasReady) closeVoice() else listen()
            }
        })
    }

    private fun showReply() {
        voiceOverlay.show(VoiceOverlay.Mode.SPEAKING, replyView?.text ?: "")
    }

    private fun listen(caption: String = "Speak in any language") {
        if (!voiceOpen) return
        var heardNothing = false
        turn++
        VoiceAssistant.cancel()
        textToSpeech?.stop()
        replyView = null
        replyFinished = false
        waitingSpeech = 0
        voiceOverlay.show(VoiceOverlay.Mode.LISTENING, caption)

        VoiceAssistant.start(object : VoiceAssistant.Listener {
            override fun onThinking() {
                voiceOverlay.show(VoiceOverlay.Mode.THINKING, "")
            }

            override fun onHeard(text: String) {
                heardNothing = text.none { it.isLetterOrDigit() }
                if (!heardNothing) {
                    unclearCount = 0
                    addMessage(text, true)
                    voiceOverlay.show(VoiceOverlay.Mode.THINKING, text)
                }
            }

            override fun onReply(text: String) {
                if (!heardNothing) {
                    replyView = addMessage(text, false)
                    voiceOverlay.show(VoiceOverlay.Mode.THINKING, text)
                }
            }

            override fun onSpeaking() {
                voiceOverlay.show(VoiceOverlay.Mode.SPEAKING, replyView?.text ?: "")
            }

            // Gemini voice limit mudinja phone voice pesum
            override fun onPhoneVoice() {
                val text = replyView?.text ?: return
                voiceOverlay.show(VoiceOverlay.Mode.SPEAKING, text)
                if (speak(text.toString())) waitingSpeech++
            }

            override fun onDone() {
                if (replyView == null) {
                    tryAgain()
                } else {
                    replyFinished = true
                    listenAgainIfReady()
                }
            }

            override fun onError(message: String) {
                addMessage(message, false)
                closeVoice()
            }

            override fun onSilence() {
                if (firstTurn) tryAgain() else closeVoice()
            }
        })
    }

    // Puriyala na error kaattama marupadiyum kekkum
    private fun tryAgain() {
        unclearCount++
        if (unclearCount < 3) {
            listen("I did not catch that. Please say it again.")
        } else {
            addMessage("I could not hear you. Please check the microphone.", false)
            closeVoice()
        }
    }

    private fun speechEnded(utteranceId: String?) {
        runOnUiThread {
            if (voiceOpen && utteranceId == "turn-$turn") {
                waitingSpeech--
                listenAgainIfReady()
            }
        }
    }

    // AI pesi mudichadhum mic thirumba on aagum
    private fun listenAgainIfReady() {
        if (!replyFinished || waitingSpeech > 0) return
        val current = turn
        firstTurn = false
        voiceOverlay.postDelayed({ if (voiceOpen && current == turn) listen() }, 400)
    }

    // Reply endha language-la irukko, andha voice-la pesum
    private fun speak(sentence: String): Boolean {
        val tts = textToSpeech
        if (tts == null || !ttsReady) {
            Toast.makeText(this, "Voice reply not ready", Toast.LENGTH_SHORT).show()
            return false
        }
        val language = when {
            sentence.any { it in '\u0B80'..'\u0BFF' } -> "ta-IN"
            sentence.any { it in '\u0900'..'\u097F' } -> "hi-IN"
            else -> "en-IN"
        }
        if (tts.setLanguage(Locale.forLanguageTag(language)) < TextToSpeech.LANG_AVAILABLE) {
            Toast.makeText(this, "$language voice not installed", Toast.LENGTH_LONG).show()
            return false
        }
        // Phone-la irukkura voices-la best quality edukkum
        val code = language.substringBefore("-")
        tts.voices
            ?.filter { it.locale.language == code && "notInstalled" !in it.features }
            ?.maxByOrNull { it.quality }
            ?.let { tts.setVoice(it) }

        val clean = sentence.replace("*", "").replace("#", "").take(3900)
        val result = tts.speak(clean, TextToSpeech.QUEUE_ADD, null, "turn-$turn")
        return result == TextToSpeech.SUCCESS
    }

    // ---------- Screen ----------

    private fun setBusy(busy: Boolean) {
        sendButton.isEnabled = !busy
        sendButton.alpha = if (busy) 0.5f else 1f
    }

    private fun showStatus(message: String) {
        hideStatus()
        statusView = addMessage(message, false).apply {
            setTypeface(null, Typeface.ITALIC)
        }
    }

    private fun hideStatus() {
        statusView?.let { chatContainer.removeView(it) }
        statusView = null
    }

    private fun addMessage(message: String, isUser: Boolean): TextView {
        val textView = TextView(this).apply {
            text = message
            textSize = 14f
            setTextColor(getColor(R.color.white))
            setPadding(30, 24, 30, 24)
            setBackgroundColor(
                getColor(if (isUser) R.color.royal_purple else R.color.card_bg)
            )
            layoutParams = LinearLayout.LayoutParams(
                if (isUser) ViewGroup.LayoutParams.WRAP_CONTENT
                else ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 20
                gravity = if (isUser) Gravity.END else Gravity.START
            }
        }
        chatContainer.addView(textView)
        chatScrollView.post { chatScrollView.fullScroll(View.FOCUS_DOWN) }
        return textView
    }

    override fun onStop() {
        closeVoice()
        super.onStop()
    }

    override fun onDestroy() {
        LiveVoice.cancel()
        VoiceAssistant.cancel()
        textToSpeech?.shutdown()
        super.onDestroy()
    }
}