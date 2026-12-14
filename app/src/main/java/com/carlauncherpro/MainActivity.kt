package com.carlauncherpro

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.os.Build
import android.app.AlertDialog
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.Environment
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.app.NotificationManager
import android.content.ComponentName
import java.util.zip.ZipInputStream
import java.io.File
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale

data class Track(val title: String, val artist: String, val uri: Uri)

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private data class Theme(val name: String, val bg: Int, val accent: Int, val panel: Int)
    private val themes = listOf(
        Theme("Cartoon original", Color.rgb(43,35,13), Color.rgb(242,190,35), Color.rgb(76,60,20)),
        Theme("Espacial", Color.rgb(13,8,39), Color.rgb(135,85,235), Color.rgb(35,25,70)),
        Theme("Piezas de motor", Color.rgb(28,27,25), Color.rgb(220,110,35), Color.rgb(55,52,48)),
        Theme("Automoción", Color.rgb(24,13,17), Color.rgb(225,45,55), Color.rgb(60,25,30)),
        Theme("Femenino", Color.rgb(43,22,39), Color.rgb(225,105,175), Color.rgb(72,38,66)),
        Theme("Personalizado", Color.rgb(20,28,30), Color.rgb(40,170,145), Color.rgb(35,55,55))
    )
    private var themeIndex = 0
    private var page = 0
    private var desktopIndex = 0
    private var lastSpeedKmh: Float? = null
    private val widgetValueViews = mutableMapOf<String, TextView>()
    private var tts: TextToSpeech? = null
    private var speech: SpeechRecognizer? = null
    private var player: MediaPlayer? = null
    private var tracks = mutableListOf<Track>()
    private var currentTrack = -1
    private var radioInfo: RadioCanBusInfo? = null
    private var radioCanBusSnapshot = RadioCanBusSnapshot(null, 0, 0, "Sin tramas recibidas")
    private val radioCanBusMonitor = RadioCanBusMonitor { snapshot ->
        radioCanBusSnapshot = snapshot
        if (::status.isInitialized) status.text = "CANBUS · ${snapshot.connected?.let { if (it) "conectado" else "sin conexión" } ?: "esperando estado"} · RX ${snapshot.rxFrames}"
    }
    private val voiceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                VoskWakeService.ACTION_COMMAND -> intent.getStringExtra(VoskWakeService.EXTRA_COMMAND)?.let { handleCommand(it) }
                VoskWakeService.ACTION_STATUS -> intent.getStringExtra(VoskWakeService.EXTRA_STATUS)?.let { statusOrToast(it) }
            }
        }
    }
    private var obd2Client: Obd2Client? = null
    private var mapView: OfflineMapView? = null
    private val roadAlerts by lazy { RoadAlertStore(this) }
    private val externalMedia by lazy { ExternalMediaController(this) }
    private var lastRoadAlert = ""
    private val locationManager by lazy { getSystemService(LOCATION_SERVICE) as LocationManager }
    private var hiworldSnapshot = HiworldSnapshot(0, "Esperando mensajes Hiworld", emptyMap())
    private val hiworldMonitor = HiworldCanBusMonitor { snap ->
        hiworldSnapshot = snap
        if (::status.isInitialized) status.text = "HIWORLD · ${snap.messages} mensajes recibidos"
    }
    private val mapLocationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (location.hasSpeed()) {
                lastSpeedKmh = location.speed * 3.6f
                widgetValueViews["speed"]?.text = String.format(Locale.getDefault(), "%.0f km/h", lastSpeedKmh)
            }
            mapView?.setLocation(location.latitude, location.longitude)
            val nearest = roadAlerts.nearest(location.latitude, location.longitude, 500.0)
            if (nearest == null) lastRoadAlert = "" else {
                val (alert, meters) = nearest
                val key = "${alert.name}:${alert.latitude}:${alert.longitude}"
                if (key != lastRoadAlert) {
                    lastRoadAlert = key
                    val category = when {
                        "bump" in alert.type || "baden" in alert.type || "resalto" in alert.type -> "Resalto"
                        "speed" in alert.type || "radar" in alert.type -> "Aviso de velocidad"
                        else -> "Peligro en carretera"
                    }
                    say("$category a ${meters.toInt()} metros. ${alert.name}")
                }
            }
        }
        @Deprecated("Deprecated in Java") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) { statusOrToast("GPS desactivado") }
    }
    private lateinit var root: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var status: TextView
    private lateinit var header: TextView
    private val prefs by lazy { getSharedPreferences("carlauncher", MODE_PRIVATE) }
    private fun accentColor(): Int =
        if (themeIndex == 5) prefs.getInt("custom_accent", themes[5].accent) else themes[themeIndex].accent
    private fun mutedColor(): Int = when (themeIndex) {
        0 -> Color.rgb(238, 216, 151); 1 -> Color.rgb(177, 174, 218)
        2 -> Color.rgb(190, 185, 176); 3 -> Color.rgb(218, 174, 178)
        4 -> Color.rgb(231, 190, 216); else -> Color.rgb(170, 199, 193)
    }
    private fun accentSoftColor(): Int = when (themeIndex) {
        0 -> Color.rgb(255, 213, 74); 1 -> Color.rgb(160, 137, 255)
        2 -> Color.rgb(236, 145, 75); 3 -> Color.rgb(255, 83, 91)
        4 -> Color.rgb(244, 151, 204); else -> Color.rgb(75, 205, 176)
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        themeIndex = prefs.getInt("theme",0).coerceIn(0,themes.lastIndex)
        desktopIndex = prefs.getInt("desktop_index", 0).coerceIn(0, 2)
        page = prefs.getInt("page",0).coerceIn(0,5)
        tts = TextToSpeech(this,this)
        radioInfo = RadioCanBusDetector.detect(this)
        val voiceFilter = IntentFilter().apply { addAction(VoskWakeService.ACTION_COMMAND); addAction(VoskWakeService.ACTION_STATUS) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(voiceReceiver, voiceFilter, Context.RECEIVER_NOT_EXPORTED)
        else { @Suppress("DEPRECATION") registerReceiver(voiceReceiver, voiceFilter) }
        val canFilter = IntentFilter().apply {
            addAction(RadioCanBusMonitor.ACTION_CONNECTION); addAction(RadioCanBusMonitor.ACTION_RX)
            addAction(RadioCanBusMonitor.ACTION_TX); addAction(RadioCanBusMonitor.ACTION_SECONDARY)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(radioCanBusMonitor, canFilter, Context.RECEIVER_EXPORTED)
        else { @Suppress("DEPRECATION") registerReceiver(radioCanBusMonitor, canFilter) }
        val hiworldFilter = IntentFilter().apply { HiworldCanBusMonitor.ACTIONS.forEach { addAction(it) } }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(hiworldMonitor, hiworldFilter, Context.RECEIVER_EXPORTED)
        else { @Suppress("DEPRECATION") registerReceiver(hiworldMonitor, hiworldFilter) }
        roadAlerts.load()
        render()
        ensureBundledVoskModel()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent?.action == VoskWakeService.ACTION_COMMAND) {
            intent.getStringExtra(VoskWakeService.EXTRA_COMMAND)?.let { handleCommand(it) }
        }
    }

    override fun onInit(code: Int) {
        if (code == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("es","ES"))
            applyPreferredTtsVoice()
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED)
                statusOrToast("El motor TTS no tiene español instalado")
        }
    }

    private fun render() {
        val th = themes[themeIndex]
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
            setBackgroundColor(th.bg)
        }
        applySavedWallpaper()
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(TextView(this).apply {
            text = "MCAD  CARLAUNCHER PRO"; textSize = 17f; letterSpacing = .12f
            setTextColor(Color.WHITE); setTypeface(null, android.graphics.Typeface.BOLD)
        })
        brand.addView(TextView(this).apply {
            text = "${themes[themeIndex].name.uppercase(Locale("es", "ES"))}  ·  SMART DRIVE"; textSize = 9f; letterSpacing = .18f
            setTextColor(accentSoftColor())
        })
        top.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(TextView(this).apply {
            text = java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date())
            textSize = 25f; setTextColor(Color.WHITE); setTypeface(null, android.graphics.Typeface.BOLD)
        })
        root.addView(top)
        status = TextView(this).apply {
            text = "CARLAUNCHER PRO  ·  ANDROID ${Build.VERSION.RELEASE}  ·  ${themes[themeIndex].name.uppercase(Locale("es", "ES"))}"
            textSize = 10f; letterSpacing = .08f; setTextColor(mutedColor())
            setPadding(0, dp(7), 0, dp(10))
        }
        root.addView(status)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0,0,0,dp(8)) }
        val desktopGesture = android.view.GestureDetector(this, object : android.view.GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: android.view.MotionEvent?, e2: android.view.MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (page != 0 || e1 == null || kotlin.math.abs(e2.x - e1.x) < dp(80) || kotlin.math.abs(velocityX) < dp(250)) return false
                val next = (desktopIndex + if (e2.x < e1.x) 1 else -1).coerceIn(0, 2)
                if (next != desktopIndex) { desktopIndex = next; prefs.edit().putInt("desktop_index", next).apply(); render() }
                return true
            }
        })
        body.setOnTouchListener { _, event -> desktopGesture.onTouchEvent(event) }
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        when (page) {
            0 -> home()
            1 -> navigationPage()
            2 -> musicPage()
            3 -> toolsPage()
            4 -> assistantPage()
            else -> settingsPage()
        }
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            setPadding(0, dp(7), 0, dp(2))
            setBackgroundColor(themes[themeIndex].panel)
        }
        val navItems = listOf("⌂\nINICIO", "➤\nMAPA", "♫\nMÚSICA", "◈\nCOCHE", "◉\nVOZ", "⚙\nAJUSTES")
        navItems.forEachIndexed { i, label ->
            val selected = page == i
            nav.addView(TextView(this).apply {
                text = label; gravity = Gravity.CENTER; textSize = 10f
                setTextColor(if (selected) accentColor() else mutedColor())
                setPadding(dp(2), dp(6), dp(2), dp(6))
                setOnClickListener { page = i; prefs.edit().putInt("page", i).apply(); render() }
            }, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
        root.addView(nav)
        applyThemeToTree(root)
        setContentView(root)
        val refreshRoot = root
        refreshRoot.postDelayed(object : Runnable {
            override fun run() {
                if (this@MainActivity.isFinishing || refreshRoot !== root) return
                val now = java.util.Date()
                widgetValueViews["clock"]?.text = java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
                widgetValueViews["date"]?.text = java.text.SimpleDateFormat("EEE, dd MMM", Locale("es", "ES")).format(now)
                widgetValueViews["speed"]?.text = lastSpeedKmh?.let { String.format(Locale.getDefault(), "%.0f km/h", it) } ?: "Sin señal GPS"
                widgetValueViews["canbus"]?.text = "${hiworldSnapshot.messages} mensajes Hiworld"
                widgetValueViews["vehicle"]?.text = "CAN ${radioCanBusSnapshot.rxFrames} RX · OBD2 ${if (obd2Client == null) "OFF" else "ON"}"
                refreshRoot.postDelayed(this, 1000L)
            }
        }, 1000L)
    }


    private fun applyThemeToTree(view: View) {
        when (view) {
            is Button -> {
                view.backgroundTintList = android.content.res.ColorStateList.valueOf(accentColor())
                view.setTextColor(if (themeIndex == 0) Color.rgb(35, 29, 12) else Color.WHITE)
                view.textSize = 11f
            }
            is EditText -> {
                view.backgroundTintList = android.content.res.ColorStateList.valueOf(accentSoftColor())
                view.setTextColor(Color.WHITE)
                view.setHintTextColor(mutedColor())
            }
            is Spinner -> {
                view.backgroundTintList = android.content.res.ColorStateList.valueOf(accentSoftColor())
            }
            is CheckBox -> {
                view.buttonTintList = android.content.res.ColorStateList.valueOf(accentColor())
                view.setTextColor(Color.WHITE)
            }
        }
        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) applyThemeToTree(view.getChildAt(i))
        }
    }

    private fun section(title: String, subtitle: String? = null) {
        body.addView(TextView(this).apply {
            text = title.uppercase(Locale("es","ES")); textSize = 11f; letterSpacing = .13f
            setTextColor(accentSoftColor()); setPadding(dp(2), dp(15), 0, dp(5))
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        if (subtitle != null) body.addView(TextView(this).apply {
            text = subtitle; textSize = 12f; setTextColor(mutedColor())
            setPadding(dp(2), 0, 0, dp(8))
        })
    }

    private fun card(title: String, detail: String, accent: Int = Color.rgb(48, 166, 232)): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(themes[themeIndex].panel)
                cornerRadius = dp(when (themeIndex) { 0 -> 6; 2 -> 7; 3 -> 4; 4 -> 24; else -> 15 }).toFloat()
                setStroke(dp(if (themeIndex == 0 || themeIndex == 3) 2 else 1), accentColor())
            }
        }
        box.addView(TextView(this).apply {
            text = title; textSize = 14f; setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        box.addView(TextView(this).apply {
            text = detail; textSize = 11f; setTextColor(mutedColor())
            setPadding(0, dp(5), 0, 0)
        })
        return box
    }

    private fun tile(label: String, detail: String, icon: String, action: () -> Unit) {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(8), dp(12), dp(8), dp(12))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(themes[themeIndex].panel)
                cornerRadius = dp(when (themeIndex) { 0 -> 5; 2 -> 6; 3 -> 4; 4 -> 23; else -> 14 }).toFloat()
                setStroke(dp(if (themeIndex == 0 || themeIndex == 3) 2 else 1), accentColor())
            }
            setOnClickListener { action() }
        }
        item.addView(TextView(this).apply {
            text = icon; textSize = 25f; gravity = Gravity.CENTER
            setTextColor(accentColor())
        })
        item.addView(TextView(this).apply {
            text = label; textSize = 12f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); setTypeface(null, android.graphics.Typeface.BOLD)
        })
        item.addView(TextView(this).apply {
            text = detail; textSize = 9f; gravity = Gravity.CENTER
            setTextColor(mutedColor())
        })
        val lp = GridLayout.LayoutParams().apply {
            width = 0; height = dp(104); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            setMargins(dp(4), dp(4), dp(4), dp(4))
        }
        tileGrid.addView(item, lp)
    }

    private lateinit var tileGrid: GridLayout


    private fun home() {
        when (themeIndex) {
            0 -> homeComic()
            1 -> homeSpace()
            2 -> homeWorkshop()
            3 -> homeMotorsport()
            4 -> homeSoft()
            else -> homeCustom()
        }
        addDesktopSelector()
        renderDesktopWidgets()
        body.addView(Button(this).apply {
            text = "PERSONALIZAR WIDGETS DE ESTE ESCRITORIO"
            setOnClickListener { configureDesktopWidgets() }
        })
    }

    private fun homeHeading(kicker: String, heading: String) {
        body.addView(TextView(this).apply {
            text = kicker.uppercase(Locale("es", "ES")); textSize = 9f; letterSpacing = .16f
            setTextColor(accentColor()); setPadding(dp(3), dp(4), 0, dp(4))
        })
        body.addView(TextView(this).apply {
            text = heading; textSize = 23f; setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD); setPadding(dp(2), 0, 0, dp(9))
        })
    }

    private fun vehicleHero(style: Int) {
        val corner = when (style) { 0 -> 5; 2 -> 7; 3 -> 4; 4 -> 27; else -> 18 }
        val colors = when (style) {
            0 -> intArrayOf(Color.rgb(255, 207, 48), Color.rgb(244, 151, 34))
            1 -> intArrayOf(Color.rgb(78, 70, 165), Color.rgb(24, 28, 73))
            2 -> intArrayOf(Color.rgb(91, 94, 97), Color.rgb(37, 39, 42))
            3 -> intArrayOf(Color.rgb(194, 31, 45), Color.rgb(35, 29, 34))
            4 -> intArrayOf(Color.rgb(232, 147, 195), Color.rgb(111, 73, 123))
            else -> intArrayOf(Color.rgb(44, 132, 119), Color.rgb(27, 47, 52))
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(15), dp(14), dp(15), dp(14))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, colors
            ).apply {
                cornerRadius = dp(corner).toFloat()
                if (style == 0 || style == 3) setStroke(dp(2), Color.BLACK)
            }
        }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(TextView(this).apply {
            text = when (style) {
                0 -> "¡A RODAR!"
                1 -> "VELOCIDAD ORBITAL"
                2 -> "TELEMETRÍA"
                3 -> "LIVE SPEED"
                4 -> "TU VIAJE"
                else -> "ESTADO DEL VEHÍCULO"
            }
            textSize = 9f; letterSpacing = .12f; setTextColor(Color.WHITE)
        })
        left.addView(TextView(this).apply {
            text = lastSpeedKmh?.let { String.format(Locale.getDefault(), "%.0f", it) } ?: "—"
            textSize = 43f; setTextColor(Color.WHITE); setTypeface(null, android.graphics.Typeface.BOLD)
        })
        left.addView(TextView(this).apply {
            text = if (lastSpeedKmh == null) "km/h · GPS pendiente" else "km/h · GPS"
            textSize = 10f; setTextColor(Color.WHITE)
        })
        panel.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        right.addView(TextView(this).apply {
            text = "SEAT"; textSize = 10f; letterSpacing = .18f; setTextColor(Color.WHITE)
        })
        right.addView(TextView(this).apply {
            text = "Altea XL"; textSize = 18f; setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        right.addView(TextView(this).apply {
            text = "OBD2 ${if (obd2Client == null) "desconectado" else "conectado"}"
            textSize = 9f; setTextColor(Color.WHITE)
        })
        panel.addView(right)
        panel.setOnClickListener { page = 3; render() }
        body.addView(panel)
    }

    private fun addMainShortcuts(label: String) {
        section("Accesos principales", label)
        tileGrid = GridLayout(this).apply { columnCount = 3 }
        tile("Navegación", "Mapa y rutas", "➤") { page = 1; render() }
        tile("Música", "Biblioteca", "♫") { page = 2; render() }
        tile("Asistente", "Control de voz", "◉") { page = 4; render() }
        tile("Vehículo", "OBD2 / CAN", "◈") { page = 3; render() }
        tile("Mantenimiento", "Revisiones", "▤") { maintenance() }
        tile("Aplicaciones", "Abrir apps", "▦") { showApps() }
        body.addView(tileGrid)
    }

    private fun homeComic() {
        homeHeading("Comic drive · ilustración original · colores pop", "¡Hola, conductor!")
        val bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(15), dp(13), dp(15), dp(13))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(255, 207, 48)); cornerRadius = dp(7).toFloat()
                setStroke(dp(3), Color.BLACK)
            }
        }
        bubble.addView(TextView(this).apply {
            text = "¡ZUMM!  TU COCHE, TU MUNDO"
            textSize = 18f; setTextColor(Color.BLACK); setTypeface(null, android.graphics.Typeface.BLACK)
        })
        bubble.addView(TextView(this).apply {
            text = "Un panel de conducción con estética de viñeta y gráficos originales."
            textSize = 10f; setTextColor(Color.rgb(48, 36, 12))
        })
        body.addView(bubble)
        vehicleHero(0)
        addMainShortcuts("Tarjetas de alto contraste con contornos de cómic")
    }

    private fun homeSpace() {
        homeHeading("Deep space · constelaciones · exploración", "Centro de misión")
        val mission = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(12), dp(16), dp(12), dp(16))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(73, 57, 150), Color.rgb(14, 17, 51))
            ).apply { cornerRadius = dp(22).toFloat(); setStroke(dp(1), accentColor()) }
        }
        mission.addView(TextView(this).apply { text = "✦       ◉       ✧"; textSize = 28f; setTextColor(Color.WHITE) })
        mission.addView(TextView(this).apply {
            text = "DRIVE-01  /  SISTEMAS DE A BORDO"; textSize = 10f
            letterSpacing = .13f; setTextColor(Color.rgb(202, 196, 255))
        })
        mission.addView(TextView(this).apply {
            text = "Misión preparada"; textSize = 19f; setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        body.addView(mission)
        vehicleHero(1)
        addMainShortcuts("Módulos de navegación, audio, vehículo y comunicación")
    }

    private fun homeWorkshop() {
        homeHeading("Engine lab · metal · mecánica", "Taller de a bordo")
        body.addView(TextView(this).apply {
            text = "⚙  DIAGNÓSTICO     /     TELEMETRÍA     /     SERVICIO"
            textSize = 10f; letterSpacing = .08f; setTextColor(Color.WHITE)
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(68, 70, 73)); cornerRadius = dp(5).toFloat()
                setStroke(dp(1), accentColor())
            }
        })
        vehicleHero(2)
        section("Banco de herramientas")
        val tools = GridLayout(this).apply { columnCount = 2 }
        listOf("MOTOR / OBD2" to "Diagnóstico", "CANBUS" to "Interfaz de radio",
            "SERVICIO" to "Mantenimiento", "RUTA / GPS" to "Posición").forEach { pair ->
            val item = card(pair.first, pair.second)
            tools.addView(item, GridLayout.LayoutParams().apply {
                width = 0; height = dp(74); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
        body.addView(tools)
        addMainShortcuts("Accesos de taller y conducción")
    }

    private fun homeMotorsport() {
        homeHeading("Motorsport · carbono · alto contraste", "DRIVER / CONTROL")
        body.addView(TextView(this).apply {
            text = "● SYSTEM READY       ━━━━━━━━━       MCAD MOTORSPORT"
            textSize = 10f; letterSpacing = .06f; setTextColor(Color.WHITE)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(188, 27, 43)); cornerRadius = dp(3).toFloat()
            }
        })
        vehicleHero(3)
        val data = GridLayout(this).apply { columnCount = 2 }
        listOf("CANBUS RX" to "${radioCanBusSnapshot.rxFrames} tramas",
            "OBD2" to if (obd2Client == null) "OFFLINE" else "ONLINE",
            "AUDIO" to if (currentTrack in tracks.indices) "PLAYING" else "STANDBY",
            "GPS" to if (lastSpeedKmh == null) "NO FIX" else "FIX OK").forEach { pair ->
            data.addView(card(pair.first, pair.second), GridLayout.LayoutParams().apply {
                width = 0; height = dp(72); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
        body.addView(data)
        addMainShortcuts("Controles principales del conductor")
    }

    private fun homeSoft() {
        homeHeading("Soft drive · tonos pastel · líneas suaves", "Tu viaje comienza aquí")
        val welcome = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(18), dp(19), dp(18), dp(19))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(235, 155, 201), Color.rgb(111, 76, 127))
            ).apply { cornerRadius = dp(29).toFloat() }
        }
        welcome.addView(TextView(this).apply { text = "♡"; textSize = 34f; setTextColor(Color.WHITE) })
        welcome.addView(TextView(this).apply {
            text = "Conduce a tu manera"; textSize = 19f; setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        welcome.addView(TextView(this).apply {
            text = "Todo lo importante, en un solo lugar"; textSize = 10f; setTextColor(Color.WHITE)
        })
        body.addView(welcome)
        vehicleHero(4)
        addMainShortcuts("Accesos de formas suaves y espacios amplios")
    }

    private fun homeCustom() {
        homeHeading("My drive · tu fotografía · tus colores", "Tu espacio personal")
        val wallpaper = prefs.getString("wallpaper_uri", null)
        val personal = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(17), dp(18), dp(17), dp(18))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(38, 104, 96), Color.rgb(22, 42, 49))
            ).apply { cornerRadius = dp(19).toFloat(); setStroke(dp(1), accentColor()) }
        }
        personal.addView(TextView(this).apply {
            text = if (wallpaper == null) "▧  ELIGE TU FOTOGRAFÍA" else "▧  FONDO PERSONAL CONFIGURADO"
            textSize = 16f; setTextColor(Color.WHITE); setTypeface(null, android.graphics.Typeface.BOLD)
        })
        personal.addView(TextView(this).apply {
            text = "El fondo elegido se aplica al escritorio. Puedes cambiarlo cuando quieras."
            textSize = 10f; setTextColor(Color.rgb(222, 239, 235)); setPadding(0, dp(5), 0, dp(7))
        })
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(Button(this).apply { text = "FOTOGRAFÍA"; setOnClickListener { chooseWallpaper() } },
            LinearLayout.LayoutParams(0, dp(45), 1f))
        actions.addView(Button(this).apply { text = "COLOR"; setOnClickListener { chooseCustomAccent() } },
            LinearLayout.LayoutParams(0, dp(45), 1f))
        personal.addView(actions)
        body.addView(personal)
        vehicleHero(5)
        addMainShortcuts("Tus accesos directos y paneles personales")
    }

    private fun chooseCustomAccent() {
        val colors = linkedMapOf(
            "Turquesa" to Color.rgb(67, 205, 178), "Azul" to Color.rgb(70, 160, 240),
            "Violeta" to Color.rgb(164, 125, 245), "Ámbar" to Color.rgb(244, 183, 60),
            "Rosa" to Color.rgb(238, 128, 184), "Rojo" to Color.rgb(230, 65, 75)
        )
        AlertDialog.Builder(this).setTitle("Color de acento")
            .setItems(colors.keys.toTypedArray()) { _, which ->
                prefs.edit().putInt("custom_accent", colors.values.elementAt(which)).apply()
                render()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun addDesktopSelector() {
        section("Escritorios", "Tres espacios independientes con widgets propios")
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        (0..2).forEach { index ->
            row.addView(Button(this).apply {
                text = when (index) { 0 -> "INICIO"; 1 -> "MULTIMEDIA"; else -> "VEHÍCULO" }
                isSelected = desktopIndex == index
                alpha = if (desktopIndex == index) 1f else .62f
                setOnClickListener {
                    desktopIndex = index
                    prefs.edit().putInt("desktop_index", index).apply()
                    render()
                }
            }, LinearLayout.LayoutParams(0, dp(43), 1f))
        }
        body.addView(row)
    }

    private fun desktopWidgetIds(): MutableList<String> {
        val defaults = listOf("clock", "date", "speed", "media", "vehicle", "shortcuts")
        val raw = prefs.getString("desktop_widgets_$desktopIndex", null)
        return (raw?.split(",")?.filter { it in WIDGET_IDS } ?: defaults).distinct().toMutableList()
    }

    private fun saveDesktopWidgetIds(ids: List<String>) {
        prefs.edit().putString("desktop_widgets_$desktopIndex", ids.joinToString(",")).apply()
    }

    private fun renderDesktopWidgets() {
        section("Widgets del escritorio ${desktopIndex + 1}", "Arrastra un widget sobre otro para reordenarlo. Mantén pulsado para ajustar tamaño o quitarlo.")
        val grid = GridLayout(this).apply { columnCount = 2; useDefaultMargins = false }
        widgetValueViews.clear()
        val ids = desktopWidgetIds()
        if (ids.isEmpty()) {
            body.addView(card("Escritorio vacío", "Pulsa Personalizar widgets para añadir módulos."))
            return
        }
        ids.forEach { id ->
            val data = widgetData(id)
            val wide = prefs.getStringSet("wide_widgets_$desktopIndex", emptySet())?.contains(id) == true
            val tall = prefs.getStringSet("tall_widgets_$desktopIndex", emptySet())?.contains(id) == true
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(themes[themeIndex].panel)
                    cornerRadius = dp(when (themeIndex) { 0 -> 6; 2 -> 7; 3 -> 4; 4 -> 22; else -> 14 }).toFloat()
                    setStroke(dp(1), accentColor())
                }
                setOnClickListener { openWidget(id) }
                setOnLongClickListener {
                    val clip = android.content.ClipData.newPlainText("widget", id)
                    if (Build.VERSION.SDK_INT >= 24) startDragAndDrop(clip, View.DragShadowBuilder(this), id, 0)
                    else startDrag(clip, View.DragShadowBuilder(this), id, 0)
                    true
                }
                setOnDragListener { target, event ->
                    when (event.action) {
                        android.view.DragEvent.ACTION_DRAG_STARTED -> event.clipDescription?.hasMimeType("text/plain") == true
                        android.view.DragEvent.ACTION_DRAG_ENTERED -> { alpha = .55f; true }
                        android.view.DragEvent.ACTION_DRAG_EXITED -> { alpha = 1f; true }
                        android.view.DragEvent.ACTION_DROP -> {
                            alpha = 1f
                            val dragged = event.localState as? String
                            if (dragged != null && dragged != id) {
                                val order = desktopWidgetIds()
                                val from = order.indexOf(dragged); val to = order.indexOf(id)
                                if (from >= 0 && to >= 0) { order.removeAt(from); order.add(to, dragged); saveDesktopWidgetIds(order); render() }
                            }
                            true
                        }
                        android.view.DragEvent.ACTION_DRAG_ENDED -> { alpha = 1f; true }
                        else -> true
                    }
                }
            }
            item.addView(TextView(this).apply {
                text = data.first; textSize = 10f; letterSpacing = .08f
                setTextColor(accentColor())
            })
            item.addView(TextView(this).apply {
                text = data.second; textSize = if (wide) 18f else 15f
                setTextColor(Color.WHITE); setTypeface(null, android.graphics.Typeface.BOLD)
                maxLines = 2
                widgetValueViews[id] = this
            })
            item.addView(TextView(this).apply {
                text = when { wide -> "ANCHO"; tall -> "ALTO"; else -> "COMPACTO" }; textSize = 8f
                setTextColor(Color.LTGRAY)
            })
            val span = if (wide) 2 else 1
            grid.addView(item, GridLayout.LayoutParams().apply {
                width = 0; height = dp(if (wide) 118 else if (tall) 176 else 104)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, span, 1f)
                rowSpec = GridLayout.spec(GridLayout.UNDEFINED)
                setMargins(dp(4), dp(4), dp(4), dp(4))
            })
        }
        body.addView(grid)
    }

    private fun widgetData(id: String): Pair<String, String> = when (id) {
        "clock" -> "RELOJ" to java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date())
        "date" -> "FECHA" to java.text.SimpleDateFormat("EEE, dd MMM", Locale("es", "ES")).format(java.util.Date())
        "speed" -> "VELOCIDAD GPS" to (lastSpeedKmh?.let { String.format(Locale.getDefault(), "%.0f km/h", it) } ?: "Sin señal GPS")
        "media" -> "MULTIMEDIA" to (tracks.getOrNull(currentTrack)?.title ?: externalMedia.description().substringBefore("\n").takeIf { it.isNotBlank() } ?: "Sin reproducción")
        "vehicle" -> "ESTADO DEL COCHE" to "CAN ${radioCanBusSnapshot.rxFrames} RX · OBD2 ${if (obd2Client == null) "OFF" else "ON"}"
        "canbus" -> "CANBUS" to "${hiworldSnapshot.messages} mensajes Hiworld"
        "obd2" -> "OBD2" to if (obd2Client == null) "Adaptador desconectado" else "Adaptador conectado"
        "shortcuts" -> "ACCESOS" to "Mapa · Música · Voz · Coche"
        "maintenance" -> "MANTENIMIENTO" to "Kilometraje ${prefs.getString("vehicle_odometer", "no indicado")} km"
        "battery" -> {
            val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = battery?.getIntExtra("level", -1) ?: -1
            val scale = battery?.getIntExtra("scale", 100) ?: 100
            "BATERÍA" to if (level >= 0) "${(level * 100) / scale} %" else "No disponible"
        }
        else -> "WIDGET" to "Sin datos"
    }

    private fun openWidget(id: String) {
        when (id) {
            "speed" -> startMapGps()
            "media" -> { page = 2; render() }
            "vehicle", "canbus", "obd2" -> { page = 3; render() }
            "shortcuts" -> showApps()
            "maintenance" -> maintenance()
            else -> statusOrToast(widgetData(id).second)
        }
    }

    private fun showWidgetActions(id: String) {
        val options = arrayOf("Mover arriba", "Mover abajo", "Cambiar tamaño (compacto / ancho / alto)", "Quitar")
        AlertDialog.Builder(this).setTitle("Widget: ${widgetData(id).first}")
            .setItems(options) { _, choice ->
                val ids = desktopWidgetIds()
                val index = ids.indexOf(id)
                when (choice) {
                    0 -> if (index > 0) { ids.removeAt(index); ids.add(index - 1, id) }
                    1 -> if (index >= 0 && index < ids.lastIndex) { ids.removeAt(index); ids.add(index + 1, id) }
                    2 -> {
                        val wide = (prefs.getStringSet("wide_widgets_$desktopIndex", emptySet()) ?: emptySet()).toMutableSet()
                        val tall = (prefs.getStringSet("tall_widgets_$desktopIndex", emptySet()) ?: emptySet()).toMutableSet()
                        when {
                            id !in wide && id !in tall -> wide.add(id)
                            id in wide -> { wide.remove(id); tall.add(id) }
                            else -> tall.remove(id)
                        }
                        prefs.edit().putStringSet("wide_widgets_$desktopIndex", wide)
                            .putStringSet("tall_widgets_$desktopIndex", tall).apply()
                    }
                    3 -> ids.remove(id)
                }
                saveDesktopWidgetIds(ids)
                if (choice == 0 || choice == 1 || choice == 3) render()
                else render()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun configureDesktopWidgets() {
        val labels = WIDGET_IDS.map { WIDGET_LABELS[it] ?: it }.toTypedArray()
        val selected = WIDGET_IDS.map { it in desktopWidgetIds() }.toBooleanArray()
        AlertDialog.Builder(this).setTitle("Widgets del escritorio ${desktopIndex + 1}")
            .setMultiChoiceItems(labels, selected) { _, which, checked ->
                selected[which] = checked
                val ids = WIDGET_IDS.filterIndexed { index, _ -> selected[index] }
                saveDesktopWidgetIds(ids)
            }.setPositiveButton("Guardar") { _, _ -> render() }
            .setNegativeButton("Cancelar", null).show()
    }

    private val WIDGET_IDS = listOf("clock", "date", "speed", "media", "vehicle", "canbus", "obd2", "shortcuts", "maintenance", "battery")
    private val WIDGET_LABELS = mapOf(
        "clock" to "Reloj", "date" to "Fecha", "speed" to "Velocidad GPS",
        "media" to "Multimedia", "vehicle" to "Estado del coche", "canbus" to "CANBUS Hiworld",
        "obd2" to "OBD2", "shortcuts" to "Accesos rápidos", "maintenance" to "Mantenimiento",
        "battery" to "Batería"
    )
    private fun navigationPage() {
        section("Navegación", "Mapas offline MBTiles, GPS y avisos locales de carretera")
        body.addView(card("Mapa sin conexión", "Importa un archivo raster MBTiles descargado previamente. El mapa se dibuja desde el almacenamiento local y no necesita datos móviles."))
        mapView = OfflineMapView(this).apply {
            setBackgroundColor(Color.rgb(28,38,42))
            val savedMap = File(filesDir, "offline-map.mbtiles")
            if (savedMap.exists()) openMbTiles(savedMap.absolutePath)
        }
        body.addView(mapView, LinearLayout.LayoutParams(-1, dp(260)))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(Button(this).apply { text = "IMPORTAR MBTILES"; setOnClickListener { pickMbTiles() } }, LinearLayout.LayoutParams(0, dp(48), 1f))
        row.addView(Button(this).apply { text = "CENTRAR GPS"; setOnClickListener { startMapGps() } }, LinearLayout.LayoutParams(0, dp(48), 1f))
        body.addView(row)
        val zoomRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        zoomRow.addView(Button(this).apply { text = "− ZOOM"; setOnClickListener { mapView?.zoomBy(-1) } }, LinearLayout.LayoutParams(0, dp(44), 1f))
        zoomRow.addView(Button(this).apply { text = "+ ZOOM"; setOnClickListener { mapView?.zoomBy(1) } }, LinearLayout.LayoutParams(0, dp(44), 1f))
        body.addView(zoomRow)
        body.addView(card("Avisos de carretera", "${roadAlerts.count()} puntos importados. Admite GeoJSON con geometrías Point y propiedades name/type o category."))
        body.addView(Button(this).apply { text = "IMPORTAR AVISOS GEOJSON"; setOnClickListener { pickRoadAlerts() } })
        body.addView(card("Alcance de esta versión", "Visor offline de cartografía raster y avisos de proximidad mediante GPS. No calcula rutas giro a giro sin conexión ni incluye mapas comerciales precargados."))
        body.addView(Button(this).apply { text="ABRIR GOOGLE MAPS"; setOnClickListener { openMaps() } })
        body.addView(Button(this).apply { text="ABRIR WAZE"; setOnClickListener {
            val launch = packageManager.getLaunchIntentForPackage("com.waze")
            if (launch != null) startActivity(launch) else statusOrToast("Waze no está instalado")
        } })
    }

    private fun pickMbTiles() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }
        startActivityForResult(intent, 708)
    }
    private fun pickRoadAlerts() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }
        startActivityForResult(intent, 709)
    }
    private fun importMbTiles(uri: Uri) {
        try {
            val file = File(filesDir, "offline-map.mbtiles")
            contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { output -> input.copyTo(output) } }
            val opened = mapView?.openMbTiles(file.absolutePath) == true
            if (opened) statusOrToast("MBTiles raster importado (${file.length() / 1024 / 1024} MB)")
            else statusOrToast("Archivo no compatible: se requiere MBTiles raster con tabla tiles y teselas PNG/JPEG/WebP")
            mapView?.invalidate()
        } catch (e: Exception) { statusOrToast("No se pudo importar MBTiles: ${e.localizedMessage}") }
    }
    private fun importRoadAlerts(uri: Uri) {
        try {
            val raw = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val count = roadAlerts.importGeoJson(raw)
            statusOrToast("$count avisos de carretera importados")
            if (page == 1) render()
        } catch (e: Exception) { statusOrToast("GeoJSON no válido: ${e.localizedMessage}") }
    }
    private fun startMapGps() {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 710)
            return
        }
        try {
            val provider = if (fine) LocationManager.GPS_PROVIDER else LocationManager.NETWORK_PROVIDER
            val last = locationManager.getLastKnownLocation(provider)
            if (last != null) mapView?.setLocation(last.latitude, last.longitude)
            locationManager.requestLocationUpdates(provider, 2000L, 3f, mapLocationListener)
            statusOrToast("GPS activo para mapa y avisos de proximidad")
        } catch (e: Exception) { statusOrToast("No se pudo iniciar GPS: ${e.localizedMessage}") }
    }
    private fun stopMapGps() { runCatching { locationManager.removeUpdates(mapLocationListener) } }

    private fun musicPage() {
        section("Centro multimedia", "Biblioteca local, archivos USB y control de reproducción")
        val now = if (currentTrack in tracks.indices) tracks[currentTrack] else null
        body.addView(card("REPRODUCIENDO AHORA",
            now?.let { "${it.title}\\n${it.artist}" } ?: "Selecciona una canción de tu biblioteca"))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(Button(this).apply { text="⟲ ESCANEAR"; setOnClickListener { requestMusic() } }, LinearLayout.LayoutParams(0, dp(48), 1f))
        row.addView(Button(this).apply { text="USB / ARCHIVOS"; setOnClickListener { pickAudioFiles() } }, LinearLayout.LayoutParams(0, dp(48), 1f))
        body.addView(row)
        val controls = LinearLayout(this).apply { gravity=Gravity.CENTER; orientation=LinearLayout.HORIZONTAL }
        controls.addView(Button(this).apply { text="◀"; setOnClickListener { if(tracks.isNotEmpty()) playAt((currentTrack-1).coerceAtLeast(0)) } })
        controls.addView(Button(this).apply { text="▶ / ❚❚"; setOnClickListener { togglePlayback() } })
        controls.addView(Button(this).apply { text="▶▶"; setOnClickListener { if(tracks.isNotEmpty()) playAt((currentTrack+1).coerceAtMost(tracks.lastIndex)) } })
        body.addView(controls)
        section("Biblioteca", "${tracks.size} pistas disponibles")
        tracks.forEachIndexed { i, t ->
            val rowTrack = card(t.title, t.artist)
            rowTrack.setOnClickListener { playAt(i) }
            body.addView(rowTrack)
        }
        if (tracks.isEmpty()) body.addView(card("Biblioteca vacía", "Escanea el almacenamiento o selecciona archivos de una unidad USB para empezar."))
        section("Control de aplicaciones externas", externalMedia.description())
        val mediaRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        mediaRow.addView(Button(this).apply { text = "ANTERIOR"; setOnClickListener { statusOrToast(externalMedia.control("previous")); render() } }, LinearLayout.LayoutParams(0, dp(46), 1f))
        mediaRow.addView(Button(this).apply { text = "PLAY"; setOnClickListener { statusOrToast(externalMedia.control("play")); render() } }, LinearLayout.LayoutParams(0, dp(46), 1f))
        mediaRow.addView(Button(this).apply { text = "PAUSA"; setOnClickListener { statusOrToast(externalMedia.control("pause")); render() } }, LinearLayout.LayoutParams(0, dp(46), 1f))
        mediaRow.addView(Button(this).apply { text = "SIGUIENTE"; setOnClickListener { statusOrToast(externalMedia.control("next")); render() } }, LinearLayout.LayoutParams(0, dp(46), 1f))
        body.addView(mediaRow)
        body.addView(Button(this).apply { text = "AUTORIZAR CONTROL MULTIMEDIA"; setOnClickListener { requestMediaSessionAccess() } })
        body.addView(card("Compatibilidad", "Controla apps que publiquen una MediaSession Android (por ejemplo Spotify y reproductores compatibles). No puede controlar una app que no exponga sesión multimedia."))
    }

    private fun toolsPage() {
        val active = CanBusProfiles.load(this)
        val protocol = CanBusProfiles.protocols.firstOrNull { it.code == active.protocolCode }?.label ?: "Protocolo ${active.protocolCode}"
        section("Centro del vehículo", "Diagnóstico y mantenimiento")
        body.addView(card("PERFIL OBD2 / ELM327 ACTIVO", "${active.name}\\n${active.make} ${active.model} ${active.year}\\n$protocol"))
        body.addView(card("OBD2 EXTERNO · ELM327", if (obd2Client == null) "Sin conexión. Empareja un adaptador ELM327 Bluetooth para consultar parámetros reales." else "Conexión OBD2 iniciada. Los valores se muestran al recibirse."))
        body.addView(Button(this).apply { text="CONECTAR / DIAGNOSTICAR OBD2"; setOnClickListener { diagnostic() } })
        section("CANBUS integrado de la radio", "Perfil leído de la configuración facilitada y propiedades visibles del firmware")
        body.addView(card("CAN PRO V9.0.6 · INTERFAZ DE RADIO", (radioInfo ?: RadioCanBusDetector.detect(this)).summary() + "\n\n" + radioCanBusSnapshot.describe()))
        body.addView(card("HIWORLD · ESCUCHA PASIVA", hiworldSnapshot.summary() + "\n\nLas acciones recibidas se muestran con sus extras originales. Los nombres de acciones candidatas deben confirmarse en este firmware."))
        body.addView(Button(this).apply { text = "ACTUALIZAR DIAGNÓSTICO HIWORLD"; setOnClickListener { statusOrToast(hiworldSnapshot.summary()) } })
        body.addView(Button(this).apply { text="VOLVER A DETECTAR CANBUS"; setOnClickListener { radioInfo = RadioCanBusDetector.detect(this@MainActivity); detectRadioCanBus() } })
        body.addView(Button(this).apply { text="ABRIR CONFIGURACIÓN CANBUS DE FÁBRICA"; setOnClickListener { openFactoryCanBusSettings() } })
        body.addView(Button(this).apply { text="ACTIVAR MONITOR DE TRAMAS CANBUS"; setOnClickListener { setCanBusTrace(true) } })
        body.addView(Button(this).apply { text="DETENER MONITOR DE TRAMAS"; setOnClickListener { setCanBusTrace(false) } })
        body.addView(Button(this).apply { text="CONFIGURAR PERFIL OBD2 / ELM327"; setOnClickListener { canbusSettings() } })
        body.addView(Button(this).apply { text="PERFILES OBD2 / ELM327"; setOnClickListener { selectCanbusProfile() } })
        body.addView(Button(this).apply { text="IMPORTAR PERFIL"; setOnClickListener { importCanbusProfile() } })
        body.addView(Button(this).apply { text="EXPORTAR PERFIL"; setOnClickListener { exportCanbusProfile() } })
        body.addView(Button(this).apply { text="MANTENIMIENTO Y REVISIONES"; setOnClickListener { maintenance() } })
        body.addView(card("Compatibilidad", "Los perfiles ELM327 configuran únicamente OBD-II externo. La lectura Hiworld es pasiva: se muestran los broadcasts recibidos y sus campos originales. Las acciones candidatas y los nombres de señales no se dan por confirmados hasta recibir datos reales de tu firmware."))
    }

    private fun assistantPage() {
        section("Asistente de voz", "Control manos libres · Español")
        val orb = LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER
            setPadding(dp(16), dp(25), dp(16), dp(25))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(themes[themeIndex].accent, themes[themeIndex].bg)
            ).apply { cornerRadius=dp(22).toFloat() }
        }
        orb.addView(TextView(this).apply {
            text="◉"; textSize=64f; gravity=Gravity.CENTER; setTextColor(accentSoftColor())
        })
        orb.addView(TextView(this).apply {
            text="HOLA, COCHE"; textSize=18f; gravity=Gravity.CENTER
            setTextColor(Color.WHITE); setTypeface(null, android.graphics.Typeface.BOLD)
        })
        orb.addView(TextView(this).apply {
            text="Pulsa para hablar"; textSize=12f; gravity=Gravity.CENTER
            setTextColor(mutedColor())
        })
        orb.setOnClickListener { startVoice() }
        body.addView(orb)
        body.addView(Button(this).apply {
            text="🎙  HABLAR AHORA"; setOnClickListener { startVoice() }
        })
        val modelPath = getSharedPreferences("carlauncher_voice", MODE_PRIVATE).getString("model_path", null)
        body.addView(card("Reconocimiento offline propio", if (modelPath != null && File(modelPath, "conf/model.conf").exists() && File(modelPath, "am/final.mdl").exists()) "Modelo español Vosk instalado. La escucha continua usa un servicio en primer plano y muestra una notificación persistente." else "El modelo español se está copiando al almacenamiento privado. Espera a que aparezca el aviso de instalación antes de activar la escucha."))
        val voiceCount = tts?.voices?.count { it.locale.language == "es" } ?: 0
        body.addView(card("Voces de salida en español", "$voiceCount voces españolas detectadas en el motor TTS del dispositivo. La selección masculina/femenina solo aparece si el motor identifica una voz de ese tipo; no se simula una voz que no esté instalada. Puedes instalar datos adicionales desde Ajustes de texto a voz de Android."))
        body.addView(Button(this).apply { text="REINSTALAR / IMPORTAR MODELO ESPAÑOL OFFLINE"; setOnClickListener { importVoskModel() } })
        body.addView(card("Modelo incluido", "El modelo Vosk small-es-0.42 se copia automáticamente al almacenamiento privado en el primer inicio. La primera copia puede tardar y requiere espacio libre."))
        body.addView(Button(this).apply { text="ACTIVAR ESCUCHA CONTINUA · FRASE CONFIGURABLE"; setOnClickListener { startVoskWake() } })
        body.addView(Button(this).apply { text="DETENER ESCUCHA CONTINUA"; setOnClickListener { stopVoskWake() } })
        section("Comandos disponibles")
        body.addView(card("Navegación", "«Abre navegación» · «Abre Waze»"))
        body.addView(card("Multimedia", "«Abre música» · «Pausa» · «Siguiente» · «Anterior»"))
        body.addView(card("Vehículo", "«Diagnóstico» · «Mantenimiento» · «Configurar CANBUS»"))
        body.addView(card("Apariencia", "«Tema espacial» · «Tema automoción» · «Tema femenino»"))
        body.addView(card("Configuración de voz", "Asistente: ${prefs.getString("assistant_name", "Coche")} · Activación: ${prefs.getString("wake_phrase", "Hola, coche")} · Voz: ${prefs.getString("voice_gender", "Automática")} · Estilo: ${prefs.getString("voice_style", "Neutra")}"))
        body.addView(Button(this).apply { text="PERSONALIZAR ASISTENTE Y COMANDOS"; setOnClickListener { voiceSettings() } })
    }

    private fun settingsPage() {
        section("Personalización", "Configura el aspecto y el comportamiento del launcher")
        body.addView(card("Apariencia actual", themes[themeIndex].name))
        body.addView(Button(this).apply { text="SELECCIONAR TEMA"; setOnClickListener { chooseTheme() } })
        body.addView(Button(this).apply { text="ELEGIR FOTOGRAFÍA DE FONDO"; setOnClickListener { chooseWallpaper() } })
        body.addView(Button(this).apply { text="ESCRITORIOS Y WIDGETS"; setOnClickListener { widgets() } })
        section("Sistema")
        body.addView(card("CANBUS DE FÁBRICA", (radioInfo ?: RadioCanBusDetector.detect(this)).summary() + "\n\n" + radioCanBusSnapshot.describe()))
        body.addView(Button(this).apply { text="DETECTAR CANBUS DE LA RADIO"; setOnClickListener { radioInfo = RadioCanBusDetector.detect(this@MainActivity); detectRadioCanBus() } })
        body.addView(Button(this).apply { text="ABRIR CONFIGURACIÓN CANBUS ORIGINAL"; setOnClickListener { openFactoryCanBusSettings() } })
        body.addView(Button(this).apply { text="ACTIVAR MONITOR DE TRAMAS"; setOnClickListener { setCanBusTrace(true) } })
        body.addView(Button(this).apply { text="DETENER MONITOR DE TRAMAS"; setOnClickListener { setCanBusTrace(false) } })
        body.addView(Button(this).apply { text="PERFILES OBD2 / ELM327"; setOnClickListener { canbusSettings() } })
        body.addView(Button(this).apply { text="APLICACIONES INSTALADAS"; setOnClickListener { showApps() } })
        body.addView(Button(this).apply { text="AJUSTES ANDROID"; setOnClickListener { startActivity(Intent(Settings.ACTION_SETTINGS)) } })
        body.addView(card("Información de la aplicación", "CarLauncher Pro · Android 11 o superior\nDiseño adaptado a pantallas de radio 1024 × 600."))
    }

    private fun voiceSettings() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(6), dp(14), dp(4)) }
        fun field(hintText: String, key: String, default: String) = EditText(this).apply {
            hint = hintText; setText(prefs.getString(key, default)); textSize = 14f
        }
        val assistantName = field("Nombre del asistente", "assistant_name", "Coche")
        val wake = field("Frase de activación", "wake_phrase", "Hola, coche")
        val genderOptions = listOf("Automática", "Femenina", "Masculina")
        val gender = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, genderOptions)
            setSelection(genderOptions.indexOf(prefs.getString("voice_gender", "Automática")).coerceAtLeast(0))
        }
        val styleOptions = listOf("Neutra", "Cercana", "Seria", "Deportiva", "Divertida")
        val style = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, styleOptions)
            setSelection(styleOptions.indexOf(prefs.getString("voice_style", "Neutra")).coerceAtLeast(0))
        }
        val commands = EditText(this).apply {
            hint = "frase = acción\nEjemplo: pon música = música\nUna regla por línea"
            setText(prefs.getString("voice_custom_commands", "")); minLines = 4; textSize = 12f
        }
        val spanishVoices = (tts?.voices ?: emptySet()).filter { it.locale.language == "es" }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
        val voiceLabels = if (spanishVoices.isEmpty()) listOf("No hay voces españolas instaladas en el motor TTS")
            else spanishVoices.map { "${it.name} (${it.locale.displayName})" }
        val voicePicker = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, voiceLabels)
            val saved = prefs.getString("voice_name", null)
            val index = spanishVoices.indexOfFirst { it.name == saved }
            if (index >= 0) setSelection(index)
        }
        panel.addView(TextView(this).apply { text = "NOMBRE"; setTextColor(Color.LTGRAY) }); panel.addView(assistantName)
        panel.addView(TextView(this).apply { text = "FRASE DE ACTIVACIÓN"; setTextColor(Color.LTGRAY) }); panel.addView(wake)
        panel.addView(TextView(this).apply { text = "VOZ ESPAÑOLA DISPONIBLE EN EL MOTOR TTS"; setTextColor(Color.LTGRAY) }); panel.addView(gender)
        panel.addView(TextView(this).apply { text = "VOZ TTS ESPAÑOLA INSTALADA"; setTextColor(Color.LTGRAY) }); panel.addView(voicePicker)
        panel.addView(TextView(this).apply { text = "PERSONALIDAD"; setTextColor(Color.LTGRAY) }); panel.addView(style)
        panel.addView(TextView(this).apply { text = "COMANDOS PERSONALIZADOS"; setTextColor(Color.LTGRAY) }); panel.addView(commands)
        AlertDialog.Builder(this).setTitle("Configurar asistente propio").setView(ScrollView(this).apply { addView(panel) })
            .setPositiveButton("Guardar") { _, _ ->
                prefs.edit().putString("assistant_name", assistantName.text.toString().ifBlank { "Coche" })
                    .putString("wake_phrase", wake.text.toString().ifBlank { "Hola, coche" })
                    .putString("voice_gender", gender.selectedItem.toString())
                    .putString("voice_style", style.selectedItem.toString())
                    .putString("voice_name",
                        if (gender.selectedItem.toString() == "Automática")
                            spanishVoices.getOrNull(voicePicker.selectedItemPosition)?.name ?: ""
                        else "")
                    .putString("voice_custom_commands", commands.text.toString()).apply()
                applyPreferredTtsVoice(); render()
            }.setNeutralButton("Probar voz") { _, _ ->
                val selectedVoice = if (gender.selectedItem.toString() == "Automática") {
                    spanishVoices.getOrNull(voicePicker.selectedItemPosition)
                } else {
                    val wanted = gender.selectedItem.toString()
                    spanishVoices.firstOrNull {
                        val n = it.name.lowercase(Locale.ROOT)
                        if (wanted == "Femenina") n.contains("female") || n.contains("woman") || n.contains("fem")
                        else (n.contains("male") && !n.contains("female")) ||
                            (n.contains("man") && !n.contains("woman")) || n.contains("masc")
                    }
                }
                if (gender.selectedItem.toString() != "Automática" && selectedVoice == null) {
                    Toast.makeText(this, "No hay una voz ${gender.selectedItem.toString().lowercase(Locale.ROOT)} identificable en el motor TTS instalado. Instala otra voz española en Android.", Toast.LENGTH_LONG).show()
                } else {
                    selectedVoice?.let { tts?.voice = it }
                    say("Hola, soy ${assistantName.text}. Estoy preparada.")
                }
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun applyPreferredTtsVoice() {
        val engine = tts ?: return
        val voices = engine.voices?.filter { it.locale.language == "es" } ?: emptyList()
        val savedName = prefs.getString("voice_name", "") ?: ""
        val exact = voices.firstOrNull { it.name == savedName }
        val wanted = prefs.getString("voice_gender", "Automática") ?: "Automática"
        val genderMatch = when (wanted) {
            "Femenina" -> voices.firstOrNull { it.name.contains("female", true) || it.name.contains("woman", true) || it.name.contains("fem", true) }
            "Masculina" -> voices.firstOrNull {
                val n = it.name.lowercase(Locale.ROOT)
                (n.contains("male") && !n.contains("female")) ||
                    (n.contains("man") && !n.contains("woman")) || n.contains("masc")
            }
            else -> null
        }
        val selected = exact ?: genderMatch ?: if (wanted == "Automática") voices.firstOrNull() else null
        if (selected != null) {
            engine.voice = selected
            prefs.edit().putString("voice_name", selected.name).apply()
        } else if (voices.isEmpty()) {
            statusOrToast("El motor TTS no ofrece voces españolas instaladas. Instala datos de voz es-ES en Android.")
        } else {
            statusOrToast("No se ha encontrado una voz ${wanted.lowercase(Locale.ROOT)}. Elige Automática o instala otra voz española.")
        }
    }

    private fun detectRadioCanBus() {
        radioInfo = RadioCanBusDetector.detect(this)
        val report = radioInfo!!.summary()
        AlertDialog.Builder(this).setTitle("Identificación del CANBUS integrado")
            .setMessage(report + "\n\nLa detección de plataforma y del paquete no lee las tramas del vehículo. Para eso se necesita la interfaz propietaria del decodificador/MCU de este firmware.")
            .setPositiveButton("Aceptar", null).show()
    }

    private fun setCanBusTrace(enabled: Boolean) {
        val receivers = listOf("com.xygala.canbus", "com.kyhero.car.myhost", "com.kyhero.car.myhost2")
        runCatching {
            receivers.forEach { pkg ->
                sendBroadcast(Intent("com.xygala.canbus.printdata").setPackage(pkg).putExtra("isStart", enabled))
            }
        }.onSuccess {
            statusOrToast(if (enabled) "Solicitud de monitor CAN enviada a los componentes XY-AUTO visibles" else "Solicitud de parada del monitor CAN enviada")
        }.onFailure { statusOrToast("No se pudo solicitar el monitor CAN: ${it.localizedMessage}") }
    }

    private fun openFactoryCanBusSettings() {
        val launch = packageManager.getLaunchIntentForPackage("com.xygala.canbus")
            ?: packageManager.getLaunchIntentForPackage("com.kyhero.car.myhost")
            ?: packageManager.getLaunchIntentForPackage("com.kyhero.car.myhost2")
            ?: packageManager.getLaunchIntentForPackage("com.xyauto.Settings")
        if (launch != null) runCatching { startActivity(launch) }
            .onFailure { statusOrToast("No se pudo abrir CANBUS de fábrica: ${it.localizedMessage}") }
        else statusOrToast("Android no encuentra la aplicación CANBUS de fábrica. Puede estar integrada en Ajustes del fabricante.")
    }

    private fun requestMediaSessionAccess() {
        val component = ComponentName(this, CarMediaNotificationListener::class.java)
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val granted = Build.VERSION.SDK_INT >= 27 && manager.isNotificationListenerAccessGranted(component)
        if (granted) {
            statusOrToast("Acceso multimedia ya autorizado")
        } else {
            runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                .onFailure { statusOrToast("No se pudo abrir el ajuste de acceso multimedia") }
        }
    }

    private fun infoPanel(title:String, message:String): TextView = TextView(this).apply {
        text="$title\n\n$message"; textSize=14f; setTextColor(Color.WHITE); setPadding(dp(12),dp(12),dp(12),dp(12))
        setBackgroundColor(themes[themeIndex].panel)
    }

    private fun requestMusic() {
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.READ_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED)
            ActivityCompat.requestPermissions(this,arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE),701)
        else scanMusic()
    }

    private fun scanMusic() {
        tracks.clear()
        try {
            val collection=MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val projection=arrayOf(MediaStore.Audio.Media._ID,MediaStore.Audio.Media.TITLE,MediaStore.Audio.Media.ARTIST)
            contentResolver.query(collection,projection,"${MediaStore.Audio.Media.IS_MUSIC} != 0",null,"${MediaStore.Audio.Media.TITLE} ASC")?.use { c ->
                val idCol=c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol=c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol=c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                while(c.moveToNext()) {
                    val id=c.getLong(idCol); val uri=Uri.withAppendedPath(collection,id.toString())
                    tracks.add(Track(c.getString(titleCol) ?: "Sin título",c.getString(artistCol) ?: "Artista desconocido",uri))
                }
            }
            status.text="${tracks.size} pistas encontradas"
            render()
        } catch(e:Exception) { statusOrToast("No se pudo leer la biblioteca: ${e.localizedMessage}") }
    }

    private fun pickAudioFiles() {
        val i=Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type="audio/*"; putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true) }
        startActivityForResult(i,702)
    }

    private fun playAt(index:Int) {
        if(index !in tracks.indices) { statusOrToast("No hay pista seleccionada"); return }
        try {
            player?.release()
            currentTrack=index
            player=MediaPlayer().apply {
                setDataSource(this@MainActivity,tracks[index].uri)
                setOnCompletionListener { playAt((currentTrack+1).coerceAtMost(tracks.lastIndex)) }
                prepare(); start()
            }
            status.text="Reproduciendo: ${tracks[index].title}"
            say("Reproduciendo ${tracks[index].title}")
        } catch(e:Exception) { statusOrToast("No se pudo reproducir: ${e.localizedMessage}") }
    }

    private fun togglePlayback() {
        val p=player
        if(p==null) { if(tracks.isNotEmpty()) playAt(0) else statusOrToast("Carga primero la biblioteca"); return }
        if(p.isPlaying) { p.pause(); status.text="Pausa" } else { p.start(); status.text="Reproduciendo" }
    }

    private fun chooseTheme() {
        AlertDialog.Builder(this).setTitle("Seleccionar apariencia")
            .setSingleChoiceItems(themes.map{it.name}.toTypedArray(),themeIndex) { d,n -> themeIndex=n; prefs.edit().putInt("theme",n).apply(); d.dismiss(); render() }
            .setNegativeButton("Cancelar",null).show()
    }

    private fun cycleTheme() { themeIndex=(themeIndex+1)%themes.size; prefs.edit().putInt("theme",themeIndex).apply(); render() }

    private fun chooseWallpaper() {
        val i=Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type="image/*" }
        startActivityForResult(i,601)
    }

    private fun applySavedWallpaper() {
        val value=prefs.getString("wallpaper_uri",null) ?: return
        try {
            val uri=Uri.parse(value)
            contentResolver.openInputStream(uri)?.use { stream ->
                val bitmap=android.graphics.BitmapFactory.decodeStream(stream)
                if(bitmap!=null) root.background=BitmapDrawable(resources,bitmap).also { it.alpha=65 }
            }
        } catch(_:Exception) { prefs.edit().remove("wallpaper_uri").apply() }
    }

    private fun maintenance() {
        val records = MaintenanceStore.load(this).toMutableList()
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8)) }
        val kmNow = EditText(this).apply {
            hint = "Kilometraje actual del vehículo"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(prefs.getString("vehicle_odometer", ""))
        }
        panel.addView(TextView(this).apply {
            text = "Registra revisiones y calcula avisos por fecha o kilometraje. El kilometraje debe introducirse manualmente mientras no haya una fuente OBD2 fiable."
            textSize = 12f; setTextColor(Color.LTGRAY)
        })
        panel.addView(kmNow)
        val list = ListView(this)
        fun refresh() {
            val currentKm = kmNow.text.toString().toLongOrNull()
            val labels = records.map { item ->
                val dueKm = item.dueKm?.let { if (currentKm != null) " · ${if (currentKm >= it) "VENCIDO" else "faltan ${it-currentKm} km"}" else " · próximo a ${it} km" } ?: ""
                val dueDate = item.dueDate?.let { " · fecha: $it" } ?: ""
                "${item.name}  |  última: ${item.lastDate.ifBlank { "sin fecha" }}${dueKm}${dueDate}"
            }
            list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels.ifEmpty { listOf("No hay revisiones registradas") })
        }
        refresh()
        panel.addView(list, LinearLayout.LayoutParams(-1, dp(220)))
        list.setOnItemClickListener { _, _, index, _ ->
            if (index in records.indices) {
                val item = records[index]
                AlertDialog.Builder(this).setTitle(item.name)
                    .setItems(arrayOf("Editar", "Eliminar")) { _, action ->
                        if (action == 0) editMaintenance(item) {
                            records[index] = it; MaintenanceStore.save(this, records); refresh()
                        } else {
                            AlertDialog.Builder(this).setMessage("¿Eliminar ${item.name}?")
                                .setPositiveButton("Eliminar") { _, _ ->
                                    records.removeAt(index); MaintenanceStore.save(this, records); refresh()
                                }.setNegativeButton("Cancelar", null).show()
                        }
                    }.setNegativeButton("Cerrar", null).show()
            }
        }
        AlertDialog.Builder(this).setTitle("Mantenimiento del vehículo").setView(panel)
            .setPositiveButton("Añadir revisión") { _, _ -> editMaintenance(null) {
                records.add(it); MaintenanceStore.save(this, records); maintenance()
            } }
            .setNeutralButton("Guardar km") { _, _ ->
                val value = kmNow.text.toString().toLongOrNull()
                if (value == null) Toast.makeText(this, "Introduce un kilometraje válido", Toast.LENGTH_LONG).show()
                else { prefs.edit().putString("vehicle_odometer", value.toString()).apply(); statusOrToast("Kilometraje guardado: $value km") }
            }
            .setNegativeButton("Cerrar", null).show()
    }

    private fun editMaintenance(existing: MaintenanceItem?, onSave: (MaintenanceItem) -> Unit) {
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(4)) }
        fun field(hintText: String, value: String = "", numeric: Boolean = false) = EditText(this).apply {
            hint = hintText; setText(value)
            if (numeric) inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        val name = field("Elemento: aceite, filtros, distribución, ITV…", existing?.name.orEmpty())
        val lastDate = field("Fecha de última revisión (dd/mm/aaaa)", existing?.lastDate.orEmpty())
        val lastKm = field("Kilometraje de última revisión", existing?.lastKm?.toString().orEmpty(), true)
        val dueDate = field("Próxima fecha (dd/mm/aaaa), opcional", existing?.dueDate.orEmpty())
        val dueKm = field("Próximo kilometraje, opcional", existing?.dueKm?.toString().orEmpty(), true)
        listOf(name, lastDate, lastKm, dueDate, dueKm).forEach { form.addView(it) }
        AlertDialog.Builder(this).setTitle(if (existing == null) "Añadir mantenimiento" else "Editar mantenimiento")
            .setView(form).setPositiveButton("Guardar") { _, _ ->
                val label = name.text.toString().trim()
                val kmLast = lastKm.text.toString().toLongOrNull()
                val kmDue = dueKm.text.toString().toLongOrNull()
                if (label.isBlank() || (lastKm.text.isNotBlank() && kmLast == null) || (dueKm.text.isNotBlank() && kmDue == null)) {
                    Toast.makeText(this, "Revisa el elemento y los kilometrajes", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                onSave(MaintenanceItem(
                    id = existing?.id ?: java.util.UUID.randomUUID().toString(),
                    name = label, lastDate = lastDate.text.toString().trim(),
                    lastKm = kmLast, dueDate = dueDate.text.toString().trim().ifBlank { null },
                    dueKm = kmDue
                ))
                statusOrToast("Mantenimiento guardado")
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun selectCanbusProfile() {
        val profiles = CanBusProfiles.all(this)
        val labels = profiles.map { p ->
            "${p.name} · ${p.make} ${p.model} ${p.year} · ${CanBusProfiles.protocols.firstOrNull { it.code == p.protocolCode }?.label ?: "Protocolo ${p.protocolCode}"}"
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Perfiles OBD2 / ELM327 guardados")
            .setItems(labels) { _, index ->
                CanBusProfiles.activate(this, profiles[index])
                statusOrToast("Perfil activo: ${profiles[index].name}. Reconecta el adaptador para aplicarlo.")
            }
            .setPositiveButton("Crear perfil") { _, _ -> canbusSettings() }
            .setNeutralButton("Exportar activo") { _, _ -> exportCanbusProfile() }
            .setNegativeButton("Cerrar", null).show()
    }

    private fun duplicateCanbusProfile() {
        val current = CanBusProfiles.load(this)
        val duplicate = current.copy(name = "${current.name} copia")
        CanBusProfiles.save(this, duplicate)
        statusOrToast("Perfil duplicado: ${duplicate.name}")
    }

    private fun exportCanbusProfile() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "${CanBusProfiles.load(this@MainActivity).name.replace(Regex("[^A-Za-z0-9_-]"), "_")}.canbus.json")
        }
        startActivityForResult(intent, 704)
    }

    private fun importCanbusProfile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "application/json"
        }
        startActivityForResult(intent, 705)
    }

    private fun canbusSettings() {
        val saved = CanBusProfiles.load(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
        }
        fun field(hintText: String, value: String = "", inputType: Int = android.text.InputType.TYPE_CLASS_TEXT): EditText {
            return EditText(this).apply { hint = hintText; setText(value); this.inputType = inputType; textSize = 15f }
        }
        val profileName = field("Nombre del perfil", saved.name)
        val makes = arrayOf("SEAT", "Volkswagen", "Audi", "Škoda", "Ford", "BMW", "Mercedes-Benz", "Opel", "Renault", "Peugeot / Citroën", "Toyota", "Hyundai / Kia", "Otras marcas")
        val makeSpinner = Spinner(this)
        makeSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, makes)
        makeSpinner.setSelection(makes.indexOf(saved.make).let { if (it >= 0) it else makes.lastIndex })
        val model = field("Modelo (ej. Altea XL)", saved.model)
        val year = field("Año", saved.year, android.text.InputType.TYPE_CLASS_NUMBER)
        val engine = field("Motor / código de motor", saved.engine)
        val protocolSpinner = Spinner(this)
        protocolSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, CanBusProfiles.protocols.map { "${it.label} — ${it.detail}" })
        protocolSpinner.setSelection(CanBusProfiles.protocols.indexOfFirst { it.code == saved.protocolCode }.coerceAtLeast(0))
        val header = field("Cabecera CAN TX opcional (11 o 29 bits, hexadecimal)", saved.txHeader)
        val filter = field("Filtro de respuesta RX opcional (hexadecimal)", saved.rxFilter)
        panel.addView(TextView(this).apply { text = "PERFIL DEL VEHÍCULO"; textSize = 13f; setTextColor(Color.LTGRAY) })
        panel.addView(profileName); panel.addView(makeSpinner); panel.addView(model); panel.addView(year); panel.addView(engine)
        panel.addView(TextView(this).apply { text = "PROTOCOLO DE COMUNICACIÓN"; textSize = 13f; setTextColor(Color.LTGRAY); setPadding(0, dp(12), 0, dp(4)) })
        panel.addView(protocolSpinner)
        panel.addView(TextView(this).apply { text = "AJUSTES AVANZADOS ELM327"; textSize = 13f; setTextColor(Color.LTGRAY); setPadding(0, dp(12), 0, dp(4)) })
        panel.addView(header); panel.addView(filter)
        panel.addView(TextView(this).apply {
            text = "La cabecera y el filtro son opcionales. Déjalos vacíos salvo que dispongas de documentación fiable para tu ECU. Esta configuración selecciona protocolos OBD-II/ELM327; no incorpora por sí sola decodificadores propietarios de puertas, climatización o módulos de confort."
            textSize = 12f; setTextColor(Color.LTGRAY); setPadding(0, dp(8), 0, dp(8))
        })
        val scroll = ScrollView(this).apply { addView(panel) }
        AlertDialog.Builder(this).setTitle("Configuración OBD2 / ELM327")
            .setView(scroll)
            .setPositiveButton("Guardar perfil") { _, _ ->
                val h = header.text.toString().trim().replace(" ", "").uppercase()
                val f = filter.text.toString().trim().replace(" ", "").uppercase()
                val selectedProtocol = CanBusProfiles.protocols[protocolSpinner.selectedItemPosition].code
                if (!CanBusProfiles.validHeaderFilter(selectedProtocol, h, f)) {
                    Toast.makeText(this, "Ajustes avanzados no válidos: usa cabecera de 3/8 dígitos y filtro de 2/6 dígitos según CAN estándar/extendido. En protocolos no CAN, déjalos vacíos.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val profile = CanBusProfile(
                    name = profileName.text.toString().ifBlank { "Perfil personalizado" },
                    make = makes[makeSpinner.selectedItemPosition],
                    model = model.text.toString(), year = year.text.toString(), engine = engine.text.toString(),
                    protocolCode = selectedProtocol,
                    txHeader = h, rxFilter = f
                )
                CanBusProfiles.save(this, profile)
                statusOrToast("Perfil OBD2 guardado: ${profile.name}. Reconecta el ELM327 para aplicar los cambios.")
            }
            .setNeutralButton("Restablecer") { _, _ ->
                CanBusProfiles.save(this, CanBusProfile())
                statusOrToast("Perfil genérico restablecido")
            }
            .setNegativeButton("Cerrar", null).show()
    }

    private fun diagnostic() {
        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null) {
            AlertDialog.Builder(this).setTitle("Diagnóstico OBD2")
                .setMessage("Esta radio no dispone de Bluetooth clásico accesible desde Android.")
                .setPositiveButton("Aceptar", null).show()
            return
        }
        if (Build.VERSION.SDK_INT >= 31 && ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 703)
            status.text = "Concede permiso Bluetooth y vuelve a abrir Diagnóstico OBD2"
            return
        }
        val paired = try { adapter.bondedDevices?.toList()?.sortedBy { it.name ?: it.address } ?: emptyList() }
        catch (_: SecurityException) { emptyList() }
        if (paired.isEmpty()) {
            AlertDialog.Builder(this).setTitle("Diagnóstico OBD2")
                .setMessage("No hay adaptadores Bluetooth emparejados. Empareja un ELM327 desde Ajustes Android y vuelve aquí. No se muestran datos simulados.")
                .setPositiveButton("Aceptar", null).show()
            return
        }
        val labels = paired.map { "${it.name ?: "Dispositivo Bluetooth"}\n${it.address}" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Seleccionar adaptador ELM327")
            .setItems(labels) { _, index -> connectObd2(paired[index]) }
            .setNeutralButton("Desconectar") { _, _ -> obd2Client?.disconnect(); status.text = "OBD2 desconectado" }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun connectObd2(device: BluetoothDevice) {
        obd2Client?.disconnect()
        status.text = "Conectando con ${device.name ?: device.address}…"
        obd2Client = Obd2Client(
            profile = CanBusProfiles.load(this),
            onStatus = { message -> runOnUiThread { status.text = message } },
            onData = { values -> runOnUiThread { status.text = values } }
        ).also { it.connect(device) }
    }

    private fun widgets() {
        page = 0
        render()
        configureDesktopWidgets()
    }

    private fun showApps() {
        val apps=packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
            .sortedBy{it.loadLabel(packageManager).toString().lowercase(Locale.getDefault())}
        val names=apps.map{it.loadLabel(packageManager).toString()}.toTypedArray()
        AlertDialog.Builder(this).setTitle("Aplicaciones instaladas").setItems(names){_,n->
            val a=apps[n].activityInfo
            try { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(a.packageName,a.name)) }
            catch(_:Exception){say("No se pudo abrir la aplicación")}
        }.setNegativeButton("Cerrar",null).show()
    }

    private fun openMaps() {
        val launch=packageManager.getLaunchIntentForPackage("com.google.android.apps.maps")
        if(launch!=null) startActivity(launch) else startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("geo:0,0?q=")))
    }
    private fun openDialer() { try{startActivity(Intent(Intent.ACTION_DIAL))}catch(_:Exception){say("No hay teléfono disponible")} }


    private fun ensureBundledVoskModel() {
        val voicePrefs = getSharedPreferences("carlauncher_voice", MODE_PRIVATE)
        val target = File(filesDir, "vosk-model-small-es-0.42")
        if (File(target, "conf/model.conf").exists()) {
            voicePrefs.edit().putString("model_path", target.absolutePath).apply()
            return
        }
        Thread {
            try {
                copyAssetDirectory("vosk-model-small-es-0.42", target)
                require(File(target, "conf/model.conf").exists() && File(target, "am/final.mdl").exists()) {
                    "El modelo Vosk incluido está incompleto"
                }
                voicePrefs.edit().putString("model_path", target.absolutePath).apply()
                runOnUiThread { statusOrToast("Modelo español Vosk instalado y listo para uso offline") }
            } catch (e: Exception) {
                runOnUiThread { statusOrToast("No se pudo instalar el modelo Vosk incluido: ${e.localizedMessage}") }
            }
        }.start()
    }

    private fun copyAssetDirectory(assetPath: String, destination: File) {
        val children = assets.list(assetPath) ?: emptyArray()
        if (children.isEmpty()) {
            destination.parentFile?.mkdirs()
            assets.open(assetPath).use { input ->
                destination.outputStream().use { output -> input.copyTo(output) }
            }
        } else {
            destination.mkdirs()
            children.forEach { child ->
                copyAssetDirectory("$assetPath/$child", File(destination, child))
            }
        }
    }

    private fun importVoskModel() {
        stopVoskWake()
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "application/zip" }
        startActivityForResult(intent, 706)
    }

    private fun extractVoskModel(uri: Uri) {
        try {
            val target = File(filesDir, "vosk-es-model")
            if (target.exists()) target.deleteRecursively()
            target.mkdirs()
            var entries = 0
            var totalBytes = 0L
            contentResolver.openInputStream(uri)!!.use { input -> ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val name = entry.name.replace('\\', '/')
                    require(!name.startsWith("/") && !name.split('/').contains("..")) { "Ruta no válida en ZIP" }
                    val out = File(target, name)
                    if (entry.isDirectory) out.mkdirs() else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { output ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val read = zip.read(buffer)
                                if (read < 0) break
                                totalBytes += read
                                require(totalBytes <= 300L * 1024L * 1024L) { "El modelo supera el límite de 300 MB" }
                                output.write(buffer, 0, read)
                            }
                        }
                        entries++
                    }
                    zip.closeEntry(); entry = zip.nextEntry
                }
            } }
            val modelRoot = if (File(target, "conf").exists()) target else target.listFiles()?.firstOrNull { it.isDirectory && File(it, "conf").exists() }
                ?: error("No se encuentra la carpeta conf del modelo Vosk")
            require(File(modelRoot, "am").exists() || File(modelRoot, "graph").exists()) { "El ZIP no parece un modelo Vosk válido" }
            getSharedPreferences("carlauncher_voice", MODE_PRIVATE).edit().putString("model_path", modelRoot.absolutePath).apply()
            statusOrToast("Modelo offline importado ($entries archivos)"); render()
        } catch (e: Exception) { statusOrToast("No se pudo importar el modelo: ${e.localizedMessage}") }
    }

    private fun startVoskWake() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 707); return
        }
        val model = getSharedPreferences("carlauncher_voice", MODE_PRIVATE).getString("model_path", null)
        if (model.isNullOrBlank() || !File(model, "conf").exists()) { statusOrToast("Primero importa un modelo Vosk español"); return }
        val intent = Intent(this, VoskWakeService::class.java).putExtra(VoskWakeService.EXTRA_WAKE, prefs.getString("wake_phrase", "Hola, coche"))
        try { if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent); statusOrToast("Iniciando escucha offline") }
        catch (e: Exception) { statusOrToast("Android ha bloqueado el micrófono: ${e.localizedMessage}") }
    }

    private fun stopVoskWake() { stopService(Intent(this, VoskWakeService::class.java)); statusOrToast("Escucha continua detenida") }

    private fun startVoice() {
        if(!SpeechRecognizer.isRecognitionAvailable(this)){say("El reconocimiento de voz no está disponible");return}
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            ActivityCompat.requestPermissions(this,arrayOf(Manifest.permission.RECORD_AUDIO),501);return
        }
        try {
            speech?.destroy(); speech=SpeechRecognizer.createSpeechRecognizer(this)
            speech?.setRecognitionListener(object:RecognitionListener{
                override fun onReadyForSpeech(p:Bundle?){status.text="Escuchando…"}
                override fun onBeginningOfSpeech(){status.text="Te escucho"}
                override fun onRmsChanged(r:Float){}; override fun onBufferReceived(b:ByteArray?){}
                override fun onEndOfSpeech(){status.text="Procesando…"}
                override fun onError(e:Int){status.text="No se ha entendido. Pulsa HABLAR para repetir."}
                override fun onResults(b:Bundle?){val s=b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull(); if(s!=null) handleCommand(s) else status.text="Sin resultado"}
                override fun onPartialResults(b:Bundle?){}; override fun onEvent(t:Int,b:Bundle?){}
            })
            val i=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply{
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE,"es-ES"); putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,3)
            }
            speech?.startListening(i)
        } catch(e:Exception){status.text="Error de voz: ${e.localizedMessage}"}
    }

    private fun handleCommand(raw:String) {
        val wake = prefs.getString("wake_phrase", "Hola, coche") ?: "Hola, coche"
        var c = raw.lowercase(Locale("es", "ES")).replace(wake.lowercase(Locale("es", "ES")), "").trim()
        for (line in prefs.getString("voice_custom_commands", "").orEmpty().lines()) {
            val parts = line.split("=", limit = 2)
            if (parts.size == 2 && parts[0].trim().isNotEmpty() && c.contains(parts[0].trim().lowercase(Locale("es", "ES")))) {
                c = parts[1].trim().lowercase(Locale("es", "ES")); break
            }
        }
        when {
             "inicio" in c || "principal" in c -> {page=0;render();say("Inicio")}
            "asistente" in c || "hablar" in c -> {page=4;render();startVoice()}
            "configuración" in c || "configuracion" in c || "ajustes" in c -> {page=5;render()}
            "configurar canbus" in c -> canbusSettings()
            "música" in c || "musica" in c || "spotify" in c -> {page=2;render();say("Abriendo música")}
            "naveg" in c || "mapa" in c -> {openMaps();say("Abriendo navegación")}
            "teléfono" in c || "telefono" in c || "llamar" in c -> openDialer()
            "aplicaciones" in c || "apps" in c -> showApps()
            "piezas" in c || "tema motor" in c || "motor" in c && "tema" in c -> applyTheme(2)
            "diagnóstico" in c || "diagnostico" in c -> diagnostic()
            "mantenimiento" in c || "revisión" in c || "revision" in c -> maintenance()
            "espacio" in c || "espacial" in c -> applyTheme(1)
            "automoción" in c || "automocion" in c -> applyTheme(3)
            "femenino" in c -> applyTheme(4)
            "cartoon" in c || "simpson" in c -> applyTheme(0)
            "personalizado" in c -> applyTheme(5)
            "cambia tema" in c || "cambiar tema" in c -> cycleTheme()
            "pausa" in c -> togglePlayback()
            "siguiente" in c -> playAt((currentTrack+1).coerceAtMost(tracks.lastIndex))
            "anterior" in c -> playAt((currentTrack-1).coerceAtLeast(0))
            else -> say("No reconozco el comando. Prueba música, navegación, aplicaciones, mantenimiento o diagnóstico.")
        }
    }

    private fun applyTheme(n:Int){themeIndex=n.coerceIn(0,themes.lastIndex);prefs.edit().putInt("theme",themeIndex).apply();render();say("Tema ${themes[themeIndex].name} activado")}
    private fun say(text:String){
        status.text = text
        val spoken = when (prefs.getString("voice_style", "Neutra")) {
            "Cercana" -> "De acuerdo. $text"
            "Seria" -> text
            "Deportiva" -> "En marcha. $text"
            "Divertida" -> "¡Vamos allá! $text"
            else -> text
        }
        tts?.speak(spoken,TextToSpeech.QUEUE_FLUSH,null,"cl-${System.currentTimeMillis()}")
    }
    private fun statusOrToast(text:String){if(::status.isInitialized)status.text=text else Toast.makeText(this,text,Toast.LENGTH_LONG).show()}
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()

    @Deprecated("Compatibility callback")
    override fun onActivityResult(req:Int,res:Int,data:Intent?){
        super.onActivityResult(req,res,data)
        if(res!=RESULT_OK || data==null)return
        if(req==601 && data.data!=null){
            val uri=data.data!!
            try{contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)}catch(_:Exception){}
            prefs.edit().putString("wallpaper_uri",uri.toString()).apply();render()
        } else if (req == 704 && data.data != null) {
            try {
                val profile = CanBusProfiles.load(this)
                contentResolver.openOutputStream(data.data!!)?.use { it.write(CanBusProfiles.toJson(profile).toByteArray(Charsets.UTF_8)) }
                statusOrToast("Perfil OBD2 exportado")
            } catch (e: Exception) { statusOrToast("No se pudo exportar: ${e.localizedMessage}") }
        } else if (req == 705 && data.data != null) {
            try {
                val raw = contentResolver.openInputStream(data.data!!)?.bufferedReader()?.use { it.readText() } ?: error("Archivo vacío")
                val profile = CanBusProfiles.fromJson(raw)
                CanBusProfiles.save(this, profile)
                statusOrToast("Perfil importado y activado: ${profile.name}")
            } catch (e: Exception) { statusOrToast("No se pudo importar el perfil: ${e.localizedMessage}") }
        } else if (req == 706 && data.data != null) {
            extractVoskModel(data.data!!)
        } else if (req == 708 && data.data != null) {
            importMbTiles(data.data!!)
        } else if (req == 709 && data.data != null) {
            importRoadAlerts(data.data!!)
        } else if(req==702){
            val picked=mutableListOf<Uri>()
            data.data?.let{picked.add(it)}
            data.clipData?.let{clip->for(i in 0 until clip.itemCount)picked.add(clip.getItemAt(i).uri)}
            picked.forEach{uri->
                try{contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)}catch(_:Exception){}
                tracks.add(Track(uri.lastPathSegment?.substringAfterLast('/') ?: "Audio USB","Archivo seleccionado",uri))
            }
            page=1;render()
        }
    }

    override fun onRequestPermissionsResult(req:Int,perms:Array<out String>,results:IntArray){
        super.onRequestPermissionsResult(req,perms,results)
        if(req==501 && results.firstOrNull()==PackageManager.PERMISSION_GRANTED)startVoice()
        if(req==707 && results.firstOrNull()==PackageManager.PERMISSION_GRANTED)startVoskWake()
        if(req==701 && results.firstOrNull()==PackageManager.PERMISSION_GRANTED)scanMusic()
        if(req==703 && results.firstOrNull()==PackageManager.PERMISSION_GRANTED)diagnostic()
        if(req==710 && results.any { it==PackageManager.PERMISSION_GRANTED })startMapGps()
    }

    override fun onDestroy(){
        runCatching { unregisterReceiver(voiceReceiver) }
        runCatching { unregisterReceiver(radioCanBusMonitor) }
        runCatching { unregisterReceiver(hiworldMonitor) }
        stopMapGps()
        speech?.destroy(); player?.release(); player=null; obd2Client?.disconnect(); obd2Client=null
        tts?.stop();tts?.shutdown()
        super.onDestroy()
    }
}
