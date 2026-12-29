package com.roa.tablethome

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Roa Tablet Home v1: pantalla principal propia de Roa para su Galaxy Tab A
 * 10.5 (SM-T597P, Android 10). Negro y dorado, reloj/fecha en espanol, clima
 * de Brooklyn (Open-Meteo, sin clave), botones de la barberia y asistente
 * Remy por voz (SpeechRecognizer + OpenAI gpt-4o-mini + TextToSpeech).
 *
 * La clave de OpenAI la pega Roa dentro de la app (Ajustes) y se guarda en
 * SharedPreferences. Nunca va clave en el codigo.
 */
class MainActivity : Activity() {

    private val gold = Color.parseColor("#D4AF37")
    private val goldLight = Color.parseColor("#F5D67B")
    private val black = Color.parseColor("#0A0A0A")
    private val panel = Color.parseColor("#161616")
    private val white = Color.WHITE
    private val gray = Color.parseColor("#B8B8B8")

    private lateinit var clockText: TextView
    private lateinit var dateText: TextView
    private lateinit var greetingText: TextView
    private lateinit var weatherText: TextView
    private lateinit var statusText: TextView
    private lateinit var faceView: RemyFaceView

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var recognizer: SpeechRecognizer? = null
    private var listening = false

    private val handler = Handler(Looper.getMainLooper())

    // Memoria de conversacion de la sesion: se manda a OpenAI en cada turno.
    private data class Turn(val role: String, val content: String)
    private val history = mutableListOf<Turn>()

    private val prefs by lazy { getSharedPreferences("roa_tablet_home", Context.MODE_PRIVATE) }

    private val clockTicker = object : Runnable {
        override fun run() {
            updateClock()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(buildUi())
        initTts()
        updateClock()
        handler.post(clockTicker)
        fetchWeather()
        // Saludo hablado opcional al abrir (se apaga en Ajustes).
        if (prefs.getBoolean(KEY_GREETING, true)) {
            handler.postDelayed({
                val saludo = greetingForHour() + ", Roa. Soy Remy, aqui estoy contigo."
                showStatus(saludo)
                speak(saludo)
            }, 1200L)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(clockTicker)
        recognizer?.destroy()
        recognizer = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------ UI

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun roundedBg(fill: Int, stroke: Int, radiusDp: Int = 18): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
            setStroke(dp(2), stroke)
        }
    }

    private fun label(text: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
    }

    private fun bigButton(text: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            this.text = text
            textSize = 20f
            setTextColor(goldLight)
            setTypeface(typeface, Typeface.BOLD)
            background = roundedBg(panel, gold)
            isAllCaps = false
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(0, dp(92), 1f).apply {
                setMargins(dp(6), dp(6), dp(6), dp(6))
            }
        }
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(black)
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }

        // Fila superior: reloj/fecha/saludo a la izquierda, clima a la derecha.
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val leftTop = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f)
        }
        greetingText = label("", 26f, gold, bold = true)
        clockText = label("--:--", 76f, white, bold = true)
        dateText = label("", 24f, gray)
        leftTop.addView(greetingText)
        leftTop.addView(clockText)
        leftTop.addView(dateText)

        val rightTop = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        rightTop.addView(label("ROA BARBER", 30f, gold, bold = true).apply { gravity = Gravity.END })
        weatherText = label("Brooklyn: cargando clima...", 22f, gray).apply { gravity = Gravity.END }
        rightTop.addView(weatherText)
        val settingsBtn = Button(this).apply {
            text = "Ajustes"
            textSize = 16f
            setTextColor(goldLight)
            background = roundedBg(panel, gold, 14)
            isAllCaps = false
            setOnClickListener { showSettings() }
        }
        rightTop.addView(settingsBtn)

        top.addView(leftTop)
        top.addView(rightTop)
        root.addView(top)

        // Centro: carita de Remy + texto de estado/conversacion.
        val center = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        faceView = RemyFaceView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(260), dp(260)).apply {
                setMargins(dp(8), dp(8), dp(20), dp(8))
            }
            setOnClickListener { onRemyPressed() }
        }
        statusText = label(
            "Toca a Remy o el boton REMY y hablame. Estoy aqui para ayudarte.",
            26f, white
        ).apply { setLineSpacing(0f, 1.25f) }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            addView(statusText)
        }
        center.addView(faceView)
        center.addView(scroll)
        root.addView(center)

        // Fila de botones grandes.
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(bigButton("Citas") {
            openFirstPackageOrUrl(
                listOf("com.squareup.appointments", "com.squareup.citas", "com.squareup"),
                "https://squareup.com/appointments"
            )
        })
        buttons.addView(bigButton("Agenda") {
            openFirstPackageOrUrl(
                listOf("com.google.android.calendar"),
                "https://calendar.google.com"
            )
        })
        buttons.addView(bigButton("Musica") {
            openFirstPackageOrUrl(
                listOf("com.google.android.apps.youtube.music"),
                "https://music.youtube.com"
            )
        })
        buttons.addView(bigButton("Tienda") {
            openUrl("https://roleveling.com")
        })
        buttons.addView(bigButton("REMY") { onRemyPressed() }.apply {
            setTextColor(black)
            background = roundedBg(gold, goldLight)
            textSize = 26f
        })
        root.addView(buttons)
        return root
    }

    private fun showStatus(text: String) {
        runOnUiThread { statusText.text = text }
    }

    private fun toast(text: String) {
        runOnUiThread { Toast.makeText(this, text, Toast.LENGTH_LONG).show() }
    }

    // ------------------------------------------------------- Reloj y clima

    private fun greetingForHour(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 5..11 -> "Buenos dias"
            in 12..18 -> "Buenas tardes"
            else -> "Buenas noches"
        }
    }

    private fun updateClock() {
        val now = Calendar.getInstance().time
        val es = Locale("es", "US")
        clockText.text = SimpleDateFormat("h:mm a", es).format(now)
        val date = SimpleDateFormat("EEEE, d 'de' MMMM 'de' yyyy", es).format(now)
        dateText.text = date.replaceFirstChar { it.uppercase(es) }
        greetingText.text = greetingForHour() + ", Roa"
    }

    private fun fetchWeather() {
        thread {
            try {
                // Brooklyn, NY. Open-Meteo no pide clave.
                val url = URL(
                    "https://api.open-meteo.com/v1/forecast?latitude=40.6782&longitude=-73.9442" +
                        "&current=temperature_2m,weather_code,wind_speed_10m" +
                        "&temperature_unit=fahrenheit&wind_speed_unit=mph" +
                        "&timezone=America%2FNew_York"
                )
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 10000
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val current = JSONObject(body).getJSONObject("current")
                val temp = current.optDouble("temperature_2m", Double.NaN)
                val wind = current.optDouble("wind_speed_10m", Double.NaN)
                val code = current.optInt("weather_code", -1)
                val desc = weatherDescription(code)
                val tempTxt = if (temp.isNaN()) "--" else temp.toInt().toString()
                val windTxt = if (wind.isNaN()) "" else " · viento ${wind.toInt()} mph"
                runOnUiThread {
                    weatherText.text = "Brooklyn: $tempTxt°F · $desc$windTxt"
                }
            } catch (e: Exception) {
                runOnUiThread { weatherText.text = "Brooklyn: clima no disponible" }
            }
        }
    }

    private fun weatherDescription(code: Int): String = when (code) {
        0 -> "despejado"
        1, 2 -> "parcialmente nublado"
        3 -> "nublado"
        45, 48 -> "niebla"
        51, 53, 55, 56, 57 -> "llovizna"
        61, 63, 65, 66, 67 -> "lluvia"
        71, 73, 75, 77 -> "nieve"
        80, 81, 82 -> "aguaceros"
        85, 86 -> "nevadas"
        95, 96, 99 -> "tormenta"
        else -> "clima variable"
    }

    // ------------------------------------------------------------- Abrir apps

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            toast("No encontre un navegador para abrir eso.")
        }
    }

    private fun openFirstPackageOrUrl(packages: List<String>, fallbackUrl: String) {
        for (pkg in packages) {
            val intent = packageManager.getLaunchIntentForPackage(pkg)
            if (intent != null) {
                try {
                    startActivity(intent)
                    return
                } catch (e: Exception) {
                    // sigue con el siguiente / fallback
                }
            }
        }
        openUrl(fallbackUrl)
    }

    // ------------------------------------------------------------------ Voz

    private fun initTts() {
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts?.setLanguage(Locale("es", "US"))
                if (result == TextToSpeech.LANG_MISSING_DATA ||
                    result == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    tts?.setLanguage(Locale("es", "ES"))
                }
                ttsReady = true
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        runOnUiThread { faceView.state = RemyFaceView.State.SPEAKING }
                    }
                    override fun onDone(utteranceId: String?) {
                        runOnUiThread {
                            if (!listening) faceView.state = RemyFaceView.State.IDLE
                        }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        runOnUiThread { faceView.state = RemyFaceView.State.IDLE }
                    }
                })
            }
        }
    }

    private fun speak(text: String) {
        if (!ttsReady) return
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "remy-${System.currentTimeMillis()}")
    }

    private fun onRemyPressed() {
        if (listening) {
            recognizer?.stopListening()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
            return
        }
        startListening()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC) {
            if (grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            ) {
                startListening()
            } else {
                showStatus("Necesito permiso del microfono para escucharte, Roa. " +
                    "Activalo en Ajustes de la tablet > Aplicaciones > Roa Tablet Home > Permisos.")
            }
        }
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showStatus("Esta tablet no tiene reconocimiento de voz disponible. " +
                "Instala o activa la app de Google y vuelve a intentar.")
            return
        }
        tts?.stop()
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    listening = true
                    faceView.state = RemyFaceView.State.LISTENING
                    showStatus("Te escucho, Roa...")
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    listening = false
                    faceView.state = RemyFaceView.State.THINKING
                }
                override fun onError(error: Int) {
                    listening = false
                    faceView.state = RemyFaceView.State.IDLE
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                            "No te escuche bien, Roa. Toca REMY y hablame otra vez."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                            "Falta el permiso del microfono, Roa."
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Sin internet no puedo escucharte bien, Roa. Revisa el Wi-Fi."
                        else -> "Algo fallo al escuchar (error $error). Intenta otra vez, Roa."
                    }
                    showStatus(msg)
                }
                override fun onResults(results: Bundle?) {
                    listening = false
                    val matches = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull()?.trim().orEmpty()
                    if (text.isEmpty()) {
                        faceView.state = RemyFaceView.State.IDLE
                        showStatus("No te escuche bien, Roa. Toca REMY y hablame otra vez.")
                    } else {
                        askRemy(text)
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    if (!partial.isNullOrBlank()) showStatus("Te escucho: $partial")
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-US")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "es-US")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            listening = false
            faceView.state = RemyFaceView.State.IDLE
            showStatus("No pude abrir el microfono, Roa. Intenta otra vez.")
        }
    }

    // ----------------------------------------------------------------- Remy

    private fun askRemy(userText: String) {
        val apiKey = prefs.getString(KEY_API, "")?.trim().orEmpty()
        showStatus("Tu: $userText\n\nRemy esta pensando...")
        faceView.state = RemyFaceView.State.THINKING
        if (apiKey.isEmpty()) {
            faceView.state = RemyFaceView.State.IDLE
            val msg = "Roa, todavia no tengo tu clave de OpenAI. " +
                "Toca Ajustes arriba a la derecha, pegala ahi y guardala. " +
                "Despues hablame otra vez."
            showStatus(msg)
            speak(msg)
            return
        }

        history.add(Turn("user", userText))
        // Mantener la memoria de la sesion acotada (ultimos 12 turnos).
        while (history.size > 12) history.removeAt(0)
        val turnsSnapshot = history.toList()

        thread {
            try {
                val reply = callOpenAi(apiKey, turnsSnapshot)
                history.add(Turn("assistant", reply))
                runOnUiThread {
                    showStatus("Tu: $userText\n\nRemy: $reply")
                    speak(reply)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    faceView.state = RemyFaceView.State.IDLE
                    val msg = "Roa, no pude conectarme. Revisa el Wi-Fi y que tu clave " +
                        "de OpenAI en Ajustes este bien pegada y con credito."
                    showStatus(msg)
                    speak(msg)
                }
            }
        }
    }

    private fun callOpenAi(apiKey: String, turns: List<Turn>): String {
        val messages = JSONArray()
        messages.put(
            JSONObject()
                .put("role", "system")
                .put(
                    "content",
                    "Eres Remy, la asistente personal de Roa, en la tablet de su barberia. " +
                        "Hablas en espanol, calida y con carino, corta y directa: maximo 2 o 3 " +
                        "frases, porque tu respuesta se lee en voz alta. A Roa siempre en " +
                        "masculino (tranquilo, listo). Conoces su mundo: Roa Barber en Brooklyn, " +
                        "su marca ROLEVELING, su musica y el gym. No inventes datos de su " +
                        "agenda, dinero o citas: si no lo sabes, dilo claro y ofrece ayudar. " +
                        "Sin listas largas ni simbolos raros."
                )
        )
        for (turn in turns) {
            messages.put(JSONObject().put("role", turn.role).put("content", turn.content))
        }
        val payload = JSONObject()
            .put("model", "gpt-4o-mini")
            .put("messages", messages)
            .put("temperature", 0.7)
            .put("max_tokens", 220)

        val conn = (URL("https://api.openai.com/v1/chat/completions")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 60000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }

        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = BufferedReader(InputStreamReader(stream, Charsets.UTF_8))
            .use { it.readText() }
        if (code !in 200..299) {
            throw RuntimeException("OpenAI HTTP $code")
        }
        val content = JSONObject(body)
            .getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .getString("content")
            .trim()
        if (content.isEmpty()) throw RuntimeException("Respuesta vacia")
        return content
    }

    // --------------------------------------------------------------- Ajustes

    private fun showSettings() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        container.addView(label(
            "Pega aqui tu clave de OpenAI. Se guarda solo en esta tablet.",
            16f, Color.BLACK
        ))
        val keyInput = EditText(this).apply {
            hint = "sk-..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString(KEY_API, ""))
            setSelection(text.length)
        }
        container.addView(keyInput)
        val greetingCheck = CheckBox(this).apply {
            text = "Saludo hablado al abrir"
            isChecked = prefs.getBoolean(KEY_GREETING, true)
            textSize = 16f
        }
        container.addView(greetingCheck)

        AlertDialog.Builder(this)
            .setTitle("Ajustes de Remy")
            .setView(container)
            .setPositiveButton("Guardar") { _, _ ->
                prefs.edit()
                    .putString(KEY_API, keyInput.text.toString().trim())
                    .putBoolean(KEY_GREETING, greetingCheck.isChecked)
                    .apply()
                toast("Guardado, Roa.")
                showStatus("Listo, Roa. Toca REMY y hablame.")
            }
            .setNeutralButton("Probar voz") { _, _ ->
                speak("Hola Roa, soy Remy. Mi voz esta funcionando bien.")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    companion object {
        private const val REQ_MIC = 7
        private const val KEY_API = "openai_api_key"
        private const val KEY_GREETING = "spoken_greeting"
    }
}
