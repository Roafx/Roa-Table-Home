package com.roa.tablethome

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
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
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.concurrent.thread

// ============================ CONFIG ============================
// Repo de GitHub donde se publican las actualizaciones (Releases con el APK).
// Si el repo cambia de nombre o se mueve, cambia SOLO esta linea.
private const val GITHUB_REPO = "Roafx/Roa-Table-Home"
// ================================================================

/**
 * Roa Tablet Home v4: pantalla principal propia de Roa para su Galaxy Tab A
 * 10.5 (SM-T597P, Android 10). Solo concepto barberia: Citas, Agenda,
 * Notas, Clientes y Remy por voz en modo llamada continuo.
 *
 * v4: sin boton REMY/COLGAR (hablar y colgar tocando el visor de Remy) y
 * agenda/citas PROPIAS de la app que funcionan por voz y en pantalla, sin
 * mandar a Square ni decir que no hay acceso. Square solo si Roa dice
 * explicitamente "abre Square".
 * v3 agrego: idiomas espanol/ingles, temas (negro/dorado futurista y azul
 * neon tecnologico) con modo claro y oscuro, boton de Ajustes completo y
 * actualizaciones en linea desde GitHub Releases (sin buscar APK a mano).
 *
 * La clave de OpenAI la pega Roa dentro de la app (Ajustes) y se guarda en
 * SharedPreferences. Nunca va clave ni token en el codigo.
 */
class MainActivity : Activity() {

    // Paleta segun tema + claro/oscuro. Se recalcula en applyPalette().
    private data class Palette(
        val bg: Int, val panel: Int, val accent: Int, val accentLight: Int,
        val accentDeep: Int, val text: Int, val muted: Int, val onAccent: Int,
        val cream: Int, val visorA: Int, val visorB: Int, val visorC: Int
    )
    private lateinit var pal: Palette

    private lateinit var clockText: TextView
    private lateinit var dateText: TextView
    private lateinit var greetingText: TextView
    private lateinit var weatherText: TextView
    private lateinit var statusText: TextView
    private lateinit var callIndicator: TextView
    private lateinit var faceView: RemyFaceView
    private var lastStatus: String = ""

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var recognizer: SpeechRecognizer? = null
    private var listening = false

    private var callMode = false
    private var speaking = false
    private var errorStreak = 0
    private var pendingListen: Runnable? = null
    private var notesDialog: AlertDialog? = null
    private var settingsDialog: AlertDialog? = null
    private var appointmentsDialog: AlertDialog? = null
    private var pendingDeleteId: Long? = null
    private var pendingDeleteAppointmentId: Long? = null
    private var pendingDeleteAll = false
    // Cuando Roa pide agendar/guardar cliente sin dar el dato, la proxima
    // frase que diga completa ese pedido.
    private var pendingAppointment = false
    private var pendingClient = false
    private var pendingNote = false

    // Actualizacion en linea: datos de la ultima revision.
    private var updateApkUrl: String? = null
    private var updateTag: String? = null
    private var updateStatusView: TextView? = null
    private var updateProgressView: ProgressBar? = null
    private var updateDownloadButton: Button? = null
    private var downloadingUpdate = false

    // Pantalla de espera (screensaver).
    private var saverOverlay: FrameLayout? = null
    private var saverClock: TextView? = null
    private var saverDate: TextView? = null
    private var saverWeather: TextView? = null
    private var lastInteractionMs = System.currentTimeMillis()
    private val saverChecker = object : Runnable {
        override fun run() {
            checkScreensaver()
            handler.postDelayed(this, 10000L)
        }
    }

    private val handler = Handler(Looper.getMainLooper())

    private data class Turn(val role: String, val content: String)
    private val history = mutableListOf<Turn>()

    private val prefs by lazy { getSharedPreferences("roa_tablet_home", Context.MODE_PRIVATE) }

    private val clockTicker = object : Runnable {
        override fun run() {
            updateClock()
            handler.postDelayed(this, 1000L)
        }
    }

    // ------------------------------------------------ Idioma y tema

    private fun lang(): String = prefs.getString(KEY_LANG, "es") ?: "es"
    private fun isEn(): Boolean = lang() == "en"
    /** Texto en el idioma elegido: t("Hola", "Hello"). */
    private fun t(es: String, en: String): String = if (isEn()) en else es
    private fun locale(): Locale = if (isEn()) Locale.US else Locale("es", "US")
    private fun speechLang(): String = if (isEn()) "en-US" else "es-US"

    private fun themeName(): String = prefs.getString(KEY_THEME, "gold") ?: "gold"
    private fun isLight(): Boolean = prefs.getBoolean(KEY_LIGHT, false)

    private fun applyPalette() {
        fun c(hex: String) = Color.parseColor(hex)
        pal = when {
            themeName() == "blue" && isLight() -> Palette(
                c("#EAF4FB"), c("#FFFFFF"), c("#0077B6"), c("#0096C7"), c("#023E8A"),
                c("#0B2239"), c("#4A6572"), Color.WHITE,
                c("#E0F7FF"), c("#CAF0F8"), c("#ADE8F4"), c("#90E0EF")
            )
            themeName() == "blue" -> Palette(
                c("#040B14"), c("#0A1A2A"), c("#00C2FF"), c("#7DE8FF"), c("#0077B6"),
                Color.WHITE, c("#9FC5D8"), c("#02121F"),
                c("#E6FBFF"), c("#06283D"), c("#04141F"), c("#0A3550")
            )
            isLight() -> Palette(
                c("#FAF6EC"), c("#FFFFFF"), c("#B8912A"), c("#D4AF37"), c("#8A6D1F"),
                c("#1C1A14"), c("#6B6656"), Color.WHITE,
                c("#FFF6D8"), c("#F3E5C0"), c("#EAD9A8"), c("#F7EDCF")
            )
            else -> Palette(
                c("#0A0A0A"), c("#161616"), c("#D4AF37"), c("#F5D67B"), c("#8A6D1F"),
                Color.WHITE, c("#B8B8B8"), c("#0A0A0A"),
                c("#FFF6D8"), c("#241C08"), c("#0E0E10"), c("#1D1607")
            )
        }
    }

    private fun dialogTheme(): Int =
        if (isLight()) android.R.style.Theme_Material_Light_Dialog_Alert
        else android.R.style.Theme_Material_Dialog_Alert
    private fun dialogText(): Int = if (isLight()) Color.BLACK else Color.WHITE
    private fun dialogMuted(): Int = if (isLight()) Color.DKGRAY else Color.LTGRAY

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyPalette()
        setContentView(buildUi())
        initTts()
        updateClock()
        handler.post(clockTicker)
        handler.postDelayed(saverChecker, 10000L)
        fetchWeather()
        scheduleAllReminders()
        handleReminderIntent(intent)
        if (prefs.getBoolean(KEY_GREETING, true)) {
            handler.postDelayed({
                val saludo = greetingForHour() + t(
                    ", Roa. Soy Remy, aqui estoy contigo.",
                    ", Roa. I'm Remy, I'm right here with you."
                )
                showStatus(saludo)
                speak(saludo)
            }, 1200L)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleReminderIntent(intent)
    }

    private fun handleReminderIntent(intent: Intent?) {
        val text = intent?.getStringExtra("reminder_text") ?: return
        val id = intent.getLongExtra("reminder_id", -1L)
        if (id > 0) removeReminder(id)
        handler.postDelayed({
            hideScreensaver()
            val msg = t("Roa, recordatorio: $text", "Roa, reminder: $text")
            showStatus(msg)
            speak(msg)
            AlertDialog.Builder(this, dialogTheme())
                .setTitle(t("⏰ Recordatorio", "⏰ Reminder"))
                .setMessage(text)
                .setPositiveButton(t("Listo", "Done"), null)
                .show()
        }, 600L)
    }

    override fun onPause() {
        super.onPause()
        if (callMode) endCall(showMessage = false)
    }

    override fun onDestroy() {
        cancelPendingListen()
        handler.removeCallbacks(clockTicker)
        handler.removeCallbacks(saverChecker)
        recognizer?.destroy()
        recognizer = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }

    /** Reconstruye la pantalla al instante (tema, claro/oscuro, idioma). */
    private fun refreshUi() {
        applyPalette()
        val status = lastStatus
        setContentView(buildUi())
        if (status.isNotEmpty()) statusText.text = status
        updateClock()
        fetchWeather()
        updateCallIndicator()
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
            setTextColor(pal.accentLight)
            setTypeface(typeface, Typeface.BOLD)
            background = roundedBg(pal.panel, pal.accent)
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
            setBackgroundColor(pal.bg)
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val leftTop = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f)
        }
        greetingText = label("", 26f, pal.accent, bold = true)
        clockText = label("--:--", 76f, pal.text, bold = true)
        dateText = label("", 24f, pal.muted)
        leftTop.addView(greetingText)
        leftTop.addView(clockText)
        leftTop.addView(dateText)

        val rightTop = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        rightTop.addView(label("ROA BARBER", 30f, pal.accent, bold = true).apply {
            gravity = Gravity.END
        })
        weatherText = label(t("Brooklyn: cargando clima...", "Brooklyn: loading weather..."),
            22f, pal.muted).apply { gravity = Gravity.END }
        rightTop.addView(weatherText)
        val settingsBtn = Button(this).apply {
            text = t("⚙ Ajustes", "⚙ Settings")
            textSize = 17f
            setTextColor(pal.accentLight)
            setTypeface(typeface, Typeface.BOLD)
            background = roundedBg(pal.panel, pal.accent, 14)
            isAllCaps = false
            setOnClickListener { showSettings() }
        }
        rightTop.addView(settingsBtn)
        top.addView(leftTop)
        top.addView(rightTop)
        root.addView(top)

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
        faceView.setPalette(
            pal.accent, pal.accentLight, pal.accentDeep, pal.cream,
            pal.panel, pal.visorA, pal.visorB, pal.visorC
        )
        statusText = label(
            t(
                "Tocame a mi, a Remy, y entramos en llamada. " +
                    "Me quedo en linea hablando contigo; tocame otra vez para colgar.",
                "Tap me, Remy, and we get on a call. " +
                    "I stay on the line talking with you; tap me again to hang up."
            ),
            26f, pal.text
        ).apply { setLineSpacing(0f, 1.25f) }
        callIndicator = label("", 20f, pal.accentLight, bold = true)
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

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(bigButton(t("Citas", "Appointments")) { showAppointments() })
        buttons.addView(bigButton(t("Agenda", "Agenda")) { showAppointments(todayOnly = true) })
        buttons.addView(bigButton(t("Notas", "Notes")) { showNotes() })
        buttons.addView(bigButton(t("Clientes", "Clients")) { showClients() })
        root.addView(buttons)

        val frame = FrameLayout(this)
        frame.addView(root)
        frame.addView(buildScreensaver())
        return frame
    }

    // ------------------------------------------------ Pantalla de espera

    private fun buildScreensaver(): View {
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(pal.bg)
            visibility = View.GONE
            isClickable = true
            setOnClickListener { hideScreensaver() }
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        col.addView(label("ROA BARBER", 40f, pal.accent, bold = true).apply {
            gravity = Gravity.CENTER
        })
        val saverFace = RemyFaceView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(260), dp(260)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        saverFace.setPalette(
            pal.accent, pal.accentLight, pal.accentDeep, pal.cream,
            pal.panel, pal.visorA, pal.visorB, pal.visorC
        )
        saverFace.state = RemyFaceView.State.IDLE
        col.addView(saverFace)
        saverClock = label("--:--", 110f, pal.text, bold = true).apply {
            gravity = Gravity.CENTER
        }
        saverDate = label("", 30f, pal.muted).apply { gravity = Gravity.CENTER }
        saverWeather = label("", 26f, pal.accentLight).apply { gravity = Gravity.CENTER }
        col.addView(saverClock)
        col.addView(saverDate)
        col.addView(saverWeather)
        col.addView(label(
            t("Toca la pantalla para volver", "Touch the screen to go back"),
            18f, pal.muted
        ).apply { gravity = Gravity.CENTER; setPadding(0, dp(18), 0, 0) })
        overlay.addView(col)
        saverOverlay = overlay
        return overlay
    }

    private fun screensaverMinutes(): Int = prefs.getInt(KEY_SCREENSAVER_MIN, 3)

    private fun checkScreensaver() {
        val minutes = screensaverMinutes()
        if (minutes <= 0 || callMode || speaking) return
        if (saverOverlay?.visibility == View.VISIBLE) return
        if (notesDialog?.isShowing == true || settingsDialog?.isShowing == true ||
            appointmentsDialog?.isShowing == true) return
        val idleMs = System.currentTimeMillis() - lastInteractionMs
        if (idleMs >= minutes * 60_000L) showScreensaver()
    }

    private fun showScreensaver() {
        saverClock?.text = clockText.text
        saverDate?.text = dateText.text
        saverWeather?.text = weatherText.text
        saverOverlay?.visibility = View.VISIBLE
        fetchWeather()
    }

    private fun hideScreensaver() {
        saverOverlay?.visibility = View.GONE
        lastInteractionMs = System.currentTimeMillis()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN) {
            lastInteractionMs = System.currentTimeMillis()
            if (saverOverlay?.visibility == View.VISIBLE) {
                hideScreensaver()
                return true
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    // Solo se abren si Roa lo pide explicitamente por voz ("abre Square").
    // Las citas y la agenda de todos los dias viven dentro de la app.
    private fun openSquare() = openFirstPackageOrUrl(
        listOf("com.squareup.appointments", "com.squareup.citas", "com.squareup"),
        "https://squareup.com/appointments"
    )

    private fun openGoogleCalendar() = openFirstPackageOrUrl(
        listOf("com.google.android.calendar"),
        "https://calendar.google.com"
    )

    private fun showStatus(text: String) {
        lastStatus = text
        runOnUiThread { statusText.text = text }
    }

    private fun toast(text: String) {
        runOnUiThread { Toast.makeText(this, text, Toast.LENGTH_LONG).show() }
    }

    // ------------------------------------------------------- Reloj y clima

    private fun greetingForHour(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 5..11 -> t("Buenos dias", "Good morning")
            in 12..18 -> t("Buenas tardes", "Good afternoon")
            else -> t("Buenas noches", "Good evening")
        }
    }

    private fun updateClock() {
        val now = Calendar.getInstance().time
        val loc = locale()
        clockText.text = SimpleDateFormat("h:mm a", loc).format(now)
        val pattern = if (isEn()) "EEEE, MMMM d, yyyy" else "EEEE, d 'de' MMMM 'de' yyyy"
        val date = SimpleDateFormat(pattern, loc).format(now)
        dateText.text = date.replaceFirstChar { it.uppercase(loc) }
        greetingText.text = greetingForHour() + ", Roa"
        if (saverOverlay?.visibility == View.VISIBLE) {
            saverClock?.text = clockText.text
            saverDate?.text = dateText.text
            saverWeather?.text = weatherText.text
        }
    }

    private fun fetchWeather() {
        thread {
            try {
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
                val windTxt = if (wind.isNaN()) ""
                    else t(" · viento ${wind.toInt()} mph", " · wind ${wind.toInt()} mph")
                runOnUiThread { weatherText.text = "Brooklyn: $tempTxt°F · $desc$windTxt" }
            } catch (e: Exception) {
                runOnUiThread {
                    weatherText.text = t("Brooklyn: clima no disponible",
                        "Brooklyn: weather unavailable")
                }
            }
        }
    }

    private fun weatherDescription(code: Int): String = when (code) {
        0 -> t("despejado", "clear")
        1, 2 -> t("parcialmente nublado", "partly cloudy")
        3 -> t("nublado", "cloudy")
        45, 48 -> t("niebla", "fog")
        51, 53, 55, 56, 57 -> t("llovizna", "drizzle")
        61, 63, 65, 66, 67 -> t("lluvia", "rain")
        71, 73, 75, 77 -> t("nieve", "snow")
        80, 81, 82 -> t("aguaceros", "showers")
        85, 86 -> t("nevadas", "snow showers")
        95, 96, 99 -> t("tormenta", "thunderstorm")
        else -> t("clima variable", "changing weather")
    }

    // ------------------------------------------------------------- Abrir apps

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            toast(t("No encontre un navegador para abrir eso.",
                "I couldn't find a browser to open that."))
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

    private fun applyTtsLanguage() {
        val result = tts?.setLanguage(locale())
        if (result == TextToSpeech.LANG_MISSING_DATA ||
            result == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            tts?.setLanguage(if (isEn()) Locale.ENGLISH else Locale("es", "ES"))
        }
    }

    private fun initTts() {
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                applyTtsLanguage()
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
            showStatus(t(
                "Esta tablet no tiene reconocimiento de voz disponible. " +
                    "Instala o activa la app de Google y vuelve a intentar.",
                "This tablet has no voice recognition available. " +
                    "Install or enable the Google app and try again."
            ))
            return
        }
        callMode = true
        errorStreak = 0
        faceView.state = RemyFaceView.State.LISTENING
        updateCallIndicator()
        val apiKey = prefs.getString(KEY_API, "")?.trim().orEmpty()
        if (apiKey.isEmpty()) {
            val msg = t(
                "Roa, todavia no tengo tu clave de OpenAI. " +
                    "Toca Ajustes arriba a la derecha, pegala ahi y guardala. " +
                    "Despues tocame otra vez y entramos en llamada.",
                "Roa, I don't have your OpenAI key yet. " +
                    "Tap Settings at the top right, paste it there and save it. " +
                    "Then tap me again and we'll get on a call."
            )
            showStatus(msg)
            callMode = false
            updateCallIndicator()
            speak(msg)
            return
        }
        showStatus(t("En llamada contigo, Roa. Hablame, te escucho...",
            "On a call with you, Roa. Talk to me, I'm listening..."))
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
        updateCallIndicator()
        if (showMessage) {
            showStatus(t("Llamada terminada, Roa. Tocame cuando quieras hablar otra vez.",
                "Call ended, Roa. Tap me whenever you want to talk again."))
        }
    }

    private fun updateCallIndicator() {
        callIndicator.text = when {
            !callMode -> ""
            speaking -> t("● EN LLAMADA · REMY HABLANDO · tócame para colgar",
                "● ON CALL · REMY SPEAKING · tap me to hang up")
            listening -> t("● EN LLAMADA · ESCUCHANDO · tócame para colgar",
                "● ON CALL · LISTENING · tap me to hang up")
            else -> t("● EN LLAMADA · tócame para colgar",
                "● ON CALL · tap me to hang up")
        }
        callIndicator.setTextColor(
            if (listening) Color.parseColor("#2E9E4F") else pal.accentLight
        )
    }

    private fun cancelPendingListen() {
        pendingListen?.let { handler.removeCallbacks(it) }
        pendingListen = null
    }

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
            clean.startsWith("hasta luego") ||
            clean == "goodbye" || clean.startsWith("goodbye ") ||
            clean.contains("hang up") || clean.contains("end the call") ||
            clean == "see you later"
    }

    private fun normalize(text: String): String {
        return text.lowercase(locale())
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
                showStatus(t(
                    "Necesito permiso del microfono para escucharte, Roa. " +
                        "Activalo en Ajustes de la tablet > Aplicaciones > Roa Tablet Home > Permisos.",
                    "I need microphone permission to hear you, Roa. " +
                        "Turn it on in tablet Settings > Apps > Roa Tablet Home > Permissions."
                ))
            }
        }
    }

    private fun startListening() {
        if (!callMode || listening || speaking) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            endCall(showMessage = false)
            showStatus(t(
                "Esta tablet no tiene reconocimiento de voz disponible. " +
                    "Instala o activa la app de Google y vuelve a intentar.",
                "This tablet has no voice recognition available. " +
                    "Install or enable the Google app and try again."
            ))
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
                    errorStreak++
                    when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            endCall(showMessage = false)
                            showStatus(t(
                                "Falta el permiso del microfono, Roa. Activalo en " +
                                    "Ajustes de la tablet > Aplicaciones > Roa Tablet Home > Permisos.",
                                "Microphone permission is missing, Roa. Turn it on in " +
                                    "tablet Settings > Apps > Roa Tablet Home > Permissions."
                            ))
                        }
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                            if (errorStreak >= 4) {
                                showStatus(t(
                                    "Sigo en linea contigo, Roa. Hablame cuando quieras o tocame para colgar.",
                                    "I'm still on the line with you, Roa. Talk whenever you're ready or tap me to hang up."
                                ))
                                errorStreak = 0
                            }
                            faceView.state = RemyFaceView.State.LISTENING
                            updateCallIndicator()
                            scheduleListen(500L)
                        }
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                            showStatus(t(
                                "Se fue el internet un momento, Roa. Sigo en linea, reintentando...",
                                "The internet dropped for a moment, Roa. I'm still here, retrying..."
                            ))
                            faceView.state = RemyFaceView.State.THINKING
                            updateCallIndicator()
                            scheduleListen(3000L)
                        }
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> scheduleListen(900L)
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
                        showStatus(t("Te escucho: $partial", "I hear you: $partial"))
                    }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, speechLang())
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, speechLang())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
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

    private data class SavedNote(val id: Long, val text: String, val ts: Long)

    private fun loadNotes(): MutableList<SavedNote> {
        val raw = prefs.getString(KEY_NOTES, "[]") ?: "[]"
        val list = mutableListOf<SavedNote>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(SavedNote(
                    obj.optLong("id", i.toLong()),
                    obj.optString("text", ""),
                    obj.optLong("ts", 0L)
                ))
            }
        } catch (e: Exception) {
            // JSON corrupto: empezamos limpio sin tumbar la app.
        }
        return list.filter { it.text.isNotBlank() }.toMutableList()
    }

    private fun saveNotes(notes: List<SavedNote>) {
        val arr = JSONArray()
        for (note in notes) {
            arr.put(JSONObject().put("id", note.id).put("text", note.text).put("ts", note.ts))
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
        val sb = StringBuilder()
        val nowTxt = SimpleDateFormat("EEEE d MMMM yyyy, h:mm a", locale())
            .format(Calendar.getInstance().time)
        sb.append(t("Ahora mismo es $nowTxt.\n", "Right now it is $nowTxt.\n"))
        val appts = sortedAppointments(loadAppointments())
            .filter { it.ts == 0L || it.ts >= startOfToday() }
        sb.append(t("Citas/agenda guardadas en la tablet:\n",
            "Appointments/agenda saved on the tablet:\n"))
        if (appts.isEmpty()) sb.append(t("- Ninguna todavia.\n", "- None yet.\n"))
        for (appt in appts.take(20)) {
            sb.append("- ").append(describeAppointment(appt)).append("\n")
        }
        val clients = loadClientList()
        sb.append(t("Clientes con su corte guardados:\n",
            "Clients with their saved cuts:\n"))
        if (clients.isEmpty()) sb.append(t("- Ninguno todavia.\n", "- None yet.\n"))
        for (client in clients.take(30)) {
            sb.append("- ").append(client.name).append(": ")
                .append(client.cut).append("\n")
        }
        val reminders = loadReminders()
            .filter { it.third > System.currentTimeMillis() }
            .sortedBy { it.third }
        sb.append(t("Recordatorios pendientes:\n", "Pending reminders:\n"))
        if (reminders.isEmpty()) sb.append(t("- Ninguno.\n", "- None.\n"))
        val remFmt = SimpleDateFormat("EEE d MMM, h:mm a", locale())
        for (r in reminders.take(10)) {
            sb.append("- ").append(r.second).append(" (")
                .append(remFmt.format(java.util.Date(r.third))).append(")\n")
        }
        val notes = loadNotes()
        sb.append(t("Notas guardadas:\n", "Saved notes:\n"))
        if (notes.isEmpty()) sb.append(t("- Ninguna todavia.\n", "- None yet.\n"))
        for ((index, note) in notes.takeLast(20).withIndex()) {
            sb.append(index + 1).append(". ").append(note.text).append("\n")
            if (sb.length > 4000) break
        }
        return sb.toString()
    }

    // --------------------------------------- Citas y agenda propias (v4)
    // Viven dentro de la app, guardadas en la tablet. Nada de Square ni
    // navegador para citas/agenda: Square solo si Roa dice "abre Square".

    private data class Appointment(
        val id: Long, val title: String, val ts: Long,
        val hasTime: Boolean, val note: String, val created: Long
    )

    private fun loadAppointments(): MutableList<Appointment> {
        val list = mutableListOf<Appointment>()
        try {
            val arr = JSONArray(prefs.getString(KEY_APPOINTMENTS, "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(Appointment(
                    o.optLong("id", i.toLong()),
                    o.optString("title", ""),
                    o.optLong("ts", 0L),
                    o.optBoolean("hasTime", false),
                    o.optString("note", ""),
                    o.optLong("created", 0L)
                ))
            }
        } catch (e: Exception) { /* limpio sin tumbar */ }
        return list.filter { it.title.isNotBlank() }.toMutableList()
    }

    private fun saveAppointments(list: List<Appointment>) {
        val arr = JSONArray()
        for (a in list) {
            arr.put(JSONObject()
                .put("id", a.id).put("title", a.title).put("ts", a.ts)
                .put("hasTime", a.hasTime).put("note", a.note)
                .put("created", a.created))
        }
        prefs.edit().putString(KEY_APPOINTMENTS, arr.toString()).apply()
    }

    private fun addAppointment(
        title: String, ts: Long, hasTime: Boolean, note: String = ""
    ): Appointment {
        val list = loadAppointments()
        val now = System.currentTimeMillis()
        val appt = Appointment(now, title.trim(), ts, hasTime, note.trim(), now)
        list.add(appt)
        saveAppointments(list)
        scheduleAppointmentAlerts(appt)
        return appt
    }

    /**
     * Aviso hablado 15 minutos antes y a la hora de la cita, usando el
     * sistema de recordatorios/alarma que ya existe. Todo dentro de la app.
     */
    private fun scheduleAppointmentAlerts(appt: Appointment) {
        if (!appt.hasTime || appt.ts <= System.currentTimeMillis()) return
        val before = appt.ts - 15L * 60L * 1000L
        if (before > System.currentTimeMillis()) {
            addReminder(
                t("Cita en 15 minutos: ${appt.title}",
                    "Appointment in 15 minutes: ${appt.title}"), before)
        }
        addReminder(
            t("Es hora de la cita: ${appt.title}",
                "It's time for the appointment: ${appt.title}"), appt.ts)
    }

    /** Borra la cita y cancela sus avisos de 15 min antes / a la hora. */
    private fun deleteAppointment(id: Long): Appointment? {
        val list = loadAppointments()
        val found = list.firstOrNull { it.id == id } ?: return null
        saveAppointments(list.filter { it.id != id })
        if (found.ts > 0L) {
            val alerts = loadReminders().filter {
                (it.third == found.ts || it.third == found.ts - 15L * 60L * 1000L) &&
                    normalize(it.second).contains(normalize(found.title))
            }
            for (alert in alerts) removeReminder(alert.first)
        }
        return found
    }

    /** Citas en orden: primero las que tienen fecha (de la mas cercana), luego sin fecha. */
    private fun sortedAppointments(list: List<Appointment>): List<Appointment> =
        list.sortedWith(compareBy(
            { if (it.ts > 0L) 0 else 1 },
            { if (it.ts > 0L) it.ts else it.created }
        ))

    private fun startOfToday(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun isToday(ts: Long): Boolean =
        ts in startOfToday() until (startOfToday() + 24L * 60L * 60L * 1000L)

    private fun formatWhen(appt: Appointment): String {
        if (appt.ts <= 0L) return t("sin fecha puesta", "no date set")
        val date = java.util.Date(appt.ts)
        val dayTxt = when {
            isToday(appt.ts) -> t("hoy", "today")
            isToday(appt.ts - 24L * 60L * 60L * 1000L) -> t("mañana", "tomorrow")
            else -> SimpleDateFormat("EEE d MMM", locale()).format(date)
        }
        return if (appt.hasTime) {
            dayTxt + t(" a las ", " at ") +
                SimpleDateFormat("h:mm a", locale()).format(date)
        } else dayTxt
    }

    private fun describeAppointment(appt: Appointment): String {
        val base = "${appt.title}, ${formatWhen(appt)}"
        return if (appt.note.isNotBlank() &&
            normalize(appt.note) != normalize(appt.title)
        ) "$base. ${appt.note}" else base
    }

    /**
     * Saca fecha/hora de una frase ya normalizada (sin acentos).
     * Devuelve Pair(ts, hasTime); ts=0 si no dijo fecha ni hora.
     * Entiende: hoy, manana, pasado manana, dias de la semana, "el 30",
     * "30 de diciembre", "a las 3", "3 de la tarde", "3 pm", "at 3".
     */
    private fun parseDateTime(clean: String): Pair<Long, Boolean> {
        val now = Calendar.getInstance()
        val cal = Calendar.getInstance().apply {
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        var hasDate = false
        // "de la manana" es AM de hoy, no es el dia de manana.
        val cleanDate = clean.replace("de la manana", " ")
            .replace("esta manana", "hoy")
        val weekdays = listOf(
            "domingo" to Calendar.SUNDAY, "lunes" to Calendar.MONDAY,
            "martes" to Calendar.TUESDAY, "miercoles" to Calendar.WEDNESDAY,
            "jueves" to Calendar.THURSDAY, "viernes" to Calendar.FRIDAY,
            "sabado" to Calendar.SATURDAY,
            "sunday" to Calendar.SUNDAY, "monday" to Calendar.MONDAY,
            "tuesday" to Calendar.TUESDAY, "wednesday" to Calendar.WEDNESDAY,
            "thursday" to Calendar.THURSDAY, "friday" to Calendar.FRIDAY,
            "saturday" to Calendar.SATURDAY
        )
        val months = listOf(
            "enero" to 0, "febrero" to 1, "marzo" to 2, "abril" to 3,
            "mayo" to 4, "junio" to 5, "julio" to 6, "agosto" to 7,
            "septiembre" to 8, "setiembre" to 8, "octubre" to 9,
            "noviembre" to 10, "diciembre" to 11,
            "january" to 0, "february" to 1, "march" to 2, "april" to 3,
            "may" to 4, "june" to 5, "july" to 6, "august" to 7,
            "september" to 8, "october" to 9, "november" to 10,
            "december" to 11
        )
        when {
            cleanDate.contains("pasado manana") || clean.contains("day after tomorrow") -> {
                cal.add(Calendar.DAY_OF_YEAR, 2); hasDate = true
            }
            cleanDate.contains("manana") || cleanDate.contains("tomorrow") -> {
                cal.add(Calendar.DAY_OF_YEAR, 1); hasDate = true
            }
            cleanDate.contains("hoy") || cleanDate.contains("today") ||
                cleanDate.contains("esta tarde") || cleanDate.contains("esta noche") ||
                cleanDate.contains("tonight") -> hasDate = true
            else -> {
                val monthDay = Regex("(\\d{1,2}) de (${months.joinToString("|") { it.first }})")
                    .find(cleanDate)
                val dayMonth = Regex("(${months.joinToString("|") { it.first }}) (\\d{1,2})")
                    .find(cleanDate)
                val weekday = weekdays.firstOrNull {
                    Regex("\\b${it.first}\\b").containsMatchIn(cleanDate)
                }
                val dayOnly = Regex("\\b(?:el|dia|day) (\\d{1,2})\\b").find(cleanDate)
                when {
                    monthDay != null -> {
                        val day = monthDay.groupValues[1].toIntOrNull() ?: 1
                        val month = months.first { it.first == monthDay.groupValues[2] }.second
                        cal.set(Calendar.MONTH, month)
                        cal.set(Calendar.DAY_OF_MONTH, day.coerceIn(1, 28))
                        if (cal.timeInMillis < startOfToday()) cal.add(Calendar.YEAR, 1)
                        hasDate = true
                    }
                    dayMonth != null -> {
                        val month = months.first { it.first == dayMonth.groupValues[1] }.second
                        val day = dayMonth.groupValues[2].toIntOrNull() ?: 1
                        cal.set(Calendar.MONTH, month)
                        cal.set(Calendar.DAY_OF_MONTH, day.coerceIn(1, 28))
                        if (cal.timeInMillis < startOfToday()) cal.add(Calendar.YEAR, 1)
                        hasDate = true
                    }
                    weekday != null -> {
                        var add = (weekday.second - cal.get(Calendar.DAY_OF_WEEK) + 7) % 7
                        if (add == 0 && (cleanDate.contains("proximo") ||
                                cleanDate.contains("next"))) add = 7
                        cal.add(Calendar.DAY_OF_YEAR, add)
                        hasDate = true
                    }
                    dayOnly != null -> {
                        val day = dayOnly.groupValues[1].toIntOrNull() ?: 0
                        if (day in 1..31) {
                            cal.set(Calendar.DAY_OF_MONTH, day.coerceIn(1, 28))
                            if (cal.timeInMillis < startOfToday()) {
                                cal.add(Calendar.MONTH, 1)
                            }
                            hasDate = true
                        }
                    }
                }
            }
        }
        // Hora: "a las 3", "a la 1", "at 3", "3 30" (3:30 sin dos puntos),
        // "3 de la tarde", "3 pm".
        var hour = -1
        var minute = 0
        val atTime = Regex("\\b(?:a las|a la|at) (\\d{1,2})(?: (\\d{2}))?\\b").find(clean)
        val bareTime = Regex("\\b(\\d{1,2})(?: (\\d{2}))? (?:pm|am|de la tarde|de la noche|de la manana)\\b")
            .find(clean)
        val timeMatch = atTime ?: bareTime
        if (timeMatch != null) {
            hour = timeMatch.groupValues[1].toIntOrNull() ?: -1
            minute = timeMatch.groupValues.getOrElse(2) { "" }.toIntOrNull() ?: 0
            if (minute > 59) minute = 0
        }
        if (hour < 0) {
            return if (hasDate) {
                cal.set(Calendar.HOUR_OF_DAY, 9)
                cal.set(Calendar.MINUTE, 0)
                Pair(cal.timeInMillis, false)
            } else Pair(0L, false)
        }
        val afternoon = clean.contains("de la tarde") || clean.contains("de la noche") ||
            clean.contains("esta tarde") || clean.contains("esta noche") ||
            Regex("\\bpm\\b").containsMatchIn(clean)
        val morning = clean.contains("de la manana") ||
            Regex("\\bam\\b").containsMatchIn(clean)
        if (afternoon && hour < 12) hour += 12
        if (morning && hour == 12) hour = 0
        cal.set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
        cal.set(Calendar.MINUTE, minute)
        if (!hasDate && cal.timeInMillis <= now.timeInMillis) {
            // Sin am/pm claro: prueba +12h hoy antes de pasar a manana.
            if (!afternoon && !morning && hour < 12) {
                cal.add(Calendar.HOUR_OF_DAY, 12)
            }
            if (cal.timeInMillis <= now.timeInMillis) cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return Pair(cal.timeInMillis, true)
    }

    /**
     * De una frase de agendar saca titulo/nombre, fecha/hora y nota.
     * "agendame una cita con Juan manana a las 3" -> Juan, manana 3pm.
     */
    private fun parseAppointmentSpeech(
        original: String, clean: String
    ): Triple<String, Pair<Long, Boolean>, String> {
        val whenParsed = parseDateTime(clean)
        var text = " " + original.trim() + " "
        val stripPatterns = listOf(
            "(?i)\\b(ag[eé]ndame|ag[eé]ndalo|ag[eé]ndala|agenda|agendar|cr[eé]ame|crea|crear|h[aá]zme|ponme|pon|ap[uú]ntame|ap[uú]ntalo|apunta|gu[aá]rdame|guarda|schedule|book|add|create|set up)\\b",
            "(?i)\\b(una cita|la cita|cita|un cliente|el cliente|cliente|esto|eso|en mi agenda|en la agenda|a mi agenda|to my calendar|to my agenda|an appointment|appointment|a client|the client|client|for me)\\b",
            "(?i)\\b(pasado ma[ñn]ana|ma[ñn]ana|hoy|esta tarde|esta noche|tomorrow|today|tonight|day after tomorrow)\\b",
            "(?i)\\b(lunes|martes|mi[eé]rcoles|jueves|viernes|s[aá]bado|domingo|monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b",
            "(?i)\\b(pr[oó]ximo|next)\\b",
            "(?i)\\b\\d{1,2} de (enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|setiembre|octubre|noviembre|diciembre)\\b",
            "(?i)\\b(january|february|march|april|may|june|july|august|september|october|november|december) \\d{1,2}\\b",
            "(?i)\\b(el|d[ií]a|day) \\d{1,2}\\b",
            "(?i)\\b(a las|a la|at) \\d{1,2}(:\\d{2}| \\d{2})?\\b",
            "(?i)\\b\\d{1,2}(:\\d{2}| \\d{2})? ?(pm|am|de la tarde|de la noche|de la ma[ñn]ana)\\b",
            "(?i)\\b(de la tarde|de la noche|de la ma[ñn]ana)\\b"
        )
        for (pattern in stripPatterns) {
            text = text.replace(Regex(pattern), " ")
        }
        var title = text.replace(Regex("\\s+"), " ").trim()
            .trim(',', ':', '.', ';', '-').trim()
        // Conectores que quedan al principio: "con Juan", "para Juan", "a Juan".
        title = title.replace(
            Regex("(?i)^(con|para|a|de|que|por favor|please)\\s+"), ""
        ).trim().trim(',', ':', '.').trim()
        // "corte a Juan" / "corte para Juan" -> Juan (la nota guarda el resto).
        val corteMatch = Regex("(?i)^corte (?:a|para|de) (.+)$").find(title)
        if (corteMatch != null) title = corteMatch.groupValues[1].trim()
        val note = if (title.isNotBlank() &&
            normalize(original).length > normalize(title).length + 12
        ) original.trim() else ""
        return Triple(title, whenParsed, note)
    }

    /** True si la frase pide agendar/crear una cita (no consultar ni abrir). */
    private fun isAppointmentCreatePhrase(clean: String): Boolean {
        if (clean.contains("que citas") || clean.contains("mis citas") ||
            clean.contains("abre") || clean.contains("muestrame") ||
            clean.contains("borra") || clean.contains("cancela la cita") ||
            clean.contains("what appointments") || clean.contains("show")
        ) return false
        val starts = listOf(
            "agendame", "agendalo", "agendala", "agenda ", "agendar",
            "creame una cita", "crea una cita", "crear una cita",
            "creame una agenda", "hazme una cita", "ponme una cita",
            "pon una cita", "ponme en la agenda", "ponlo en la agenda",
            "ponla en la agenda", "guardalo en la agenda",
            "guardala en la agenda", "agenda esto", "agendame esto",
            "quiero agendar", "necesito agendar", "anotame en la agenda",
            "guardame esto en la agenda", "pon esto en mi agenda",
            "pon esto en la agenda",
            "schedule", "book an appointment", "book a client",
            "add an appointment", "create an appointment",
            "add to my calendar", "add to my agenda"
        )
        if (starts.any { clean == it.trim() || clean.startsWith(it) }) return true
        if (clean.contains("una cita") && (
                clean.contains("quiero") || clean.contains("necesito") ||
                    clean.contains("haz") || clean.contains("pon") ||
                    clean.contains("crea") || clean.contains("agenda") ||
                    clean.contains("guarda") || clean.contains("apunta")
                )) return true
        if ((clean.contains("en mi agenda") || clean.contains("en la agenda")) &&
            (clean.contains("pon") || clean.contains("guarda") ||
                clean.contains("anota") || clean.contains("agenda") ||
                clean.contains("apunta"))) return true
        if ((clean.startsWith("apuntame") || clean.startsWith("apunta")) &&
            (clean.contains("cita") || clean.contains("cliente") ||
                parseDateTime(clean).first > 0L)) return true
        return false
    }

    /** Guarda la cita de la frase y confirma hablando. True si la manejo. */
    private fun handleAppointmentCreate(userText: String, clean: String): Boolean {
        val (title, whenParsed, note) = parseAppointmentSpeech(userText, clean)
        if (title.isBlank()) {
            pendingAppointment = true
            speakAndShow(t(
                "Claro, Roa, te lo agendo aquí mismo. Dime el nombre y cuándo, " +
                    "por ejemplo: Juan mañana a las 3.",
                "Of course, Roa, I'll schedule it right here. Tell me the name " +
                    "and when, for example: Juan tomorrow at 3."
            ))
            return true
        }
        val appt = addAppointment(title, whenParsed.first, whenParsed.second, note)
        val alertTxt = if (appt.hasTime && appt.ts > System.currentTimeMillis())
            t(" Te aviso hablando 15 minutos antes y a la hora.",
                " I'll remind you out loud 15 minutes before and at the time.")
            else ""
        speakAndShow(t(
            "Agendado, Roa: ${describeAppointment(appt)}. " +
                "Queda guardado aquí en tu tablet.$alertTxt",
            "Scheduled, Roa: ${describeAppointment(appt)}. " +
                "It's saved here on your tablet.$alertTxt"
        ))
        return true
    }

    private fun readAppointmentsAloud(todayOnly: Boolean) {
        val all = sortedAppointments(loadAppointments())
        val upcoming = all.filter { it.ts == 0L || it.ts >= startOfToday() }
        val shown = if (todayOnly) upcoming.filter { isToday(it.ts) } else upcoming
        if (shown.isEmpty()) {
            speakAndShow(
                if (todayOnly) t(
                    "Hoy no tienes citas en tu agenda, Roa." +
                        if (upcoming.isNotEmpty())
                            " Tienes ${upcoming.size} más adelante; dime qué citas tengo y te las leo."
                        else " Dime agéndame y el nombre, y te la creo aquí mismo.",
                    "You have no appointments today, Roa." +
                        if (upcoming.isNotEmpty())
                            " You have ${upcoming.size} coming up; ask what appointments do I have."
                        else " Say schedule and the name, and I'll create it right here."
                )
                else t(
                    "No tienes citas en tu agenda todavía, Roa. " +
                        "Dime agéndame, el nombre y la hora, y te la creo aquí mismo.",
                    "You have no appointments yet, Roa. " +
                        "Say schedule, the name and the time, and I'll create it right here."
                )
            )
            return
        }
        val sb = StringBuilder(
            if (todayOnly) t("Hoy tienes ${shown.size} cita${if (shown.size == 1) "" else "s"}, Roa. ",
                "Today you have ${shown.size} appointment${if (shown.size == 1) "" else "s"}, Roa. ")
            else t("Estas son tus citas, Roa. ", "These are your appointments, Roa. ")
        )
        for ((index, appt) in shown.take(8).withIndex()) {
            sb.append(index + 1).append(": ").append(describeAppointment(appt)).append(". ")
        }
        if (shown.size > 8) {
            sb.append(t("Y más en pantalla, en el botón Citas.",
                "And more on screen, in the Appointments button."))
        }
        speakAndShow(sb.toString())
    }

    /** Pantalla propia de citas/agenda: ver, agregar y borrar sin salir de la app. */
    private fun showAppointments(todayOnly: Boolean = false) {
        val all = sortedAppointments(loadAppointments())
        val shown = if (todayOnly) all.filter { isToday(it.ts) }
            else all.filter { it.ts == 0L || it.ts >= startOfToday() }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        container.addView(label(
            t("Tu agenda vive aquí en la tablet. Se guarda sola y no se borra al cerrar la app.",
                "Your agenda lives here on the tablet. It saves itself and is not deleted when you close the app."),
            16f, dialogText()
        ))
        val nameInput = EditText(this).apply {
            hint = t("Nombre del cliente / cita", "Client name / appointment")
            textSize = 18f
            setTextColor(dialogText()); setHintTextColor(dialogMuted())
        }
        val whenInput = EditText(this).apply {
            hint = t("Cuándo (opcional): mañana a las 3, viernes 10 am...",
                "When (optional): tomorrow at 3, Friday 10 am...")
            textSize = 18f
            setTextColor(dialogText()); setHintTextColor(dialogMuted())
        }
        container.addView(nameInput)
        container.addView(whenInput)
        container.addView(Button(this).apply {
            text = t("Agregar cita", "Add appointment"); isAllCaps = false
            textSize = 19f
            setOnClickListener {
                val title = nameInput.text.toString().trim()
                if (title.isEmpty()) {
                    toast(t("Pon el nombre, Roa.", "Enter the name, Roa."))
                } else {
                    val whenTxt = whenInput.text.toString().trim()
                    val parsed = parseDateTime(normalize(whenTxt))
                    addAppointment(title, parsed.first, parsed.second,
                        if (parsed.first == 0L) whenTxt else "")
                    toast(t("Cita agregada, Roa.", "Appointment added, Roa."))
                    showAppointments(todayOnly)
                }
            }
        })
        container.addView(Button(this).apply {
            text = if (todayOnly) t("Ver todas las citas", "See all appointments")
                else t("Ver solo hoy", "See today only")
            isAllCaps = false
            setOnClickListener { showAppointments(!todayOnly) }
        })
        container.addView(sectionTitle(
            if (todayOnly) t("Citas de hoy", "Today's appointments")
            else t("Tus citas", "Your appointments")
        ))
        if (shown.isEmpty()) {
            container.addView(label(
                if (todayOnly) t(
                    "Hoy no tienes citas. Agrégala arriba o dime por voz: agéndame Juan mañana a las 3.",
                    "No appointments today. Add one above or tell me by voice: schedule Juan tomorrow at 3.")
                else t(
                    "No tienes citas todavía. Agrégala arriba o dime por voz: agéndame Juan mañana a las 3.",
                    "No appointments yet. Add one above or tell me by voice: schedule Juan tomorrow at 3."),
                16f, dialogMuted()
            ).apply { setPadding(0, dp(10), 0, dp(8)) })
        }
        for (appt in shown) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(8), 0, dp(8))
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(label(appt.title, 20f, dialogText(), bold = true))
            col.addView(label(formatWhen(appt), 16f, dialogMuted()))
            if (appt.note.isNotBlank() &&
                normalize(appt.note) != normalize(appt.title)) {
                col.addView(label(appt.note, 15f, dialogMuted()))
            }
            row.addView(col)
            row.addView(Button(this).apply {
                text = t("Borrar", "Delete"); isAllCaps = false
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity, dialogTheme())
                        .setTitle(t("¿Borrar esta cita?", "Delete this appointment?"))
                        .setMessage(describeAppointment(appt))
                        .setPositiveButton(t("Sí, borrar", "Yes, delete")) { _, _ ->
                            deleteAppointment(appt.id)
                            toast(t("Cita borrada, Roa.", "Appointment deleted, Roa."))
                            showAppointments(todayOnly)
                        }
                        .setNegativeButton(t("No", "No"), null)
                        .show()
                }
            })
            container.addView(row)
        }
        val scroll = ScrollView(this).apply { addView(container) }
        appointmentsDialog?.dismiss()
        appointmentsDialog = AlertDialog.Builder(this, dialogTheme())
            .setTitle(if (todayOnly) t("Agenda de hoy", "Today's agenda")
                else t("Citas de Roa Barber", "Roa Barber appointments"))
            .setView(scroll)
            .setNegativeButton(t("Cerrar", "Close")) { _, _ -> appointmentsDialog = null }
            .show()
    }

    private fun speakAndShow(text: String) {
        showStatus(text)
        speak(text)
    }

    // ------------------------------------------ Control total por voz
    // Comandos locales (espanol e ingles) ANTES de mandar a OpenAI.

    private fun setLanguage(code: String) {
        prefs.edit().putString(KEY_LANG, code).apply()
        applyTtsLanguage()
        refreshUi()
    }

    private fun setTheme(theme: String, light: Boolean) {
        prefs.edit().putString(KEY_THEME, theme).putBoolean(KEY_LIGHT, light).apply()
        refreshUi()
    }

    private fun handleUserSpeech(userText: String) {
        lastInteractionMs = System.currentTimeMillis()
        if (saverOverlay?.visibility == View.VISIBLE) hideScreensaver()
        val clean = normalize(userText)

        // Confirmacion hablada de borrado pendiente.
        if (pendingDeleteAll || pendingDeleteId != null ||
            pendingDeleteAppointmentId != null) {
            when {
                clean == "si" || clean.startsWith("si ") || clean == "yes" ||
                    clean.startsWith("yes ") || clean.contains("confirmo") ||
                    clean.contains("borralo") || clean.contains("dale") ||
                    clean.contains("delete it") -> {
                    if (pendingDeleteAppointmentId != null) {
                        val apptId = pendingDeleteAppointmentId
                        pendingDeleteAppointmentId = null
                        val removedAppt = if (apptId != null)
                            deleteAppointment(apptId) else null
                        speakAndShow(
                            if (removedAppt != null) t(
                                "Listo, Roa. Borré la cita: ${describeAppointment(removedAppt)}.",
                                "Done, Roa. Deleted the appointment: ${describeAppointment(removedAppt)}.")
                            else t("Esa cita ya no estaba, Roa.",
                                "That appointment was already gone, Roa.")
                        )
                    } else if (pendingDeleteAll) {
                        saveNotes(emptyList())
                        pendingDeleteAll = false
                        speakAndShow(t("Listo, Roa. Borré todo lo guardado.",
                            "Done, Roa. I deleted everything saved."))
                    } else {
                        val id = pendingDeleteId
                        pendingDeleteId = null
                        val notes = loadNotes()
                        val removed = notes.firstOrNull { it.id == id }
                        saveNotes(notes.filter { it.id != id })
                        speakAndShow(
                            if (removed != null) t("Listo, Roa. Borré: ${removed.text}",
                                "Done, Roa. Deleted: ${removed.text}")
                            else t("Esa nota ya no estaba, Roa.",
                                "That note was already gone, Roa.")
                        )
                    }
                    return
                }
                clean == "no" || clean.startsWith("no ") || clean.contains("cancela") ||
                    clean.contains("cancel") -> {
                    pendingDeleteAll = false
                    pendingDeleteId = null
                    pendingDeleteAppointmentId = null
                    speakAndShow(t("Tranquilo, Roa. No borré nada.",
                        "No worries, Roa. I didn't delete anything."))
                    return
                }
                else -> {
                    pendingDeleteAll = false
                    pendingDeleteId = null
                    pendingDeleteAppointmentId = null
                }
            }
        }

        if (isHangupPhrase(userText)) {
            endCall(showMessage = false)
            val msg = t("Hasta luego, Roa. Aquí sigo cuando me necesites.",
                "See you later, Roa. I'm here whenever you need me.")
            showStatus(msg)
            speak(msg)
            return
        }

        // Completar un pedido pendiente: "agendame" -> "Juan manana a las 3".
        if (pendingAppointment) {
            pendingAppointment = false
            if (clean != "cancela" && clean != "cancel" && clean != "no") {
                handleAppointmentCreate(userText, clean)
                return
            }
        }
        if (pendingNote) {
            pendingNote = false
            if (clean != "cancela" && clean != "cancel" && clean != "no") {
                addNote(userText.trim())
                speakAndShow(t(
                    "Nota creada, Roa: ${userText.trim()}. Queda en tus notas de la tablet.",
                    "Note created, Roa: ${userText.trim()}. It's in your notes on the tablet."))
                return
            }
        }
        if (pendingClient) {
            pendingClient = false
            if (clean != "cancela" && clean != "cancel" && clean != "no") {
                val parsedPending = parseClientSpeech("guarda el cliente $userText")
                if (parsedPending != null) {
                    saveClient(parsedPending.first, parsedPending.second)
                    speakAndShow(t(
                        "Guardado, Roa. ${parsedPending.first}: ${parsedPending.second}.",
                        "Saved, Roa. ${parsedPending.first}: ${parsedPending.second}."))
                    return
                }
            }
        }

        // Idioma por voz.
        if (clean.contains("habla ingles") || clean.contains("en ingles") ||
            clean.contains("speak english") || clean.contains("switch to english")
        ) {
            setLanguage("en")
            speakAndShow("Done, Roa. Now I'm speaking English with you.")
            return
        }
        if (clean.contains("habla espanol") || clean.contains("en espanol") ||
            clean.contains("speak spanish") || clean.contains("switch to spanish")
        ) {
            setLanguage("es")
            speakAndShow("Listo, Roa. Ahora te hablo en español.")
            return
        }

        // Temas y claro/oscuro por voz.
        if (clean.contains("tema azul") || clean.contains("blue theme") ||
            clean.contains("pon azul") || clean.contains("tema neon")
        ) {
            setTheme("blue", isLight())
            speakAndShow(t("Listo, Roa. Tema azul neón puesto.",
                "Done, Roa. Blue neon theme is on."))
            return
        }
        if (clean.contains("tema dorado") || clean.contains("gold theme") ||
            clean.contains("tema negro") || clean.contains("black theme")
        ) {
            setTheme("gold", isLight())
            speakAndShow(t("Listo, Roa. Tema negro y dorado puesto.",
                "Done, Roa. Black and gold theme is on."))
            return
        }
        if (clean.contains("modo claro") || clean.contains("light mode") ||
            clean.contains("pon claro")
        ) {
            setTheme(themeName(), true)
            speakAndShow(t("Listo, Roa. Modo claro puesto.",
                "Done, Roa. Light mode is on."))
            return
        }
        if (clean.contains("modo oscuro") || clean.contains("dark mode") ||
            clean.contains("pon oscuro")
        ) {
            setTheme(themeName(), false)
            speakAndShow(t("Listo, Roa. Modo oscuro puesto.",
                "Done, Roa. Dark mode is on."))
            return
        }

        // Actualizaciones por voz.
        if (clean.contains("busca actualizacion") || clean.contains("buscar actualizacion") ||
            clean.contains("hay actualizacion") || clean.contains("check for updates") ||
            clean.contains("check for update") || clean.contains("any update")
        ) {
            showSettings(openUpdates = true)
            speakAndShow(t("Te abro Actualizaciones y reviso si hay una versión nueva, Roa.",
                "Opening Updates and checking for a new version, Roa."))
            checkForUpdate()
            return
        }

        // Ajustes por voz.
        if (clean.contains("abre ajustes") || clean.contains("open settings") ||
            clean == "ajustes" || clean == "settings"
        ) {
            showSettings()
            speakAndShow(t("Te abro los Ajustes, Roa.", "Opening Settings, Roa."))
            return
        }

        // Square / Google Calendar SOLO si Roa lo pide explicito por voz.
        // Todo lo demas (citas, agenda, notas, clientes, recordatorios)
        // vive dentro de la app, sin navegador ni apps externas.
        if (clean.contains("abre square") || clean.contains("abrir square") ||
            clean.contains("open square")
        ) {
            speakAndShow(t("Te abro Square, Roa, como me pediste.",
                "Opening Square, Roa, as you asked."))
            openExternalAfterSpeaking { openSquare() }
            return
        }
        if (clean.contains("google calendar") || clean.contains("calendario de google")) {
            speakAndShow(t("Te abro Google Calendar, Roa, como me pediste.",
                "Opening Google Calendar, Roa, as you asked."))
            openExternalAfterSpeaking { openGoogleCalendar() }
            return
        }

        // Borrar una cita por voz, con confirmacion hablada.
        val deleteAppt = Regex(
            "(?:borra|elimina|cancela|quita) (?:la cita|mi cita|esa cita|esta cita)" +
                "(?: de| con| para)? ?(.*)"
        ).find(clean) ?: Regex(
            "(?:delete|cancel) (?:the appointment|my appointment|appointment)" +
                "(?: with| for)? ?(.*)"
        ).find(clean)
        if (deleteAppt != null) {
            val name = deleteAppt.groupValues[1].trim()
            val upcoming = sortedAppointments(loadAppointments())
                .filter { it.ts == 0L || it.ts >= startOfToday() }
            val found = if (name.isBlank()) upcoming.firstOrNull()
                else upcoming.firstOrNull {
                    normalize(it.title).contains(name) ||
                        name.contains(normalize(it.title))
                }
            if (found == null) {
                speakAndShow(t(
                    "No encontré esa cita en tu agenda, Roa. Dime qué citas tengo y te las leo.",
                    "I couldn't find that appointment, Roa. Ask what appointments do I have and I'll read them."))
            } else {
                pendingDeleteAppointmentId = found.id
                speakAndShow(t(
                    "¿Borro la cita de ${describeAppointment(found)}, Roa? Dime sí o no.",
                    "Delete the appointment ${describeAppointment(found)}, Roa? Say yes or no."))
            }
            return
        }

        // Consultar citas/agenda por voz: se lee de la agenda propia.
        if (clean.contains("que tengo hoy") || clean.contains("que citas tengo hoy") ||
            clean.contains("citas de hoy") || clean.contains("agenda de hoy") ||
            clean.contains("what do i have today") ||
            clean.contains("appointments today") || clean.contains("today s appointments")
        ) {
            readAppointmentsAloud(todayOnly = true)
            return
        }
        if (clean.contains("que citas tengo") || clean.contains("cuales citas") ||
            clean.contains("que tengo en la agenda") ||
            clean.contains("que tengo en mi agenda") || clean == "mi agenda" ||
            clean.contains("leeme mi agenda") || clean.contains("leeme mis citas") ||
            clean.contains("que tengo agendado") ||
            clean.contains("what appointments") || clean == "my agenda" ||
            clean.contains("whats on my agenda") ||
            clean.contains("what is on my agenda")
        ) {
            readAppointmentsAloud(todayOnly = false)
            return
        }
        if (clean.contains("muestrame mis citas") || clean.contains("muestrame mi agenda") ||
            clean.contains("abre mis citas") || clean.contains("abre citas") ||
            clean.contains("abre las citas") || clean == "citas" ||
            clean.contains("ver mis citas") || clean.contains("ensename mis citas") ||
            clean.contains("show my appointments") || clean.contains("open appointments") ||
            clean == "appointments"
        ) {
            val count = loadAppointments()
                .count { it.ts == 0L || it.ts >= startOfToday() }
            showAppointments()
            speakAndShow(t(
                "Te muestro tus citas aquí mismo, Roa. Tienes $count en tu agenda.",
                "Showing your appointments right here, Roa. You have $count on your agenda."))
            return
        }
        if (clean.contains("abre la agenda") || clean.contains("abre agenda") ||
            clean.contains("abrir agenda") || clean == "agenda" ||
            clean.contains("muestrame la agenda") || clean.contains("open agenda") ||
            clean.contains("open calendar") || clean.contains("open my calendar")
        ) {
            val count = loadAppointments().count { isToday(it.ts) }
            showAppointments(todayOnly = true)
            speakAndShow(t(
                "Te muestro tu agenda de hoy aquí mismo, Roa. Hoy tienes $count cita${if (count == 1) "" else "s"}.",
                "Showing today's agenda right here, Roa. Today you have $count appointment${if (count == 1) "" else "s"}."))
            return
        }

        // Clientes con su corte por voz (incluye "agendame un cliente...").
        // "agrega un cliente de 40" sin nombre es el contador, no esto.
        val clientPrefixes = listOf(
            "guarda el cliente", "guarda cliente", "guardame el cliente",
            "agrega el cliente", "agregame el cliente", "agrega cliente",
            "agendame un cliente", "agendame el cliente", "agenda un cliente",
            "agenda el cliente", "anade el cliente", "añade el cliente",
            "apuntame un cliente", "apuntame el cliente",
            "creame este cliente", "creame un cliente", "creame el cliente",
            "crea este cliente", "crea un cliente", "crea el cliente",
            "hazme un cliente", "agrega un cliente",
            "save client", "save the client", "add client", "add the client",
            "add a client", "create a client", "create this client",
            "schedule a client", "book a client"
        )
        val amountOnlyClient = Regex(
            "^(agrega|anade|añade|add) (un cliente|a client|one client)( de)? [0-9]"
        ).containsMatchIn(clean)
        if (!amountOnlyClient && clean != "agrega un cliente" &&
            clean != "add a client" && clientPrefixes.any { clean.startsWith(it) }) {
            val parsed = parseClientSpeech(userText)
            if (parsed == null) {
                pendingClient = true
                speakAndShow(t(
                    "Claro, Roa, te lo guardo aquí mismo. Dime el nombre y el corte, " +
                        "por ejemplo: Juan, corte fade.",
                    "Of course, Roa, I'll save him right here. Tell me the name " +
                        "and the cut, for example: Juan, fade cut."))
            } else {
                saveClient(parsed.first, parsed.second)
                // Si tambien dijo fecha/hora, queda agendado de una vez.
                val whenParsed = parseDateTime(clean)
                if (whenParsed.first > 0L) {
                    val appt = addAppointment(
                        parsed.first, whenParsed.first, whenParsed.second,
                        t("Corte: ${parsed.second}", "Cut: ${parsed.second}"))
                    speakAndShow(t(
                        "Guardado y agendado, Roa. ${parsed.first}: ${parsed.second}, " +
                            "${formatWhen(appt)}. Te aviso 15 minutos antes y a la hora. " +
                            "Todo aquí en tu tablet.",
                        "Saved and scheduled, Roa. ${parsed.first}: ${parsed.second}, " +
                            "${formatWhen(appt)}. I'll remind you 15 minutes before " +
                            "and at the time. All here on your tablet."))
                } else {
                    speakAndShow(t(
                        "Guardado, Roa. ${parsed.first}: ${parsed.second}. " +
                            "Queda en tus clientes de la tablet.",
                        "Saved, Roa. ${parsed.first}: ${parsed.second}. " +
                            "He's in your clients on the tablet."))
                }
            }
            return
        }
        val cutQuery = Regex("(?:que corte tiene|what cut does) (.+)").find(clean)
        if (cutQuery != null) {
            val name = cutQuery.groupValues[1].trim().removeSuffix(" have").trim()
            val found = findClient(name)
            speakAndShow(
                if (found != null) t("${found.first} se hace: ${found.second}, Roa.",
                    "${found.first} gets: ${found.second}, Roa.")
                else t("No tengo a $name guardado todavía, Roa. Dime guarda el cliente $name y su corte.",
                    "I don't have $name saved yet, Roa. Say save client $name and his cut.")
            )
            return
        }
        if (clean.contains("muestrame mis clientes") || clean.contains("show my clients") ||
            clean.contains("abre mis clientes") || clean.contains("lista de clientes") ||
            clean.contains("abre clientes") || clean == "clientes"
        ) {
            showClientList()
            speakAndShow(t("Te muestro tus clientes y su corte aquí mismo, Roa.",
                "Showing your clients and their cuts right here, Roa."))
            return
        }

        // Agendar una cita por voz: se crea en la agenda propia, al momento.
        if (isAppointmentCreatePhrase(clean)) {
            handleAppointmentCreate(userText, clean)
            return
        }

        // Recordatorios por voz.
        if (clean.startsWith("recuerdame") || clean.startsWith("remind me") ||
            clean.contains("pon un recordatorio") || clean.contains("set a reminder")
        ) {
            val parsed = parseReminderSpeech(userText, clean)
            if (parsed == null) {
                speakAndShow(t("Dime la hora y qué te recuerdo, Roa. Por ejemplo: recuérdame a las 3 que llame al cliente.",
                    "Tell me the time and what to remind you, Roa. For example: remind me at 3 to call the client."))
            } else {
                addReminder(parsed.second, parsed.first)
                val whenTxt = SimpleDateFormat("h:mm a", locale())
                    .format(java.util.Date(parsed.first))
                speakAndShow(t("Listo, Roa. A las $whenTxt te recuerdo: ${parsed.second}.",
                    "Done, Roa. At $whenTxt I'll remind you: ${parsed.second}."))
            }
            return
        }
        if (clean.contains("mis recordatorios") || clean.contains("my reminders") ||
            clean.contains("que recordatorios tengo")
        ) {
            showReminders()
            val pending = loadReminders().count { it.third > System.currentTimeMillis() }
            speakAndShow(t("Te muestro tus recordatorios, Roa. Tienes $pending pendiente${if (pending == 1) "" else "s"}.",
                "Showing your reminders, Roa. You have $pending pending."))
            return
        }

        // Contador de clientes por voz.
        if (clean.contains("suma un cliente") || clean.contains("agrega un cliente") ||
            clean.contains("anade un cliente") || clean.contains("add a client") ||
            clean.contains("add one client") || clean == "un cliente mas"
        ) {
            val amount = Regex("(\\d+(?:\\.\\d+)?)").find(clean)
                ?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            val (count, total) = addClient(amount)
            speakAndShow(t(
                "Sumado, Roa. Llevas $count cliente${if (count == 1) "" else "s"} hoy" +
                    if (total > 0) " y ${money(total)} ganado hoy." else ".",
                "Added, Roa. You have $count client${if (count == 1) "" else "s"} today" +
                    if (total > 0) " and ${money(total)} earned today." else "."
            ))
            return
        }
        if (clean.contains("cuantos clientes") || clean.contains("how many clients")) {
            val (count, _) = todayClients()
            speakAndShow(t(
                "Llevas $count cliente${if (count == 1) "" else "s"} hoy, Roa.",
                "You have $count client${if (count == 1) "" else "s"} today, Roa."
            ))
            return
        }
        if (clean.contains("cuanto llevo hoy") || clean.contains("cuanto he ganado") ||
            clean.contains("how much have i made") || clean.contains("how much today")
        ) {
            val (count, total) = todayClients()
            speakAndShow(t(
                "Hoy llevas ${money(total)} con $count cliente${if (count == 1) "" else "s"}, Roa.",
                "Today you're at ${money(total)} with $count client${if (count == 1) "" else "s"}, Roa."
            ))
            return
        }

        // Guardar / crear nota por voz: "creame una nota...", "anota...".
        val savePrefixes = listOf(
            "creame una nota", "crea una nota", "crear una nota",
            "creame nota", "hazme una nota", "ponme una nota",
            "create a note", "make a note", "add a note",
            "guarda esto", "guardame esto", "guarda", "guardame",
            "anota esto", "anotame", "anota",
            "recuerda que", "recuerdame que", "recuerda",
            "apunta esto", "apuntame", "apunta",
            "save this", "save", "note this", "note",
            "remember that", "remember", "write down"
        )
        for (prefix in savePrefixes) {
            if (clean == prefix || clean.startsWith("$prefix ")) {
                var content = extractAfterPrefix(userText, prefix)
                if (content.lowercase(locale()).startsWith("que ")) {
                    content = content.drop(4).trim()
                }
                if (content.isBlank()) {
                    pendingNote = true
                    speakAndShow(t(
                        "Claro, Roa. Dime qué quieres que ponga en la nota.",
                        "Of course, Roa. Tell me what to put in the note."))
                } else {
                    addNote(content)
                    speakAndShow(t(
                        "Nota creada, Roa: $content. Queda en tus notas de la tablet.",
                        "Note created, Roa: $content. It's in your notes on the tablet."))
                }
                return
            }
        }

        // Leer lo guardado.
        if (clean.contains("que tengo guardado") || clean.contains("que tengo en la agenda") ||
            clean.contains("que tengo en mis notas") || clean.contains("leeme mis notas") ||
            clean.contains("leeme lo guardado") || clean.contains("que guardaste") ||
            clean == "mis notas" || clean.contains("que tengo anotado") ||
            clean.contains("what do i have saved") || clean.contains("read my notes") ||
            clean.contains("whats on my agenda") || clean.contains("what is on my agenda")
        ) {
            readNotesAloud()
            return
        }

        // Mostrar / ocultar notas.
        if ((clean.contains("muestrame") || clean.contains("show")) &&
            (clean.contains("nota") || clean.contains("guardado") ||
                clean.contains("notes")) ||
            clean.contains("abre mis notas") || clean.contains("abre las notas") ||
            clean.contains("ver mis notas") || clean.contains("ensename mis notas") ||
            clean.contains("open my notes") || clean.contains("show my notes")
        ) {
            val count = loadNotes().size
            showNotes()
            speakAndShow(
                if (count == 0) t("Te muestro tus notas, Roa. Todavía no tienes nada guardado.",
                    "Showing your notes, Roa. You have nothing saved yet.")
                else t("Te muestro tus notas, Roa. Tienes $count guardado${if (count == 1) "" else "s"}.",
                    "Showing your notes, Roa. You have $count saved.")
            )
            return
        }
        if (clean.contains("oculta") || clean.contains("cierra las notas") ||
            clean.contains("cierra mis notas") || clean.contains("quita las notas") ||
            clean.contains("cierra las citas") || clean.contains("cierra la agenda") ||
            clean.contains("close my notes") || clean.contains("hide my notes")
        ) {
            notesDialog?.dismiss()
            notesDialog = null
            appointmentsDialog?.dismiss()
            appointmentsDialog = null
            speakAndShow(t("Listo, Roa. Cerré eso.", "Done, Roa. Closed that."))
            return
        }

        // Borrar con confirmacion hablada.
        if (clean.contains("borra todo") || clean.contains("elimina todo lo guardado") ||
            clean.contains("delete everything")
        ) {
            if (loadNotes().isEmpty()) {
                speakAndShow(t("No tienes nada guardado, Roa. No hay nada que borrar.",
                    "You have nothing saved, Roa. Nothing to delete."))
            } else {
                pendingDeleteAll = true
                speakAndShow(t("¿Seguro que borro todo lo guardado, Roa? Dime sí o no.",
                    "Are you sure I should delete everything saved, Roa? Say yes or no."))
            }
            return
        }
        if (clean.contains("borra eso") || clean.contains("borra la ultima") ||
            clean.contains("elimina eso") || clean.contains("borra esa nota") ||
            clean.contains("delete that")
        ) {
            val last = loadNotes().lastOrNull()
            if (last == null) {
                speakAndShow(t("No tienes notas guardadas, Roa.",
                    "You have no saved notes, Roa."))
            } else {
                pendingDeleteId = last.id
                speakAndShow(t("¿Borro esta nota, Roa? ${last.text}. Dime sí o no.",
                    "Delete this note, Roa? ${last.text}. Say yes or no."))
            }
            return
        }
        val deleteNumber = Regex("(?:borra la nota|delete note) (\\d+)").find(clean)
        if (deleteNumber != null) {
            val index = deleteNumber.groupValues[1].toIntOrNull()?.minus(1) ?: -1
            val note = loadNotes().getOrNull(index)
            if (note == null) {
                speakAndShow(t("No encontré esa nota, Roa.", "I couldn't find that note, Roa."))
            } else {
                pendingDeleteId = note.id
                speakAndShow(t("¿Borro la nota ${index + 1}, Roa? ${note.text}. Dime sí o no.",
                    "Delete note ${index + 1}, Roa? ${note.text}. Say yes or no."))
            }
            return
        }

        if (clean == "vuelve" || clean == "inicio" || clean.contains("vuelve al inicio") ||
            clean.contains("volver al inicio") || clean.contains("pantalla principal") ||
            clean.contains("go home") || clean == "home"
        ) {
            notesDialog?.dismiss()
            notesDialog = null
            appointmentsDialog?.dismiss()
            appointmentsDialog = null
            settingsDialog?.dismiss()
            settingsDialog = null
            speakAndShow(t("Listo, Roa. Estamos en el inicio, en llamada contigo.",
                "Done, Roa. We're home, still on the call with you."))
            return
        }

        askRemy(userText)
    }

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
            speakAndShow(t(
                "No tienes nada guardado todavía, Roa. Dime guarda esto y lo que quieras, y te lo anoto.",
                "You have nothing saved yet, Roa. Say save this and whatever you want, and I'll note it."
            ))
            return
        }
        val sb = StringBuilder(t("Esto tienes guardado, Roa. ", "Here's what you have saved, Roa. "))
        for ((index, note) in notes.withIndex()) {
            sb.append(index + 1).append(": ").append(note.text).append(". ")
            if (sb.length > 900) {
                sb.append(t("Y más cosas en pantalla, en el botón Notas.",
                    "And more on screen, in the Notes button."))
                break
            }
        }
        speakAndShow(sb.toString())
    }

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
            t("Tu agenda y notas guardadas en esta tablet. No se borran al cerrar la app.",
                "Your calendar and notes saved on this tablet. They are not deleted when you close the app."),
            16f, dialogText()
        ))
        val input = EditText(this).apply {
            hint = t("Escribe algo para guardar...", "Type something to save...")
            textSize = 18f
            setTextColor(dialogText())
            setHintTextColor(dialogMuted())
        }
        container.addView(input)

        val listLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (notes.isEmpty()) {
            listLayout.addView(label(
                t("Todavía no tienes nada guardado. Escríbelo arriba o dime por voz: guarda esto...",
                    "You have nothing saved yet. Type it above or tell me by voice: save this..."),
                17f, dialogMuted()
            ).apply { setPadding(0, dp(14), 0, dp(8)) })
        }
        val dateFormat = SimpleDateFormat("d MMM, h:mm a", locale())
        for ((index, note) in notes.withIndex()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(8), 0, dp(8))
            }
            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            textCol.addView(label("${index + 1}. ${note.text}", 19f, dialogText(), bold = true))
            if (note.ts > 0L) {
                textCol.addView(label(
                    dateFormat.format(java.util.Date(note.ts)), 14f, dialogMuted()
                ))
            }
            row.addView(textCol)
            row.addView(Button(this).apply {
                text = t("Borrar", "Delete")
                isAllCaps = false
                setOnClickListener { confirmDeleteNote(note) }
            })
            listLayout.addView(row)
        }
        val scroll = ScrollView(this).apply { addView(listLayout) }
        container.addView(scroll)

        notesDialog?.dismiss()
        notesDialog = AlertDialog.Builder(this, dialogTheme())
            .setTitle(t("Notas y agenda de Roa", "Roa's notes and calendar"))
            .setView(container)
            .setPositiveButton(t("Guardar nota", "Save note")) { _, _ ->
                val text = input.text.toString().trim()
                if (text.isNotEmpty()) {
                    addNote(text)
                    toast(t("Guardado, Roa.", "Saved, Roa."))
                }
                showNotes()
            }
            .setNegativeButton(t("Cerrar", "Close")) { _, _ -> notesDialog = null }
            .show()
    }

    private fun confirmDeleteNote(note: SavedNote) {
        AlertDialog.Builder(this, dialogTheme())
            .setTitle(t("¿Borrar esta nota?", "Delete this note?"))
            .setMessage(note.text)
            .setPositiveButton(t("Sí, borrar", "Yes, delete")) { _, _ ->
                saveNotes(loadNotes().filter { it.id != note.id })
                toast(t("Nota borrada, Roa.", "Note deleted, Roa."))
                showNotes()
            }
            .setNegativeButton(t("No", "No"), null)
            .show()
    }

    // ----------------------------------------------------------------- Remy

    /**
     * Si OpenAI confirmo guardar algo, deja un marcador al final y aqui se
     * guarda DE VERDAD en la tablet. El marcador nunca se lee en voz alta.
     */
    private fun processAiMarkers(reply: String): String {
        var cleanReply = reply
        val markerRegex = Regex(
            "\\[(GUARDAR_CITA|SAVE_APPOINTMENT|GUARDAR_NOTA|SAVE_NOTE|" +
                "GUARDAR_CLIENTE|SAVE_CLIENT)\\s*:\\s*([^\\]]+)\\]",
            RegexOption.IGNORE_CASE
        )
        for (match in markerRegex.findAll(reply)) {
            val kind = match.groupValues[1].uppercase(Locale.US)
            val payload = match.groupValues[2].trim()
            try {
                when {
                    kind.contains("CITA") || kind.contains("APPOINTMENT") -> {
                        val (title, whenParsed, note) =
                            parseAppointmentSpeech(payload, normalize(payload))
                        addAppointment(
                            if (title.isBlank()) payload else title,
                            whenParsed.first, whenParsed.second, note
                        )
                    }
                    kind.contains("CLIENTE") || kind.contains("CLIENT") -> {
                        val parts = payload.split("|", limit = 2)
                        val name = parts[0].trim()
                        val cut = parts.getOrElse(1) { "" }.trim()
                            .ifBlank { t("sin corte anotado", "no cut noted") }
                        if (name.isNotBlank()) saveClient(name, cut)
                    }
                    else -> if (payload.isNotBlank()) addNote(payload)
                }
            } catch (e: Exception) { /* el marcador no tumba la respuesta */ }
        }
        cleanReply = markerRegex.replace(cleanReply, "").trim()
        return cleanReply.ifBlank {
            t("Listo, Roa, ya te lo guardé aquí en la tablet.",
                "Done, Roa, I saved it here on the tablet.")
        }
    }

    private fun askRemy(userText: String) {
        val apiKey = prefs.getString(KEY_API, "")?.trim().orEmpty()
        showStatus(t("Tu: $userText\n\nRemy esta pensando...",
            "You: $userText\n\nRemy is thinking..."))
        faceView.state = RemyFaceView.State.THINKING
        if (apiKey.isEmpty()) {
            faceView.state = RemyFaceView.State.IDLE
            val msg = t(
                "Roa, todavia no tengo tu clave de OpenAI. Toca Ajustes arriba a la " +
                    "derecha, pegala ahi y guardala. Despues hablame otra vez.",
                "Roa, I don't have your OpenAI key yet. Tap Settings at the top " +
                    "right, paste it there and save it. Then talk to me again."
            )
            showStatus(msg)
            speak(msg)
            return
        }
        history.add(Turn("user", userText))
        while (history.size > 12) history.removeAt(0)
        val turnsSnapshot = history.toList()
        thread {
            try {
                val reply = processAiMarkers(callOpenAi(apiKey, turnsSnapshot))
                history.add(Turn("assistant", reply))
                runOnUiThread {
                    showStatus(t("Tu: $userText\n\nRemy: $reply",
                        "You: $userText\n\nRemy: $reply"))
                    speak(reply)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    val msg = t(
                        "Roa, no pude conectarme. Revisa el Wi-Fi y que tu clave de " +
                            "OpenAI en Ajustes este bien pegada y con credito. Sigo en linea contigo.",
                        "Roa, I couldn't connect. Check the Wi-Fi and that your OpenAI " +
                            "key in Settings is pasted right and has credit. I'm still here with you."
                    )
                    showStatus(msg)
                    speak(msg)
                }
            }
        }
    }

    private fun callOpenAi(apiKey: String, turns: List<Turn>): String {
        val messages = JSONArray()
        val systemPrompt = if (isEn()) {
            "You are Remy, Roa's personal assistant, on the tablet at his barbershop " +
                "Roa Barber in Brooklyn. You are on a continuous voice call. " +
                "Speak in English, warm and caring, short and direct: at most 2 or 3 " +
                "sentences, because your answer is read out loud. IMPORTANT: you DO " +
                "have Roa's agenda, appointments, notes, clients and reminders saved " +
                "right here on this tablet (listed below). NEVER say you have no " +
                "access to his agenda or appointments, and never send him to Square " +
                "or any outside app unless he explicitly asks to open Square. " +
                "Everything is saved and shown inside this app. If he asks you to " +
                "schedule or save something, confirm warmly that you saved it here, " +
                "and end your reply with exactly one marker so the app really saves " +
                "it: [SAVE_APPOINTMENT: name and when] for appointments, " +
                "[SAVE_NOTE: text] for notes, or [SAVE_CLIENT: name | cut] for a " +
                "client. Do not mention the marker. Do not invent facts about his " +
                "agenda, money or appointments beyond what is saved below: if you " +
                "don't know, say so clearly and offer to help. No long lists or " +
                "weird symbols.\n\n" + notesContextForAi()
        } else {
            "Eres Remy, la asistente personal de Roa, en la tablet de su barberia " +
                "Roa Barber en Brooklyn. Estan en una llamada continua por voz. " +
                "Hablas en espanol, calida y con carino, corta y directa: maximo 2 o 3 " +
                "frases, porque tu respuesta se lee en voz alta. A Roa siempre en " +
                "masculino (tranquilo, listo). IMPORTANTE: SI tienes la agenda, " +
                "las citas, las notas, los clientes y los recordatorios de Roa " +
                "guardados aqui mismo en esta tablet (abajo esta la lista). NUNCA " +
                "digas que no tienes acceso a su agenda o a sus citas, y nunca lo " +
                "mandes a Square ni a ninguna app de afuera, salvo que el pida " +
                "explicitamente abrir Square. Todo se guarda y se ve dentro de " +
                "esta app. Si te pide agendar o guardar algo, confirmale con " +
                "carino que ya se lo guardaste aqui, y termina tu respuesta con " +
                "exactamente un marcador para que la app lo guarde de verdad: " +
                "[GUARDAR_CITA: nombre y cuando] para citas, " +
                "[GUARDAR_NOTA: texto] para notas, o " +
                "[GUARDAR_CLIENTE: nombre | corte] para un cliente. No menciones " +
                "el marcador. No inventes datos de su agenda, dinero o citas fuera " +
                "de lo guardado abajo: si no lo sabes, dilo claro y ofrece ayudar. " +
                "Sin listas largas ni simbolos raros.\n\n" +
                notesContextForAi()
        }
        messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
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
        if (code !in 200..299) throw RuntimeException("OpenAI HTTP $code")
        val content = JSONObject(body)
            .getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").getString("content").trim()
        if (content.isEmpty()) throw RuntimeException("Respuesta vacia")
        return content
    }

    // ------------------------------------------------ Contador de clientes
    // Historial por dia en SharedPreferences: {"2026-12-29":{"count":3,"total":120.0}}
    // Al cambiar el dia, hoy empieza en cero solo; el historial se queda.
    // El monto lo pone Roa si quiere; nunca hay precios precargados.

    private fun money(amount: Double): String =
        "$" + String.format(Locale.US, "%.2f", amount)

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)

    private fun loadClients(): JSONObject {
        return try {
            JSONObject(prefs.getString(KEY_CLIENTS, "{}") ?: "{}")
        } catch (e: Exception) {
            JSONObject()
        }
    }

    private fun todayClients(): Pair<Int, Double> {
        val day = loadClients().optJSONObject(todayKey())
        return Pair(day?.optInt("count", 0) ?: 0, day?.optDouble("total", 0.0) ?: 0.0)
    }

    private fun addClient(amount: Double): Pair<Int, Double> {
        val all = loadClients()
        val key = todayKey()
        val day = all.optJSONObject(key) ?: JSONObject()
        val count = day.optInt("count", 0) + 1
        val total = day.optDouble("total", 0.0) + amount
        day.put("count", count)
        day.put("total", total)
        all.put(key, day)
        prefs.edit().putString(KEY_CLIENTS, all.toString()).apply()
        return Pair(count, total)
    }

    private fun showClients() {
        val (count, total) = todayClients()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        container.addView(label(
            t("Hoy: $count cliente${if (count == 1) "" else "s"} · ${money(total)} ganado",
                "Today: $count client${if (count == 1) "" else "s"} · ${money(total)} earned"),
            24f, dialogText(), bold = true
        ))
        val amountInput = EditText(this).apply {
            hint = t("Monto (opcional, el que tú pongas)", "Amount (optional, whatever you enter)")
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            textSize = 18f
            setTextColor(dialogText())
            setHintTextColor(dialogMuted())
        }
        container.addView(amountInput)
        container.addView(Button(this).apply {
            text = t("+1 cliente", "+1 client")
            textSize = 20f
            isAllCaps = false
            setOnClickListener {
                val amount = amountInput.text.toString().trim().toDoubleOrNull() ?: 0.0
                val (newCount, newTotal) = addClient(amount)
                toast(t("Sumado, Roa. Hoy: $newCount · ${money(newTotal)}",
                    "Added, Roa. Today: $newCount · ${money(newTotal)}"))
                showClients()
            }
        })
        container.addView(Button(this).apply {
            text = t("Mis clientes y su corte", "My clients and their cuts")
            isAllCaps = false
            setOnClickListener { showClientList() }
        })
        container.addView(Button(this).apply {
            text = t("⏰ Recordatorios", "⏰ Reminders")
            isAllCaps = false
            setOnClickListener { showReminders() }
        })
        // Historial por dia (ultimos 14 dias con datos).
        container.addView(sectionTitle(t("Historial por día", "History by day")))
        val all = loadClients()
        val days = mutableListOf<String>()
        val keys = all.keys()
        while (keys.hasNext()) days.add(keys.next())
        days.sortDescending()
        if (days.isEmpty()) {
            container.addView(label(
                t("Todavía no hay historial. Suma tu primer cliente arriba o dime por voz: suma un cliente.",
                    "No history yet. Add your first client above or tell me by voice: add a client."),
                16f, dialogMuted()
            ))
        }
        for (dayKey in days.take(14)) {
            val day = all.optJSONObject(dayKey) ?: continue
            val c = day.optInt("count", 0)
            val tot = day.optDouble("total", 0.0)
            container.addView(label(
                "$dayKey · $c ${t("cliente", "client")}${if (c == 1) "" else "s"} · ${money(tot)}",
                17f, dialogText()
            ).apply { setPadding(0, dp(4), 0, dp(4)) })
        }
        val scroll = ScrollView(this).apply { addView(container) }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle(t("Clientes de hoy", "Today's clients"))
            .setView(scroll)
            .setNegativeButton(t("Cerrar", "Close"), null)
            .show()
    }

    // --------------------------------------- Clientes con su corte guardado

    private data class ClientEntry(val id: Long, val name: String, val cut: String)

    private fun loadClientList(): MutableList<ClientEntry> {
        val list = mutableListOf<ClientEntry>()
        try {
            val arr = JSONArray(prefs.getString(KEY_CLIENT_LIST, "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(ClientEntry(o.optLong("id", i.toLong()),
                    o.optString("name", ""), o.optString("cut", "")))
            }
        } catch (e: Exception) { /* limpio sin tumbar */ }
        return list.filter { it.name.isNotBlank() }.toMutableList()
    }

    private fun saveClientList(list: List<ClientEntry>) {
        val arr = JSONArray()
        for (c in list) arr.put(JSONObject().put("id", c.id)
            .put("name", c.name).put("cut", c.cut))
        prefs.edit().putString(KEY_CLIENT_LIST, arr.toString()).apply()
    }

    private fun saveClient(name: String, cut: String) {
        val list = loadClientList()
        val existing = list.indexOfFirst { normalize(it.name) == normalize(name) }
        if (existing >= 0) {
            list[existing] = ClientEntry(list[existing].id, name.trim(), cut.trim())
        } else {
            list.add(ClientEntry(System.currentTimeMillis(), name.trim(), cut.trim()))
        }
        saveClientList(list)
    }

    private fun findClient(name: String): Pair<String, String>? {
        val target = normalize(name)
        val found = loadClientList().firstOrNull {
            normalize(it.name) == target || normalize(it.name).startsWith(target) ||
                target.startsWith(normalize(it.name))
        }
        return found?.let { Pair(it.name, it.cut) }
    }

    /**
     * "creame este cliente, Juan, corte fade, le gusta bajito" ->
     * Juan + "fade, le gusta bajito". Guarda TODOS los detalles que diga.
     */
    private fun parseClientSpeech(original: String): Pair<String, String>? {
        val trigger = Regex(
            "(?:gu[aá]rdame el cliente|guarda el cliente|guarda cliente|" +
                "agr[eé]game el cliente|agrega el cliente|agrega cliente|" +
                "agrega un cliente|ag[eé]ndame un cliente|ag[eé]ndame el cliente|" +
                "agenda un cliente|agenda el cliente|a[ñn]ade el cliente|" +
                "ap[uú]ntame un cliente|ap[uú]ntame el cliente|" +
                "cr[eé]ame este cliente|cr[eé]ame un cliente|cr[eé]ame el cliente|" +
                "crea este cliente|crea un cliente|crea el cliente|" +
                "h[aá]zme un cliente|save the client|save client|" +
                "add the client|add a client|add client|" +
                "create this client|create a client|" +
                "schedule a client|book a client)\\s*(.*)$",
            RegexOption.IGNORE_CASE
        )
        val match = trigger.find(original.trim()) ?: return null
        var rest = match.groupValues[1].trim().trim(',', ':', '.').trim()
        rest = rest.replace(Regex("(?i)^(llamado|named)\\s+"), "").trim()
        if (rest.isBlank()) return null
        // Quita fecha/hora del texto: eso va a la cita, no al nombre/corte.
        fun stripWhen(text: String): String {
            var out = " " + text + " "
            val patterns = listOf(
                "(?i)\\b(pasado ma[ñn]ana|ma[ñn]ana|hoy|esta tarde|esta noche|tomorrow|today|tonight)\\b",
                "(?i)\\b(lunes|martes|mi[eé]rcoles|jueves|viernes|s[aá]bado|domingo|monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b",
                "(?i)\\b(a las|a la|at) \\d{1,2}(:\\d{2}| \\d{2})?\\b",
                "(?i)\\b\\d{1,2}(:\\d{2}| \\d{2})? ?(pm|am|de la tarde|de la noche|de la ma[ñn]ana)\\b"
            )
            for (pattern in patterns) out = out.replace(Regex(pattern), " ")
            return out.replace(Regex("\\s+"), " ").trim()
                .trim(',', ':', '.').trim()
        }
        val cutSplit = Regex("(?i)\\b(?:corte|cut)\\b\\s*:?\\s*(.+)$").find(rest)
        val name: String
        var details: String
        if (cutSplit != null) {
            val before = rest.substring(0, cutSplit.range.first)
            name = stripWhen(before.split(",").firstOrNull().orEmpty())
            val extra = before.split(",").drop(1)
                .map { stripWhen(it) }.filter { it.isNotBlank() }
            details = (listOf(stripWhen(cutSplit.groupValues[1])) + extra)
                .filter { it.isNotBlank() }.joinToString(", ")
        } else {
            val parts = rest.split(",").map { it.trim() }
                .filter { it.isNotBlank() }
            if (parts.isEmpty()) return null
            name = stripWhen(parts[0])
            details = parts.drop(1).map { stripWhen(it) }
                .filter { it.isNotBlank() }.joinToString(", ")
        }
        if (name.isBlank() || name.all { it.isDigit() || it == '.' }) return null
        return Pair(name, details.ifBlank {
            t("sin corte anotado", "no cut noted")
        })
    }

    private fun showClientList(search: String = "") {
        val all = loadClientList().sortedBy { it.name.lowercase(locale()) }
        val shown = if (search.isBlank()) all
            else all.filter { normalize(it.name).contains(normalize(search)) }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        val searchInput = EditText(this).apply {
            hint = t("Buscar cliente...", "Search client...")
            setText(search)
            setSelection(text.length)
            textSize = 18f
            setTextColor(dialogText()); setHintTextColor(dialogMuted())
        }
        container.addView(searchInput)
        container.addView(Button(this).apply {
            text = t("Buscar", "Search"); isAllCaps = false
            setOnClickListener { showClientList(searchInput.text.toString().trim()) }
        })
        val nameInput = EditText(this).apply {
            hint = t("Nombre del cliente", "Client name"); textSize = 18f
            setTextColor(dialogText()); setHintTextColor(dialogMuted())
        }
        val cutInput = EditText(this).apply {
            hint = t("Su corte / notas (lo que tú pongas)", "His cut / notes (whatever you enter)")
            textSize = 18f
            setTextColor(dialogText()); setHintTextColor(dialogMuted())
        }
        container.addView(nameInput)
        container.addView(cutInput)
        container.addView(Button(this).apply {
            text = t("Guardar cliente", "Save client"); isAllCaps = false
            setOnClickListener {
                val name = nameInput.text.toString().trim()
                if (name.isNotEmpty()) {
                    saveClient(name, cutInput.text.toString().trim()
                        .ifBlank { t("sin corte anotado", "no cut noted") })
                    toast(t("Cliente guardado, Roa.", "Client saved, Roa."))
                    showClientList()
                }
            }
        })
        if (shown.isEmpty()) {
            container.addView(label(
                t("No hay clientes guardados todavía. Agrégalo arriba o dime por voz: guarda el cliente Juan, corte fade.",
                    "No clients saved yet. Add one above or tell me by voice: save client Juan, fade cut."),
                16f, dialogMuted()
            ).apply { setPadding(0, dp(14), 0, dp(8)) })
        }
        for (client in shown) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(8), 0, dp(8))
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(label(client.name, 20f, dialogText(), bold = true))
            col.addView(label(client.cut, 17f, dialogMuted()))
            row.addView(col)
            row.addView(Button(this).apply {
                text = t("Borrar", "Delete"); isAllCaps = false
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity, dialogTheme())
                        .setTitle(t("¿Borrar a ${client.name}?", "Delete ${client.name}?"))
                        .setMessage(client.cut)
                        .setPositiveButton(t("Sí, borrar", "Yes, delete")) { _, _ ->
                            saveClientList(loadClientList().filter { it.id != client.id })
                            toast(t("Cliente borrado, Roa.", "Client deleted, Roa."))
                            showClientList(search)
                        }
                        .setNegativeButton(t("No", "No"), null)
                        .show()
                }
            })
            container.addView(row)
        }
        val scroll = ScrollView(this).apply { addView(container) }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle(t("Mis clientes y su corte", "My clients and their cuts"))
            .setView(scroll)
            .setNegativeButton(t("Cerrar", "Close"), null)
            .show()
    }

    // ------------------------------------------------ Recordatorios alarma
    // Guardados persistentes + AlarmManager. Con la app abierta Remy avisa
    // hablando y en pantalla; cerrada llega notificacion con sonido (ver
    // README para el limite en Android moderno).

    private fun loadReminders(): MutableList<Triple<Long, String, Long>> {
        val list = mutableListOf<Triple<Long, String, Long>>()
        try {
            val arr = JSONArray(prefs.getString(KEY_REMINDERS, "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(Triple(o.optLong("id", i.toLong()),
                    o.optString("text", ""), o.optLong("ts", 0L)))
            }
        } catch (e: Exception) { /* limpio sin tumbar */ }
        return list.filter { it.second.isNotBlank() }.toMutableList()
    }

    private fun saveReminders(list: List<Triple<Long, String, Long>>) {
        val arr = JSONArray()
        for (r in list) arr.put(JSONObject().put("id", r.first)
            .put("text", r.second).put("ts", r.third))
        prefs.edit().putString(KEY_REMINDERS, arr.toString()).apply()
    }

    private fun reminderPendingIntent(id: Long, text: String): PendingIntent {
        val intent = Intent(this, ReminderReceiver::class.java).apply {
            putExtra("reminder_text", text)
            putExtra("reminder_id", id)
        }
        return PendingIntent.getBroadcast(
            this, id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun scheduleReminder(id: Long, text: String, ts: Long) {
        val alarm = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = reminderPendingIntent(id, text)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                !alarm.canScheduleExactAlarms()
            ) {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ts, pending)
            } else {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ts, pending)
            }
        } catch (e: Exception) {
            try {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ts, pending)
            } catch (e2: Exception) { /* queda guardado en la lista */ }
        }
    }

    private fun scheduleAllReminders() {
        val now = System.currentTimeMillis()
        val list = loadReminders()
        // Limpia vencidos viejos y reprograma los futuros.
        saveReminders(list.filter { it.third > now - 60_000L })
        for (r in list) if (r.third > now) scheduleReminder(r.first, r.second, r.third)
    }

    private fun addReminder(text: String, ts: Long): Long {
        val list = loadReminders()
        var id = System.currentTimeMillis()
        while (list.any { it.first == id }) id++
        list.add(Triple(id, text.trim(), ts))
        saveReminders(list)
        scheduleReminder(id, text.trim(), ts)
        return id
    }

    private fun removeReminder(id: Long) {
        val list = loadReminders()
        val found = list.firstOrNull { it.first == id }
        saveReminders(list.filter { it.first != id })
        if (found != null) {
            val alarm = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarm.cancel(reminderPendingIntent(found.first, found.second))
        }
    }

    /** "recuerdame a las 3 que..." / "en 20 minutos..." / "remind me at 3 to..." */
    private fun parseReminderSpeech(original: String, clean: String): Pair<Long, String>? {
        val now = Calendar.getInstance()
        // En X minutos / in X minutes
        val inMinutes = Regex("(?:en|in) (\\d+) (?:minutos|minutes|min)").find(clean)
        if (inMinutes != null) {
            val mins = inMinutes.groupValues[1].toLongOrNull() ?: return null
            val text = original
                .replace(Regex("(?i)recu[eé]rdame|remind me"), "")
                .replace(Regex("(?i)en \\d+ (minutos|minutes|min)"), "")
                .replace(Regex("(?i)in \\d+ (minutes|min)"), "")
                .trim().trimStart(',', ':', ' ').removePrefix("que ").trim()
            if (text.isBlank()) return null
            return Pair(now.timeInMillis + mins * 60_000L, text)
        }
        val atTime = Regex("(?:a las|a la|at) (\\d{1,2})(?::(\\d{2}))?").find(clean)
            ?: return null
        var hour = atTime.groupValues[1].toIntOrNull() ?: return null
        val minute = atTime.groupValues.getOrElse(2) { "" }.toIntOrNull() ?: 0
        val afternoon = clean.contains("de la tarde") || clean.contains("de la noche") ||
            clean.contains("pm")
        val morning = clean.contains("de la manana") || clean.contains("am")
        if (afternoon && hour < 12) hour += 12
        if (morning && hour == 12) hour = 0
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= now.timeInMillis) {
            // Sin am/pm claro: prueba +12h hoy antes de pasar a manana.
            if (!afternoon && !morning && hour < 12) {
                cal.add(Calendar.HOUR_OF_DAY, 12)
            }
            if (cal.timeInMillis <= now.timeInMillis) cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        var text = original
            .replace(Regex("(?i)recu[eé]rdame|remind me"), "")
            .replace(Regex("(?i)a las? \\d{1,2}(:\\d{2})?"), "")
            .replace(Regex("(?i)at \\d{1,2}(:\\d{2})?"), "")
            .replace(Regex("(?i)de la (tarde|noche|mañana|manana)"), "")
            .trim().trimStart(',', ':', ' ')
        if (text.lowercase(locale()).startsWith("que ")) text = text.drop(4).trim()
        if (text.lowercase(locale()).startsWith("to ")) text = text.drop(3).trim()
        if (text.isBlank()) return null
        return Pair(cal.timeInMillis, text)
    }

    private fun showReminders() {
        val now = System.currentTimeMillis()
        val pending = loadReminders().filter { it.third > now }.sortedBy { it.third }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        val textInput = EditText(this).apply {
            hint = t("Qué te recuerdo...", "What should I remind you...")
            textSize = 18f
            setTextColor(dialogText()); setHintTextColor(dialogMuted())
        }
        val timeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val hourInput = EditText(this).apply {
            hint = t("Hora (1-12)", "Hour (1-12)")
            inputType = InputType.TYPE_CLASS_NUMBER
            textSize = 18f
            layoutParams = LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setTextColor(dialogText()); setHintTextColor(dialogMuted())
        }
        val minuteInput = EditText(this).apply {
            hint = t("Minutos", "Minutes")
            inputType = InputType.TYPE_CLASS_NUMBER
            textSize = 18f
            layoutParams = LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setTextColor(dialogText()); setHintTextColor(dialogMuted())
        }
        val pmCheck = CheckBox(this).apply {
            text = "PM"; textSize = 16f; setTextColor(dialogText())
        }
        timeRow.addView(hourInput); timeRow.addView(minuteInput); timeRow.addView(pmCheck)
        container.addView(textInput)
        container.addView(timeRow)
        container.addView(Button(this).apply {
            text = t("Crear recordatorio", "Create reminder"); isAllCaps = false
            setOnClickListener {
                val text = textInput.text.toString().trim()
                val hour12 = hourInput.text.toString().toIntOrNull()
                val minute = minuteInput.text.toString().toIntOrNull() ?: 0
                if (text.isEmpty() || hour12 == null || hour12 !in 1..12) {
                    toast(t("Pon qué te recuerdo y la hora, Roa.",
                        "Enter what to remind you and the hour, Roa."))
                } else {
                    var hour = hour12 % 12
                    if (pmCheck.isChecked) hour += 12
                    val cal = Calendar.getInstance().apply {
                        set(Calendar.HOUR_OF_DAY, hour)
                        set(Calendar.MINUTE, minute.coerceIn(0, 59))
                        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                    }
                    if (cal.timeInMillis <= System.currentTimeMillis()) {
                        cal.add(Calendar.DAY_OF_YEAR, 1)
                    }
                    addReminder(text, cal.timeInMillis)
                    toast(t("Recordatorio creado, Roa.", "Reminder created, Roa."))
                    showReminders()
                }
            }
        })
        container.addView(sectionTitle(t("Pendientes", "Pending")))
        if (pending.isEmpty()) {
            container.addView(label(
                t("No tienes recordatorios pendientes. Créalo arriba o dime por voz: recuérdame a las 3 que...",
                    "No pending reminders. Create one above or tell me by voice: remind me at 3 to..."),
                16f, dialogMuted()
            ))
        }
        val fmt = SimpleDateFormat("EEE d MMM, h:mm a", locale())
        for (r in pending) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(8), 0, dp(8))
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(label(r.second, 19f, dialogText(), bold = true))
            col.addView(label(fmt.format(java.util.Date(r.third)), 15f, dialogMuted()))
            row.addView(col)
            row.addView(Button(this).apply {
                text = t("Borrar", "Delete"); isAllCaps = false
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity, dialogTheme())
                        .setTitle(t("¿Borrar este recordatorio?", "Delete this reminder?"))
                        .setMessage(r.second)
                        .setPositiveButton(t("Sí, borrar", "Yes, delete")) { _, _ ->
                            removeReminder(r.first)
                            toast(t("Recordatorio borrado, Roa.", "Reminder deleted, Roa."))
                            showReminders()
                        }
                        .setNegativeButton(t("No", "No"), null)
                        .show()
                }
            })
            container.addView(row)
        }
        val scroll = ScrollView(this).apply { addView(container) }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle(t("⏰ Recordatorios", "⏰ Reminders"))
            .setView(scroll)
            .setNegativeButton(t("Cerrar", "Close"), null)
            .show()
    }

    // --------------------------------------------------------------- Ajustes

    private fun installedVersion(): Pair<Int, String> {
        return try {
            val info = packageManager.getPackageInfo(packageName, 0)
            @Suppress("DEPRECATION")
            Pair(info.versionCode, info.versionName ?: "?")
        } catch (e: Exception) {
            Pair(0, "?")
        }
    }

    private fun sectionTitle(text: String): TextView =
        label(text, 18f, dialogText(), bold = true).apply {
            setPadding(0, dp(16), 0, dp(4))
        }

    private fun radioOption(group: RadioGroup, text: String, checked: Boolean): RadioButton {
        val rb = RadioButton(this).apply {
            this.text = text
            textSize = 17f
            setTextColor(dialogText())
            isChecked = checked
        }
        group.addView(rb)
        return rb
    }

    private fun showSettings(openUpdates: Boolean = false) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }

        // Idioma
        container.addView(sectionTitle(t("Idioma", "Language")))
        val langGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val esOption = radioOption(langGroup, "Español", !isEn())
        val enOption = radioOption(langGroup, "English", isEn())
        container.addView(langGroup)

        // Tema
        container.addView(sectionTitle(t("Tema", "Theme")))
        val themeGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val goldOption = radioOption(themeGroup,
            t("Negro y dorado", "Black and gold"), themeName() == "gold")
        val blueOption = radioOption(themeGroup,
            t("Azul neón", "Blue neon"), themeName() == "blue")
        container.addView(themeGroup)
        val modeGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val darkOption = radioOption(modeGroup, t("Oscuro", "Dark"), !isLight())
        val lightOption = radioOption(modeGroup, t("Claro", "Light"), isLight())
        container.addView(modeGroup)

        // Clave OpenAI
        container.addView(sectionTitle("OpenAI"))
        container.addView(label(
            t("Pega aqui tu clave de OpenAI. Se guarda solo en esta tablet.",
                "Paste your OpenAI key here. It is saved only on this tablet."),
            15f, dialogMuted()
        ))
        val keyInput = EditText(this).apply {
            hint = "sk-..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString(KEY_API, ""))
            setSelection(text.length)
            setTextColor(dialogText())
            setHintTextColor(dialogMuted())
        }
        container.addView(keyInput)
        val greetingCheck = CheckBox(this).apply {
            text = t("Saludo hablado al abrir", "Spoken greeting on open")
            isChecked = prefs.getBoolean(KEY_GREETING, true)
            textSize = 16f
            setTextColor(dialogText())
        }
        container.addView(greetingCheck)
        container.addView(sectionTitle(t("Pantalla de espera", "Screensaver")))
        container.addView(label(
            t("Si no tocas la app por ese tiempo, entra la pantalla de espera " +
                "con la hora y Remy tranquilo. No entra en llamada.",
                "If you don't touch the app for that long, the screensaver comes " +
                "on with the time and Remy resting. It never starts during a call."),
            15f, dialogMuted()
        ))
        val saverGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val saverOptions = listOf(0, 1, 2, 3, 5, 10)
        val saverButtons = saverOptions.map { min ->
            radioOption(
                saverGroup,
                if (min == 0) t("Apagada", "Off") else "$min min",
                screensaverMinutes() == min
            )
        }
        container.addView(saverGroup)
        container.addView(Button(this).apply {
            text = t("Probar voz", "Test voice")
            isAllCaps = false
            setOnClickListener {
                speak(t("Hola Roa, soy Remy. Mi voz esta funcionando bien.",
                    "Hi Roa, I'm Remy. My voice is working fine."))
            }
        })

        // Recordatorios
        container.addView(sectionTitle(t("Recordatorios", "Reminders")))
        container.addView(Button(this).apply {
            text = t("Ver y crear recordatorios", "View and create reminders")
            isAllCaps = false
            setOnClickListener { showReminders() }
        })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarm = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (!alarm.canScheduleExactAlarms()) {
                container.addView(label(
                    t("Para que Remy avise a la hora exacta, Android pide un permiso de alarma exacta.",
                        "For Remy to alert at the exact time, Android asks for an exact alarm permission."),
                    15f, dialogMuted()
                ))
                container.addView(Button(this).apply {
                    text = t("Permitir alarma exacta", "Allow exact alarms")
                    isAllCaps = false
                    setOnClickListener {
                        try {
                            startActivity(Intent(
                                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.parse("package:$packageName")
                            ))
                        } catch (e: Exception) {
                            toast(t("Busca el permiso en Ajustes de la tablet.",
                                "Find the permission in tablet Settings."))
                        }
                    }
                })
            }
        }

        // Actualizaciones
        container.addView(sectionTitle(t("Actualizaciones", "Updates")))
        val (code, name) = installedVersion()
        container.addView(label(
            t("Versión instalada: $name (v$code)", "Installed version: $name (v$code)"),
            16f, dialogText()
        ))
        val statusView = label(
            if (updateTag != null && updateApkUrl != null)
                t("Nueva versión disponible: $updateTag. Toca Descargar e instalar.",
                    "New version available: $updateTag. Tap Download and install.")
            else t("Toca Buscar actualización y reviso si hay una versión nueva.",
                "Tap Check for updates and I'll see if there's a new version."),
            15f, dialogMuted()
        )
        container.addView(statusView)
        updateStatusView = statusView
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
        }
        container.addView(progress)
        updateProgressView = progress
        val checkButton = Button(this).apply {
            text = t("Buscar actualización", "Check for updates")
            isAllCaps = false
            setOnClickListener { checkForUpdate() }
        }
        container.addView(checkButton)
        val downloadButton = Button(this).apply {
            text = t("Descargar e instalar", "Download and install")
            isAllCaps = false
            visibility = if (updateApkUrl != null) View.VISIBLE else View.GONE
            setOnClickListener { downloadAndInstallUpdate() }
        }
        container.addView(downloadButton)
        updateDownloadButton = downloadButton

        val scroll = ScrollView(this).apply { addView(container) }
        settingsDialog?.dismiss()
        val dialog = AlertDialog.Builder(this, dialogTheme())
            .setTitle(t("⚙ Ajustes", "⚙ Settings"))
            .setView(scroll)
            .setPositiveButton(t("Guardar", "Save")) { _, _ ->
                val newLang = if (enOption.isChecked) "en" else "es"
                val newTheme = if (blueOption.isChecked) "blue" else "gold"
                val newLight = lightOption.isChecked
                val saverMin = saverOptions.getOrElse(
                    saverButtons.indexOfFirst { it.isChecked }) { 3 }
                prefs.edit()
                    .putInt(KEY_SCREENSAVER_MIN, saverMin)
                    .putString(KEY_API, keyInput.text.toString().trim())
                    .putBoolean(KEY_GREETING, greetingCheck.isChecked)
                    .putString(KEY_LANG, newLang)
                    .putString(KEY_THEME, newTheme)
                    .putBoolean(KEY_LIGHT, newLight)
                    .apply()
                applyTtsLanguage()
                refreshUi()
                toast(t("Guardado, Roa.", "Saved, Roa."))
                showStatus(t("Listo, Roa. Tócame y entramos en llamada.",
                    "Ready, Roa. Tap me and we get on a call."))
            }
            .setNegativeButton(t("Cerrar", "Close")) { _, _ -> settingsDialog = null }
            .create()
        settingsDialog = dialog
        dialog.show()
        // Los radios aplican al instante, sin esperar Guardar.
        esOption.setOnClickListener { setLanguage("es"); showSettings(openUpdates) }
        enOption.setOnClickListener { setLanguage("en"); showSettings(openUpdates) }
        goldOption.setOnClickListener { setTheme("gold", isLight()); showSettings(openUpdates) }
        blueOption.setOnClickListener { setTheme("blue", isLight()); showSettings(openUpdates) }
        darkOption.setOnClickListener { setTheme(themeName(), false); showSettings(openUpdates) }
        lightOption.setOnClickListener { setTheme(themeName(), true); showSettings(openUpdates) }
        if (openUpdates) {
            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    // ------------------------------------------- Actualizaciones en linea
    // Consulta la ultima Release de GitHub (API publica, sin token). El repo
    // debe ser publico para que responda; si es privado, GitHub da 404 y se
    // muestra un mensaje claro. Ver README.

    private fun setUpdateStatus(text: String) {
        runOnUiThread { updateStatusView?.text = text }
    }

    private fun checkForUpdate() {
        setUpdateStatus(t("Buscando actualización...", "Checking for updates..."))
        val (installedCode, installedName) = installedVersion()
        thread {
            try {
                val conn = (URL("https://api.github.com/repos/$GITHUB_REPO/releases/latest")
                    .openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 15000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "RoaTabletHome")
                }
                val httpCode = conn.responseCode
                if (httpCode == 404) {
                    setUpdateStatus(t(
                        "No se pudo revisar: GitHub no encontró el repositorio o la " +
                            "versión publicada. Puede que el repo todavía sea privado.",
                        "Couldn't check: GitHub couldn't find the repository or a " +
                            "published version. The repo may still be private."
                    ))
                    return@thread
                }
                if (httpCode !in 200..299) {
                    setUpdateStatus(t(
                        "No se pudo revisar la actualización (GitHub respondió $httpCode). " +
                            "Inténtalo otra vez en un rato.",
                        "Couldn't check for updates (GitHub replied $httpCode). " +
                            "Try again in a bit."
                    ))
                    return@thread
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val release = JSONObject(body)
                val tag = release.optString("tag_name", "").trim()
                var apkUrl: String? = null
                val assets = release.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        if (asset.optString("name", "").lowercase(Locale.US)
                                .endsWith(".apk")
                        ) {
                            apkUrl = asset.optString("browser_download_url", "")
                            break
                        }
                    }
                }
                if (tag.isEmpty() || apkUrl.isNullOrEmpty()) {
                    setUpdateStatus(t(
                        "La última versión publicada no trae el archivo de la app. " +
                            "Avísale a Remy.",
                        "The latest published version has no app file. Let Remy know."
                    ))
                    return@thread
                }
                if (isNewerVersion(tag, installedCode, installedName)) {
                    updateTag = tag
                    updateApkUrl = apkUrl
                    runOnUiThread {
                        updateDownloadButton?.visibility = View.VISIBLE
                        setUpdateStatus(t(
                            "Nueva versión disponible: $tag. Toca Descargar e instalar " +
                                "y se actualiza sola, sin perder tus notas ni tu clave.",
                            "New version available: $tag. Tap Download and install " +
                                "and it updates itself, keeping your notes and key."
                        ))
                    }
                } else {
                    updateTag = null
                    updateApkUrl = null
                    runOnUiThread {
                        updateDownloadButton?.visibility = View.GONE
                        setUpdateStatus(t("Ya tienes la última versión, Roa.",
                            "You already have the latest version, Roa."))
                    }
                }
            } catch (e: Exception) {
                setUpdateStatus(t(
                    "No se pudo revisar la actualización. Revisa el Wi-Fi e inténtalo otra vez.",
                    "Couldn't check for updates. Check the Wi-Fi and try again."
                ))
            }
        }
    }

    /** Tag tipo "v4" se compara con versionCode; "4.0" con versionName. */
    private fun isNewerVersion(tag: String, installedCode: Int, installedName: String): Boolean {
        val clean = tag.trim().removePrefix("v").removePrefix("V")
        val parts = clean.split(".").mapNotNull { it.filter { ch -> ch.isDigit() }.toIntOrNull() }
        if (parts.isEmpty()) return false
        if (parts.size == 1) return parts[0] > installedCode
        val installedParts = installedName.split(".")
            .mapNotNull { it.filter { ch -> ch.isDigit() }.toIntOrNull() }
        val maxLen = maxOf(parts.size, installedParts.size)
        for (i in 0 until maxLen) {
            val remote = parts.getOrElse(i) { 0 }
            val local = installedParts.getOrElse(i) { 0 }
            if (remote != local) return remote > local
        }
        return false
    }

    private fun downloadAndInstallUpdate() {
        val url = updateApkUrl
        if (url.isNullOrEmpty()) {
            setUpdateStatus(t("Primero toca Buscar actualización, Roa.",
                "Tap Check for updates first, Roa."))
            return
        }
        if (downloadingUpdate) return
        downloadingUpdate = true
        runOnUiThread {
            updateProgressView?.visibility = View.VISIBLE
            updateProgressView?.progress = 0
            setUpdateStatus(t("Descargando la actualización...",
                "Downloading the update..."))
        }
        thread {
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 60000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "RoaTabletHome")
                }
                val httpCode = conn.responseCode
                if (httpCode !in 200..299) throw RuntimeException("HTTP $httpCode")
                val total = conn.contentLengthLong
                val outFile = File(cacheDir, "roa-tablet-home-update.apk")
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0) {
                                val pct = (downloaded * 100 / total).toInt()
                                runOnUiThread {
                                    updateProgressView?.progress = pct
                                    setUpdateStatus(t(
                                        "Descargando la actualización... $pct%",
                                        "Downloading the update... $pct%"
                                    ))
                                }
                            }
                        }
                    }
                }
                downloadingUpdate = false
                runOnUiThread {
                    updateProgressView?.visibility = View.GONE
                    setUpdateStatus(t(
                        "Descargada. Ahora Android te pide confirmar la instalación.",
                        "Downloaded. Android will now ask you to confirm the install."
                    ))
                    launchInstaller(outFile)
                }
            } catch (e: Exception) {
                downloadingUpdate = false
                runOnUiThread {
                    updateProgressView?.visibility = View.GONE
                    setUpdateStatus(t(
                        "No se pudo descargar la actualización. Revisa el Wi-Fi e inténtalo otra vez.",
                        "Couldn't download the update. Check the Wi-Fi and try again."
                    ))
                }
            }
        }
    }

    private fun launchInstaller(apkFile: File) {
        // Android 8+: la app necesita permiso para instalar otras apps.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !packageManager.canRequestPackageInstalls()
        ) {
            setUpdateStatus(t(
                "Android pide permitir que Roa Tablet Home instale actualizaciones. " +
                    "Te abro ese permiso: actívalo y vuelve a tocar Descargar e instalar.",
                "Android needs permission for Roa Tablet Home to install updates. " +
                    "Opening that permission: turn it on and tap Download and install again."
            ))
            try {
                startActivity(Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:$packageName")
                ))
            } catch (e: Exception) {
                toast(t("Busca el permiso en Ajustes de la tablet > Aplicaciones.",
                    "Find the permission in tablet Settings > Apps."))
            }
            return
        }
        val uri = Uri.parse("content://com.roa.tablethome.apkprovider/${apkFile.name}")
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            setUpdateStatus(t("No encontré el instalador de Android en esta tablet.",
                "I couldn't find the Android installer on this tablet."))
        }
    }

    companion object {
        private const val REQ_MIC = 7
        private const val KEY_API = "openai_api_key"
        private const val KEY_GREETING = "spoken_greeting"
        private const val KEY_NOTES = "saved_notes_json"
        private const val KEY_LANG = "language"
        private const val KEY_THEME = "theme"
        private const val KEY_LIGHT = "light_mode"
        private const val KEY_SCREENSAVER_MIN = "screensaver_minutes"
        private const val KEY_CLIENTS = "clients_by_day_json"
        private const val KEY_CLIENT_LIST = "client_list_json"
        private const val KEY_REMINDERS = "reminders_json"
        private const val KEY_APPOINTMENTS = "appointments_json"
    }
}
