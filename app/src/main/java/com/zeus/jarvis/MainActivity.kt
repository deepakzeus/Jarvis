package com.zeus.jarvis

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var tts: TextToSpeech
    private lateinit var log: TextView
    private lateinit var server: EditText
    private var recognizer: SpeechRecognizer? = null
    private val history = JSONArray()
    private var model = ""

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        tts = TextToSpeech(this, this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 64, 32, 32)
        }
        server = EditText(this).apply {
            hint = "PC address, space, API key"
            setText(getPreferences(0).getString("s", ""))
        }
        log = TextView(this).apply { textSize = 16f }
        val btn = Button(this).apply {
            text = "Talk to Jarvis"
            setOnClickListener { listen() }
        }
        root.addView(server)
        root.addView(btn)
        root.addView(ScrollView(this).apply { addView(log) },
            LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    override fun onInit(status: Int) {
        tts.language = Locale.getDefault()
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onError(id: String?) {}
            override fun onDone(id: String?) { runOnUiThread { listen() } }
        })
    }

    private fun add(s: String) { log.append(s + "\n\n") }

    private fun listen() {
        getPreferences(0).edit().putString("s", server.text.toString().trim()).apply()
        recognizer?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(res: Bundle) {
                val t = res.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull() ?: return
                ask(t)
            }
            override fun onError(e: Int) { add("(didn't hear anything, tap Talk)") }
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(p: Bundle?) {}
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
    }

    private fun ask(text: String) {
        add("You: $text")
        history.put(JSONObject().put("role", "user").put("content", text))
        thread {
            try {
                val base = server.text.toString().trim().substringBefore(' ').trimEnd('/')
                if (model.isEmpty()) {
                    model = JSONObject(http("$base/v1/models", null))
                        .getJSONArray("data").getJSONObject(0).getString("id")
                }
                val body = JSONObject().put("model", model)
                    .put("messages", history).put("stream", false)
                val out = JSONObject(http("$base/v1/chat/completions", body.toString()))
                val reply = out.getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").getString("content")
                history.put(JSONObject().put("role", "assistant").put("content", reply))
                runOnUiThread {
                    add("Jarvis: $reply")
                    tts.speak(reply, TextToSpeech.QUEUE_FLUSH, null, "reply")
                }
            } catch (e: Exception) {
                runOnUiThread { add("Error: ${e.message}") }
            }
        }
    }

    private fun http(url: String, body: String?): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 120000
        val key = server.text.toString().trim().substringAfter(' ', "").trim()
        if (key.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $key")
        if (body != null) {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    override fun onDestroy() {
        recognizer?.destroy()
        tts.shutdown()
        super.onDestroy()
    }
}
