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
 * Roa Tablet Home v2: pantalla principal propia de Roa para su Galaxy Tab A
 * 10.5 (SM-T597P, Android 10). Negro y dorado futurista, reloj/fecha en
 * espanol, clima de Brooklyn (Open-Meteo, sin clave), botones solo de
 * barberia (Citas, Agenda, REMY) y asistente Remy por voz en modo llamada
 * continuo: un toque y se queda en linea hablando corrido hasta colgar
 * (SpeechRecognizer + OpenAI gpt-4o-mini + TextToSpeech).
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
    private lateinit var callIndicator: TextView
    private lateinit var remyButton: Button
    private lateinit var faceView: RemyFaceView

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var recognizer: SpeechRecognizer? = null
    private var listening = false

    // Modo llamada continuo: true desde que Roa toca REMY hasta que cuelga.
    private var callMode = false
    private var speaking = false
    private var errorStreak = 0
    private var pendingListen: Runnable? = null
    private var notesDialog: AlertDialog? = null
    // Borrado por voz esperando confirmacion hablada ("si" / "no").
    private var pendingDeleteId: Long? = null
    private var pendingDeleteAll = false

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

    override fun onPause() {
        super.onPause()
        // Si Roa sale de la app o se apaga la pantalla, se cuelga la llamada
        // para no dejar el microfono abierto en segundo plano.
        if (callMode) endCall(showMessage = false)
    }

    override fun onDestroy() {
        cancelPendingListen()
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
            layoutParams = LinearLayout.LayoutParams(dp(310), dp(310)).apply {
                setMargins(dp(8), dp(8), dp(20), dp(8))
            }
            setOnClickListener { onRemyPressed() }
        }
        statusText = label(
            "Toca a Remy o el boton REMY y entramos en llamada. " +
                "Me quedo en linea hablando contigo hasta que cuelgues.",
            26f, white
        ).apply { setLineSpacing(0f, 1.25f) }
        callIndicator = label("", 20f, goldLight, bold = true)
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
            addView(statusText)
        }
        val rightCenter = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            addView(callIndicator)
            addView(scroll)
        }
        center.addView(faceView)
        center.addView(rightCenter)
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
        buttons.addView(bigButton("Notas") { showNotes() })
        remyButton = bigButton("REMY") { onRemyPressed() }.apply {
            setTextColor(black)
            background = roundedBg(gold, goldLight)
            textSize = 26f
        }
        buttons.addView(remyButton)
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
                        runOnUiThread {
                            speaking = true
                            faceView.state = RemyFaceView.State.SPEAKING
                            updateCallIndicator()
                        }
                    }
                    override fun onDone(utteranceId: String?) {
                        runOnUiThread { onSpeechFinished() }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        runOnUiThread { onSpeechFinished() }
                    }
                })
            }
        }
    }

    private fun speak(text: String) {
        if (!ttsReady) {
            speaking = false
            if (callMode) scheduleListen(600L)
            return
        }
        // Nunca escuchamos mientras Remy habla: asi no se oye a si misma.
        cancelPendingListen()
        if (listening) {
            try { recognizer?.cancel() } catch (e: Exception) { /* sin efecto */ }
            listening = false
        }
        speaking = true
        faceView.state = RemyFaceView.State.SPEAKING
        updateCallIndicator()
        val result = tts?.speak(
            text, TextToSpeech.QUEUE_FLUSH, null, "remy-${System.currentTimeMillis()}"
        )
        if (result == TextToSpeech.ERROR) onSpeechFinished()
    }

    /** Termino de hablar: en modo llamada vuelve a escuchar sola. */
    private fun onSpeechFinished() {
        speaking = false
        if (callMode) {
            faceView.state = RemyFaceView.State.LISTENING
            updateCallIndicator()
            scheduleListen(400L)
        } else if (!listening) {
            faceView.state = RemyFaceView.State.IDLE
            updateCallIndicator()
        }
    }

    // ---------------------------------------------------- Modo llamada

    private fun onRemyPressed() {
        if (callMode) {
            endCall(showMessage = true)
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
            return
        }
        startCall()
    }

    private fun startCall() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showStatus("Esta tablet no tiene reconocimiento de voz disponible. " +
                "Instala o activa la app de Google y vuelve a intentar.")
            return
        }
        callMode = true
        errorStreak = 0
        remyButton.text = "COLGAR"
        remyButton.setTextColor(white)
        remyButton.background = roundedBg(Color.parseColor("#7A1616"), Color.parseColor("#E04848"))
        faceView.state = RemyFaceView.State.LISTENING
        updateCallIndicator()
        val apiKey = prefs.getString(KEY_API, "")?.trim().orEmpty()
        if (apiKey.isEmpty()) {
            val msg = "Roa, todavia no tengo tu clave de OpenAI. " +
                "Toca Ajustes arriba a la derecha, pegala ahi y guardala. " +
                "Despues tocame otra vez y entramos en llamada."
            showStatus(msg)
            // callMode sigue activo solo para que hable; al terminar cuelga.
            callMode = false
            remyButton.text = "REMY"
            remyButton.setTextColor(black)
            remyButton.background = roundedBg(gold, goldLight)
            speak(msg)
            return
        }
        showStatus("En llamada contigo, Roa. Hablame, te escucho...")
        scheduleListen(250L)
    }

    private fun endCall(showMessage: Boolean) {
        callMode = false
        speaking = false
        listening = false
        errorStreak = 0
        cancelPendingListen()
        try { recognizer?.cancel() } catch (e: Exception) { /* sin efecto */ }
        tts?.stop()
        faceView.state = RemyFaceView.State.IDLE
        remyButton.text = "REMY"
        remyButton.setTextColor(black)
        remyButton.background = roundedBg(gold, goldLight)
        updateCallIndicator()
        if (showMessage) {
            showStatus("Llamada terminada, Roa. Tocame cuando quieras hablar otra vez.")
        }
    }

    private fun updateCallIndicator() {
        callIndicator.text = when {
            !callMode -> ""
            speaking -> "● EN LLAMADA · REMY HABLANDO · toca COLGAR para terminar"
            listening -> "● EN LLAMADA · ESCUCHANDO · toca COLGAR para terminar"
            else -> "● EN LLAMADA · toca COLGAR para terminar"
        }
        callIndicator.setTextColor(
            if (listening) Color.parseColor("#5BE37A") else goldLight
        )
    }

    private fun cancelPendingListen() {
        pendingListen?.let { handler.removeCallbacks(it) }
        pendingListen = null
    }

    /** Programa la proxima escucha del bucle, sin duplicar ni saturar. */
    private fun scheduleListen(delayMs: Long) {
        if (!callMode) return
        cancelPendingListen()
        val runnable = Runnable {
            pendingListen = null
            if (callMode && !listening && !speaking) startListening()
        }
        pendingListen = runnable
        handler.postDelayed(runnable, delayMs)
    }

    private fun isHangupPhrase(text: String): Boolean {
        val clean = normalize(text)
        return clean == "adios" || clean.startsWith("adios ") ||
            clean.contains("cuelga") || clean.contains("termina la llamada") ||
            clean.contains("cierra la llamada") || clean == "hasta luego" ||
            clean.startsWith("hasta luego")
    }

    private fun normalize(text: String): String {
        return text.lowercase(Locale("es", "US"))
            .replace("á", "a").replace("é", "e").replace("í", "i")
            .replace("ó", "o").replace("ú", "u").replace("ü", "u")
            .replace(Regex("[^a-z0-9ñ ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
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
                startCall()
            } else {
                showStatus("Necesito permiso del microfono para escucharte, Roa. " +
                    "Activalo en Ajustes de la tablet > Aplicaciones > Roa Tablet Home > Permisos.")
            }
        }
    }

    private fun startListening() {
        if (!callMode || listening || speaking) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            endCall(showMessage = false)
            showStatus("Esta tablet no tiene reconocimiento de voz disponible. " +
                "Instala o activa la app de Google y vuelve a intentar.")
            return
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    listening = true
                    faceView.state = RemyFaceView.State.LISTENING
                    updateCallIndicator()
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    listening = false
                    if (callMode) {
                        faceView.state = RemyFaceView.State.THINKING
                        updateCallIndicator()
                    }
                }
                override fun onError(error: Int) {
                    listening = false
                    if (!callMode) return
                    // En llamada no salimos por un error: reintentamos escuchar.
                    errorStreak++
                    when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            endCall(showMessage = false)
                            showStatus("Falta el permiso del microfono, Roa. " +
                                "Activalo en Ajustes de la tablet > Aplicaciones > " +
                                "Roa Tablet Home > Permisos.")
                        }
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                            // Silencio normal en llamada: seguir escuchando.
                            if (errorStreak >= 4) {
                                showStatus("Sigo en linea contigo, Roa. " +
                                    "Hablame cuando quieras o toca COLGAR.")
                                errorStreak = 0
                            }
                            faceView.state = RemyFaceView.State.LISTENING
                            updateCallIndicator()
                            scheduleListen(500L)
                        }
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                            showStatus("Se fue el internet un momento, Roa. " +
                                "Sigo en linea, reintentando...")
                            faceView.state = RemyFaceView.State.THINKING
                            updateCallIndicator()
                            scheduleListen(3000L)
                        }
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                            scheduleListen(900L)
                        }
                        else -> {
                            faceView.state = RemyFaceView.State.LISTENING
                            updateCallIndicator()
                            scheduleListen(1200L)
                        }
                    }
                }
                override fun onResults(results: Bundle?) {
                    listening = false
                    if (!callMode) return
                    val matches = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull()?.trim().orEmpty()
                    if (text.isEmpty()) {
                        faceView.state = RemyFaceView.State.LISTENING
                        updateCallIndicator()
                        scheduleListen(500L)
                    } else {
                        errorStreak = 0
                        handleUserSpeech(text)
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    if (!partial.isNullOrBlank() && callMode) {
                        showStatus("Te escucho: $partial")
                    }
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
            // Pausas naturales sin cortar la frase a la mitad.
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 800L)
        }
        try {
            listening = true
            faceView.state = RemyFaceView.State.LISTENING
            updateCallIndicator()
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            listening = false
            if (callMode) scheduleListen(1200L)
        }
    }

    // ------------------------------------------- Guardado persistente local
    // Agenda/notas/recordatorios/clientes de Roa: JSON en SharedPreferences,
    // sobrevive al cerrar la app. Sin librerias externas.

    private data class SavedNote(val id: Long, val text: String, val ts: Long)

    private fun loadNotes(): MutableList<SavedNote> {
        val raw = prefs.getString(KEY_NOTES, "[]") ?: "[]"
        val list = mutableListOf<SavedNote>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    SavedNote(
                        obj.optLong("id", i.toLong()),
                        obj.optString("text", ""),
                        obj.optLong("ts", 0L)
                    )
                )
            }
        } catch (e: Exception) {
            // JSON corrupto: empezamos limpio sin tumbar la app.
        }
        return list.filter { it.text.isNotBlank() }.toMutableList()
    }

    private fun saveNotes(notes: List<SavedNote>) {
        val arr = JSONArray()
        for (note in notes) {
            arr.put(
                JSONObject()
                    .put("id", note.id)
                    .put("text", note.text)
                    .put("ts", note.ts)
            )
        }
        prefs.edit().putString(KEY_NOTES, arr.toString()).apply()
    }

    private fun addNote(text: String): SavedNote {
        val notes = loadNotes()
        val note = SavedNote(System.currentTimeMillis(), text.trim(), System.currentTimeMillis())
        notes.add(note)
        saveNotes(notes)
        return note
    }

    private fun notesContextForAi(): String {
        val notes = loadNotes()
        if (notes.isEmpty()) return "Roa no tiene nada guardado todavia en su agenda/notas."
        val sb = StringBuilder("Lo que Roa tiene guardado en la tablet (agenda, notas, ")
        sb.append("recordatorios, clientes). Usalo para responder sabiendo su agenda:\n")
        for ((index, note) in notes.takeLast(40).withIndex()) {
            sb.append(index + 1).append(". ").append(note.text).append("\n")
            if (sb.length > 3500) break
        }
        return sb.toString()
    }

    private fun speakAndShow(text: String) {
        showStatus(text)
        speak(text)
    }

    // ------------------------------------------ Control total por voz
    // Comandos locales de la app ANTES de mandar a OpenAI. Lo que no sea
    // comando va a OpenAI como conversacion. Remy confirma hablando.

    private fun handleUserSpeech(userText: String) {
        val clean = normalize(userText)

        // Confirmacion hablada de borrado pendiente.
        if (pendingDeleteAll || pendingDeleteId != null) {
            when {
                clean == "si" || clean.startsWith("si ") || clean.contains("confirmo") ||
                    clean.contains("borralo") || clean.contains("dale") -> {
                    if (pendingDeleteAll) {
                        saveNotes(emptyList())
                        pendingDeleteAll = false
                        speakAndShow("Listo, Roa. Borré todo lo guardado.")
                    } else {
                        val id = pendingDeleteId
                        pendingDeleteId = null
                        val notes = loadNotes()
                        val removed = notes.firstOrNull { it.id == id }
                        saveNotes(notes.filter { it.id != id })
                        speakAndShow(
                            if (removed != null) "Listo, Roa. Borré: ${removed.text}"
                            else "Esa nota ya no estaba, Roa."
                        )
                    }
                    return
                }
                clean == "no" || clean.startsWith("no ") || clean.contains("cancela") -> {
                    pendingDeleteAll = false
                    pendingDeleteId = null
                    speakAndShow("Tranquilo, Roa. No borré nada.")
                    return
                }
                else -> {
                    pendingDeleteAll = false
                    pendingDeleteId = null
                    // Sigue como comando/conversacion normal.
                }
            }
        }

        // Colgar.
        if (isHangupPhrase(userText)) {
            endCall(showMessage = false)
            showStatus("Hasta luego, Roa. Aquí sigo cuando me necesites.")
            speak("Hasta luego, Roa. Aquí sigo cuando me necesites.")
            return
        }

        // Guardar: "guarda esto: ...", "anota ...", "recuerda que ...",
        // "guardame ...", "apunta ...".
        val savePrefixes = listOf(
            "guarda esto", "guardame esto", "guarda", "guardame",
            "anota esto", "anotame", "anota",
            "recuerda que", "recuerdame que", "recuerda",
            "apunta esto", "apuntame", "apunta"
        )
        for (prefix in savePrefixes) {
            if (clean == prefix || clean.startsWith("$prefix ")) {
                val content = extractAfterPrefix(userText, prefix)
                if (content.isBlank()) {
                    speakAndShow("Dime qué quieres que guarde, Roa.")
                } else {
                    addNote(content)
                    speakAndShow("Guardado, Roa: $content. Queda en tus notas de la tablet.")
                }
                return
            }
        }

        // Leer lo guardado.
        if (clean.contains("que tengo guardado") || clean.contains("que tengo en la agenda") ||
            clean.contains("que tengo en mis notas") || clean.contains("leeme mis notas") ||
            clean.contains("leeme lo guardado") || clean.contains("que guardaste") ||
            clean == "mis notas" || clean.contains("que tengo anotado")
        ) {
            readNotesAloud()
            return
        }

        // Mostrar / ocultar notas en pantalla.
        if (clean.contains("muestrame") && (clean.contains("nota") || clean.contains("agenda") || clean.contains("guardado")) ||
            clean.contains("abre mis notas") || clean.contains("abre las notas") ||
            clean.contains("ver mis notas") || clean.contains("ensename mis notas")
        ) {
            val count = loadNotes().size
            showNotes()
            speakAndShow(
                if (count == 0) "Te muestro tus notas, Roa. Todavía no tienes nada guardado."
                else "Te muestro tus notas, Roa. Tienes $count guardado${if (count == 1) "" else "s"}."
            )
            return
        }
        if (clean.contains("oculta") || clean.contains("cierra las notas") ||
            clean.contains("cierra mis notas") || clean.contains("quita las notas")
        ) {
            notesDialog?.dismiss()
            notesDialog = null
            speakAndShow("Listo, Roa. Cerré las notas.")
            return
        }

        // Borrar con confirmacion hablada.
        if (clean.contains("borra todo") || clean.contains("elimina todo lo guardado")) {
            if (loadNotes().isEmpty()) {
                speakAndShow("No tienes nada guardado, Roa. No hay nada que borrar.")
            } else {
                pendingDeleteAll = true
                speakAndShow("¿Seguro que borro todo lo guardado, Roa? Dime sí o no.")
            }
            return
        }
        if (clean.contains("borra eso") || clean.contains("borra la ultima") ||
            clean.contains("elimina eso") || clean.contains("borra esa nota")
        ) {
            val last = loadNotes().lastOrNull()
            if (last == null) {
                speakAndShow("No tienes notas guardadas, Roa.")
            } else {
                pendingDeleteId = last.id
                speakAndShow("¿Borro esta nota, Roa? ${last.text}. Dime sí o no.")
            }
            return
        }
        val deleteNumber = Regex("borra la nota (\\d+)").find(clean)
        if (deleteNumber != null) {
            val index = deleteNumber.groupValues[1].toIntOrNull()?.minus(1) ?: -1
            val note = loadNotes().getOrNull(index)
            if (note == null) {
                speakAndShow("No encontré esa nota, Roa.")
            } else {
                pendingDeleteId = note.id
                speakAndShow("¿Borro la nota ${index + 1}, Roa? ${note.text}. Dime sí o no.")
            }
            return
        }

        // Abrir secciones de la barberia.
        if (clean.contains("abre citas") || clean.contains("abrir citas") ||
            clean.contains("abre las citas") || clean == "citas"
        ) {
            speakAndShow("Te abro las citas de la barbería, Roa.")
            openExternalAfterSpeaking {
                openFirstPackageOrUrl(
                    listOf("com.squareup.appointments", "com.squareup.citas", "com.squareup"),
                    "https://squareup.com/appointments"
                )
            }
            return
        }
        if (clean.contains("abre la agenda") || clean.contains("abre agenda") ||
            clean.contains("abrir agenda") || clean == "agenda"
        ) {
            speakAndShow("Te abro la agenda, Roa.")
            openExternalAfterSpeaking {
                openFirstPackageOrUrl(
                    listOf("com.google.android.calendar"),
                    "https://calendar.google.com"
                )
            }
            return
        }

        // Volver al inicio.
        if (clean == "vuelve" || clean == "inicio" || clean.contains("vuelve al inicio") ||
            clean.contains("volver al inicio") || clean.contains("pantalla principal")
        ) {
            notesDialog?.dismiss()
            notesDialog = null
            speakAndShow("Listo, Roa. Estamos en el inicio, en llamada contigo.")
            return
        }

        // No es comando de la app: conversacion con OpenAI.
        askRemy(userText)
    }

    /** Extrae el contenido despues del prefijo, conservando el texto original. */
    private fun extractAfterPrefix(original: String, normalizedPrefix: String): String {
        val words = original.trim().split(Regex("\\s+"))
        val prefixWords = normalizedPrefix.split(" ").size
        if (words.size <= prefixWords) return ""
        return words.drop(prefixWords).joinToString(" ")
            .trim().trimStart(':', ',', '.').trim()
    }

    private fun readNotesAloud() {
        val notes = loadNotes()
        if (notes.isEmpty()) {
            speakAndShow("No tienes nada guardado todavía, Roa. " +
                "Dime guarda esto y lo que quieras, y te lo anoto.")
            return
        }
        val sb = StringBuilder()
        sb.append("Esto tienes guardado, Roa. ")
        for ((index, note) in notes.withIndex()) {
            sb.append(index + 1).append(": ").append(note.text).append(". ")
            if (sb.length > 900) {
                sb.append("Y más cosas en pantalla, en el botón Notas.")
                break
            }
        }
        speakAndShow(sb.toString())
    }

    /** Confirma hablando y luego abre la app externa, colgando la llamada. */
    private fun openExternalAfterSpeaking(action: () -> Unit) {
        handler.postDelayed({
            endCall(showMessage = false)
            action()
        }, 1900L)
    }

    // ------------------------------------------------- Pantalla de Notas

    private fun showNotes() {
        val notes = loadNotes()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        container.addView(label(
            "Tu agenda y notas guardadas en esta tablet. No se borran al cerrar la app.",
            16f, Color.BLACK
        ))
        val input = EditText(this).apply {
            hint = "Escribe algo para guardar..."
            textSize = 18f
        }
        container.addView(input)

        val listLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (notes.isEmpty()) {
            listLayout.addView(label(
                "Todavía no tienes nada guardado. Escríbelo arriba o dime por voz: guarda esto...",
                17f, Color.DKGRAY
            ).apply { setPadding(0, dp(14), 0, dp(8)) })
        }
        val dateFormat = SimpleDateFormat("d MMM, h:mm a", Locale("es", "US"))
        for ((index, note) in notes.withIndex()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(8), 0, dp(8))
            }
            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            textCol.addView(label("${index + 1}. ${note.text}", 19f, Color.BLACK, bold = true))
            if (note.ts > 0L) {
                textCol.addView(label(
                    dateFormat.format(java.util.Date(note.ts)), 14f, Color.DKGRAY
                ))
            }
            row.addView(textCol)
            row.addView(Button(this).apply {
                text = "Borrar"
                isAllCaps = false
                setOnClickListener { confirmDeleteNote(note) }
            })
            listLayout.addView(row)
        }
        val scroll = ScrollView(this).apply { addView(listLayout) }
        container.addView(scroll)

        notesDialog?.dismiss()
        notesDialog = AlertDialog.Builder(this)
            .setTitle("Notas y agenda de Roa")
            .setView(container)
            .setPositiveButton("Guardar nota") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isNotEmpty()) {
                    addNote(text)
                    toast("Guardado, Roa.")
                }
                showNotes()
            }
            .setNegativeButton("Cerrar") { _, _ -> notesDialog = null }
            .show()
    }

    private fun confirmDeleteNote(note: SavedNote) {
        AlertDialog.Builder(this)
            .setTitle("¿Borrar esta nota?")
            .setMessage(note.text)
            .setPositiveButton("Sí, borrar") { _, _ ->
                saveNotes(loadNotes().filter { it.id != note.id })
                toast("Nota borrada, Roa.")
                showNotes()
            }
            .setNegativeButton("No", null)
            .show()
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
                    val msg = "Roa, no pude conectarme. Revisa el Wi-Fi y que tu clave " +
                        "de OpenAI en Ajustes este bien pegada y con credito. Sigo en linea contigo."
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
                    "Eres Remy, la asistente personal de Roa, en la tablet de su barberia " +
                        "Roa Barber en Brooklyn. Estan en una llamada continua por voz. " +
                        "Hablas en espanol, calida y con carino, corta y directa: maximo 2 o 3 " +
                        "frases, porque tu respuesta se lee en voz alta. A Roa siempre en " +
                        "masculino (tranquilo, listo). No inventes datos de su agenda, dinero " +
                        "o citas fuera de lo guardado abajo: si no lo sabes, dilo claro y " +
                        "ofrece ayudar. Sin listas largas ni simbolos raros.\n\n" +
                        notesContextForAi()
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
                showStatus("Listo, Roa. Toca REMY y entramos en llamada.")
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
        private const val KEY_NOTES = "saved_notes_json"
    }
}
