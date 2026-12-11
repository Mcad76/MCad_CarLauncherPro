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
    private lateinit var root: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var status: TextView
    private lateinit var header: TextView
    private val prefs by lazy { getSharedPreferences("carlauncher", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        themeIndex = prefs.getInt("theme",0).coerceIn(0,themes.lastIndex)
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
        render()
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
            text = "CARLAUNCHER  PRO"; textSize = 17f; letterSpacing = .12f
            setTextColor(Color.WHITE); setTypeface(null, android.graphics.Typeface.BOLD)
        })
        brand.addView(TextView(this).apply {
            text = "SMART DRIVE INTERFACE"; textSize = 9f; letterSpacing = .18f
            setTextColor(Color.rgb(112, 166, 207))
        })
        top.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(TextView(this).apply {
            text = java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date())
            textSize = 25f; setTextColor(Color.WHITE); setTypeface(null, android.graphics.Typeface.BOLD)
        })
        root.addView(top)
        status = TextView(this).apply {
            text = "CARLAUNCHER PRO  ·  ANDROID ${Build.VERSION.RELEASE}  ·  ${themes[themeIndex].name.uppercase(Locale("es", "ES"))}"
            textSize = 10f; letterSpacing = .08f; setTextColor(Color.rgb(129, 151, 174))
            setPadding(0, dp(7), 0, dp(10))
        }
        root.addView(status)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0,0,0,dp(8)) }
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
                setTextColor(if (selected) themes[themeIndex].accent else Color.rgb(139, 158, 180))
                setPadding(dp(2), dp(6), dp(2), dp(6))
                setOnClickListener { page = i; prefs.edit().putInt("page", i).apply(); render() }
            }, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
        root.addView(nav)
        setContentView(root)
    }

    private fun section(title: String, subtitle: String? = null) {
        body.addView(TextView(this).apply {
            text = title.uppercase(Locale("es","ES")); textSize = 11f; letterSpacing = .13f
            setTextColor(Color.rgb(80, 190, 255)); setPadding(dp(2), dp(15), 0, dp(5))
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        if (subtitle != null) body.addView(TextView(this).apply {
            text = subtitle; textSize = 12f; setTextColor(Color.rgb(144, 163, 184))
            setPadding(dp(2), 0, 0, dp(8))
        })
    }

    private fun card(title: String, detail: String, accent: Int = Color.rgb(48, 166, 232)): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(themes[themeIndex].panel); cornerRadius = dp(15).toFloat()
                setStroke(dp(1), themes[themeIndex].accent)
            }
        }
        box.addView(TextView(this).apply {
            text = title; textSize = 14f; setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        box.addView(TextView(this).apply {
            text = detail; textSize = 11f; setTextColor(Color.rgb(154, 174, 195))
            setPadding(0, dp(5), 0, 0)
        })
        return box
    }

    private fun tile(label: String, detail: String, icon: String, action: () -> Unit) {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(8), dp(12), dp(8), dp(12))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(themes[themeIndex].panel); cornerRadius = dp(14).toFloat()
                setStroke(dp(1), themes[themeIndex].accent)
            }
            setOnClickListener { action() }
        }
        item.addView(TextView(this).apply {
            text = icon; textSize = 25f; gravity = Gravity.CENTER
            setTextColor(themes[themeIndex].accent)
        })
        item.addView(TextView(this).apply {
            text = label; textSize = 12f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); setTypeface(null, android.graphics.Typeface.BOLD)
        })
        item.addView(TextView(this).apply {
            text = detail; textSize = 9f; gravity = Gravity.CENTER
            setTextColor(Color.rgb(139, 158, 180))
        })
        val lp = GridLayout.LayoutParams().apply {
            width = 0; height = dp(104); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            setMargins(dp(4), dp(4), dp(4), dp(4))
        }
        tileGrid.addView(item, lp)
    }

    private lateinit var tileGrid: GridLayout

    private fun home() {
        val th = themes[themeIndex]
        section("Panel de conducción", "${themes[themeIndex].name} · acceso rápido a los sistemas principales")
        val signature = when (themeIndex) {
            0 -> "✦  COMIC DRIVE  ·  COLORES POP  ·  ESTILO CARTOON ORIGINAL"
            1 -> "✧  DEEP SPACE  ·  CONSTELACIONES  ·  ÓRBITAS"
            2 -> "⚙  ENGINE LAB  ·  METAL  ·  MECÁNICA"
            3 -> "◆  MOTORSPORT  ·  CARBONO  ·  ALTO CONTRASTE"
            4 -> "♡  SOFT DRIVE  ·  TONOS ROSA  ·  LÍNEAS SUAVES"
            else -> "▧  TU ESPACIO  ·  FONDO FOTOGRÁFICO  ·  COLORES EDITABLES"
        }
        body.addView(TextView(this).apply { text = signature; textSize = 9f; letterSpacing = .08f; setTextColor(th.accent); setPadding(dp(4), dp(3), 0, dp(8)) })
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(17), dp(16), dp(17))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(th.accent, th.panel)
            ).apply { cornerRadius = dp(20).toFloat() }
        }
        val speed = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        speed.addView(TextView(this).apply {
            text = "—"; textSize = 46f; setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        speed.addView(TextView(this).apply {
            text = "km/h  ·  GPS NO CONECTADO"; textSize = 9f
            setTextColor(Color.rgb(150, 203, 231))
        })
        hero.addView(speed, LinearLayout.LayoutParams(0, -2, 1f))
        val divider = View(this).apply { setBackgroundColor(Color.rgb(61, 110, 145)) }
        hero.addView(divider, LinearLayout.LayoutParams(dp(1), dp(58)))
        hero.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(15), 0, 0, 0)
            addView(TextView(this@MainActivity).apply {
                text = "VEHÍCULO"; textSize = 9f; setTextColor(Color.rgb(150,203,231))
            })
            addView(TextView(this@MainActivity).apply {
                text = "SEAT Altea XL"; textSize = 15f; setTextColor(Color.WHITE)
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            addView(TextView(this@MainActivity).apply {
                text = "OBD2 pendiente de conexión"; textSize = 10f
                setTextColor(Color.rgb(186,197,210))
            })
        })
        body.addView(hero)
        section("Tus funciones")
        tileGrid = GridLayout(this).apply { columnCount = 3 }
        tile("Navegación", "Mapas y rutas", "➤") { page=1; render() }
        tile("Música", "Biblioteca y USB", "♫") { page=2; render() }
        tile("Asistente", "Control por voz", "◉") { page=4; render() }
        tile("Vehículo", "OBD2 y CANBUS", "◈") { page=3; render() }
        tile("Mantenimiento", "Revisiones y km", "▤") { maintenance() }
        tile("Aplicaciones", "Abrir apps", "▦") { showApps() }
        body.addView(tileGrid)
        section("Estado de sistemas")
        body.addView(card("Diagnóstico del vehículo",
            "CANBUS radio: ${radioCanBusSnapshot.connected?.let { if (it) "enlace activo" else "sin enlace" } ?: "esperando estado"}\nOBD2 externo: ${if (obd2Client == null) "sin adaptador" else "conectado"}\nNo se muestran valores simulados."))
        body.addView(card("Multimedia",
            if (currentTrack in tracks.indices) "En reproducción: ${tracks[currentTrack].title}" else "Sin reproducción activa · Biblioteca local disponible"))
        body.addView(card("Personalización", "Tema: ${themes[themeIndex].name} · Fondo y apariencia configurables"))
    }

    private fun navigationPage() {
        section("Navegación", "Elige tu aplicación de mapas. La ruta se calcula en el proveedor seleccionado.")
        body.addView(card("Google Maps", "Navegación conectada, tráfico y búsqueda de destinos."))
        body.addView(Button(this).apply { text="ABRIR GOOGLE MAPS"; setOnClickListener { openMaps() } })
        body.addView(card("Waze", "Avisos colaborativos y navegación si está instalada."))
        body.addView(Button(this).apply {
            text="ABRIR WAZE"
            setOnClickListener {
                val launch = packageManager.getLaunchIntentForPackage("com.waze")
                if (launch != null) startActivity(launch) else statusOrToast("Waze no está instalado")
            }
        })
        body.addView(card("Mapas sin conexión", "La interfaz reserva este espacio para un motor offline. No se mostrarán mapas ni rutas ficticias mientras no esté integrado el proveedor de cartografía."))
    }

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
        body.addView(card("Fuentes externas", "Spotify, radio y audio Bluetooth se abren y controlan mediante sus aplicaciones o sesiones multimedia compatibles."))
    }

    private fun toolsPage() {
        val active = CanBusProfiles.load(this)
        val protocol = CanBusProfiles.protocols.firstOrNull { it.code == active.protocolCode }?.label ?: "Protocolo ${active.protocolCode}"
        section("Centro del vehículo", "Diagnóstico y mantenimiento")
        body.addView(card("PERFIL OBD2 / ELM327 ACTIVO", "${active.name}\\n${active.make} ${active.model} ${active.year}\\n$protocol"))
        body.addView(card("OBD2 EXTERNO · ELM327", if (obd2Client == null) "Sin conexión. Empareja un adaptador ELM327 Bluetooth para consultar parámetros reales." else "Conexión OBD2 iniciada. Los valores se muestran al recibirse."))
        body.addView(Button(this).apply { text="CONECTAR / DIAGNOSTICAR OBD2"; setOnClickListener { diagnostic() } })
        section("CANBUS integrado de la radio", "Perfil leído de la configuración facilitada y propiedades visibles del firmware")
        body.addView(card("CAN PRO V9.0.6 · XY-AUTO", (radioInfo ?: RadioCanBusDetector.detect(this)).summary() + "\n\n" + radioCanBusSnapshot.describe()))
        body.addView(Button(this).apply { text="VOLVER A DETECTAR CANBUS"; setOnClickListener { radioInfo = RadioCanBusDetector.detect(this@MainActivity); detectRadioCanBus() } })
        body.addView(Button(this).apply { text="ABRIR CONFIGURACIÓN CANBUS DE FÁBRICA"; setOnClickListener { openFactoryCanBusSettings() } })
        body.addView(Button(this).apply { text="ACTIVAR MONITOR DE TRAMAS CANBUS"; setOnClickListener { setCanBusTrace(true) } })
        body.addView(Button(this).apply { text="DETENER MONITOR DE TRAMAS"; setOnClickListener { setCanBusTrace(false) } })
        body.addView(Button(this).apply { text="CONFIGURAR PERFIL OBD2 / ELM327"; setOnClickListener { canbusSettings() } })
        body.addView(Button(this).apply { text="PERFILES OBD2 / ELM327"; setOnClickListener { selectCanbusProfile() } })
        body.addView(Button(this).apply { text="IMPORTAR PERFIL"; setOnClickListener { importCanbusProfile() } })
        body.addView(Button(this).apply { text="EXPORTAR PERFIL"; setOnClickListener { exportCanbusProfile() } })
        body.addView(Button(this).apply { text="MANTENIMIENTO Y REVISIONES"; setOnClickListener { maintenance() } })
        body.addView(card("Compatibilidad", "Los perfiles ELM327 configuran únicamente OBD-II externo. El CANBUS integrado se consulta por la interfaz XY-AUTO de fábrica y sus broadcasts, si el firmware los permite."))
    }

    private fun assistantPage() {
        section("Asistente de voz", "Control manos libres · Español")
        val orb = LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER
            setPadding(dp(16), dp(25), dp(16), dp(25))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(14,68,103), Color.rgb(25,34,72))
            ).apply { cornerRadius=dp(22).toFloat() }
        }
        orb.addView(TextView(this).apply {
            text="◉"; textSize=64f; gravity=Gravity.CENTER; setTextColor(Color.rgb(82,202,255))
        })
        orb.addView(TextView(this).apply {
            text="HOLA, COCHE"; textSize=18f; gravity=Gravity.CENTER
            setTextColor(Color.WHITE); setTypeface(null, android.graphics.Typeface.BOLD)
        })
        orb.addView(TextView(this).apply {
            text="Pulsa para hablar"; textSize=12f; gravity=Gravity.CENTER
            setTextColor(Color.rgb(171,201,222))
        })
        orb.setOnClickListener { startVoice() }
        body.addView(orb)
        body.addView(Button(this).apply {
            text="🎙  HABLAR AHORA"; setOnClickListener { startVoice() }
        })
        val modelPath = getSharedPreferences("carlauncher_voice", MODE_PRIVATE).getString("model_path", null)
        body.addView(card("Reconocimiento offline propio", if (modelPath != null && File(modelPath, "conf").exists()) "Modelo español instalado. Activación por frase disponible." else "Sin modelo acústico instalado. Importa un modelo Vosk español para activar escucha offline."))
        body.addView(Button(this).apply { text="IMPORTAR MODELO ESPAÑOL OFFLINE"; setOnClickListener { importVoskModel() } })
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
        panel.addView(TextView(this).apply { text = "NOMBRE"; setTextColor(Color.LTGRAY) }); panel.addView(assistantName)
        panel.addView(TextView(this).apply { text = "FRASE DE ACTIVACIÓN"; setTextColor(Color.LTGRAY) }); panel.addView(wake)
        panel.addView(TextView(this).apply { text = "VOZ ESPAÑOLA DISPONIBLE EN EL MOTOR TTS"; setTextColor(Color.LTGRAY) }); panel.addView(gender)
        panel.addView(TextView(this).apply { text = "PERSONALIDAD"; setTextColor(Color.LTGRAY) }); panel.addView(style)
        panel.addView(TextView(this).apply { text = "COMANDOS PERSONALIZADOS"; setTextColor(Color.LTGRAY) }); panel.addView(commands)
        AlertDialog.Builder(this).setTitle("Configurar asistente propio").setView(ScrollView(this).apply { addView(panel) })
            .setPositiveButton("Guardar") { _, _ ->
                prefs.edit().putString("assistant_name", assistantName.text.toString().ifBlank { "Coche" })
                    .putString("wake_phrase", wake.text.toString().ifBlank { "Hola, coche" })
                    .putString("voice_gender", gender.selectedItem.toString())
                    .putString("voice_style", style.selectedItem.toString())
                    .putString("voice_custom_commands", commands.text.toString()).apply()
                applyPreferredTtsVoice(); render()
            }.setNeutralButton("Probar voz") { _, _ -> say("Hola, soy ${assistantName.text}. Estoy preparada.") }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun applyPreferredTtsVoice() {
        val engine = tts ?: return
        val wanted = prefs.getString("voice_gender", "Automática") ?: "Automática"
        val voices = engine.voices?.filter { it.locale.language == "es" } ?: emptyList()
        val selected = when (wanted) {
            "Femenina" -> voices.firstOrNull { it.name.contains("female", true) || it.name.contains("woman", true) }
            "Masculina" -> voices.firstOrNull { it.name.contains("male", true) || it.name.contains("man", true) }
            else -> null
        }
        if (selected != null) engine.voice = selected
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
        AlertDialog.Builder(this).setTitle("Widgets")
            .setItems(arrayOf("Reloj y fecha","Accesos rápidos","Estado de vehículo","Velocidad GPS (requiere permiso y fuente GPS)")) { _,n ->
                say(when(n){0->"El reloj y la fecha están en el escritorio";1->"Los accesos rápidos están disponibles";2->"No hay adaptador OBD2 conectado";else->"La velocidad GPS no está activa en esta versión"})
            }.setNegativeButton("Cerrar",null).show()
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
    }

    override fun onDestroy(){
        runCatching { unregisterReceiver(voiceReceiver) }
        runCatching { unregisterReceiver(radioCanBusMonitor) }
        speech?.destroy(); player?.release(); player=null; obd2Client?.disconnect(); obd2Client=null
        tts?.stop();tts?.shutdown()
        super.onDestroy()
    }
}
