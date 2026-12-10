package com.carlauncherpro

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.os.Build
import android.app.AlertDialog
import android.content.Intent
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
    private var obd2Client: Obd2Client? = null
    private lateinit var root: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var status: TextView
    private lateinit var header: TextView
    private val prefs by lazy { getSharedPreferences("carlauncher", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        themeIndex = prefs.getInt("theme",0).coerceIn(0,themes.lastIndex)
        page = prefs.getInt("page",0).coerceIn(0,2)
        tts = TextToSpeech(this,this)
        render()
    }

    override fun onInit(code: Int) {
        if (code == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("es","ES"))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED)
                statusOrToast("El motor de voz no tiene español instalado")
        }
    }

    private fun render() {
        val th=themes[themeIndex]
        root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(14),dp(10),dp(14),dp(10)); setBackgroundColor(th.bg) }
        applySavedWallpaper()
        header=TextView(this).apply { text="CARLAUNCHER PRO  •  ${th.name}"; textSize=18f; setTextColor(Color.WHITE); setPadding(dp(4),dp(6),dp(4),dp(12)) }
        root.addView(header)
        val top=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL; orientation=LinearLayout.HORIZONTAL }
        val clock=TextView(this).apply { text=java.text.SimpleDateFormat("HH:mm",Locale.getDefault()).format(java.util.Date()); textSize=34f; setTextColor(Color.WHITE); gravity=Gravity.CENTER; layoutParams=LinearLayout.LayoutParams(0,dp(62),1f) }
        top.addView(clock)
        val date=TextView(this).apply { text=java.text.SimpleDateFormat("EEE, d MMM",Locale("es","ES")).format(java.util.Date()); textSize=14f; setTextColor(Color.LTGRAY); gravity=Gravity.CENTER; layoutParams=LinearLayout.LayoutParams(0,dp(62),1f) }
        top.addView(date); root.addView(top)
        status=TextView(this).apply { text="Listo · Android ${android.os.Build.VERSION.RELEASE}"; textSize=12f; setTextColor(Color.LTGRAY); gravity=Gravity.CENTER; setPadding(0,dp(4),0,dp(8)) }
        root.addView(status)
        val scroll=ScrollView(this); body=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        scroll.addView(body); root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        when(page) { 0 -> home(); 1 -> musicPage(); 2 -> toolsPage() }
        val nav=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER }
        listOf("Inicio","Música","Vehículo").forEachIndexed { i,label ->
            val b=Button(this).apply { text=label; setOnClickListener { page=i; prefs.edit().putInt("page",i).apply(); render() } }
            nav.addView(b,LinearLayout.LayoutParams(0,dp(52),1f))
        }
        root.addView(nav)
        val mic=Button(this).apply { text="🎙  HABLAR"; textSize=16f; setTextColor(Color.WHITE); setBackgroundColor(th.accent); setOnClickListener { startVoice() } }
        root.addView(mic,LinearLayout.LayoutParams(-1,dp(58)))
        setContentView(root)
    }

    private fun home() {
        val actions=listOf(
            "Navegación" to { openMaps() }, "Teléfono" to { openDialer() },
            "Música" to { page=1; render() }, "Aplicaciones" to { showApps() },
            "Diagnóstico OBD2" to { diagnostic() }, "Configurar CANBUS" to { canbusSettings() }, "Perfiles CANBUS" to { selectCanbusProfile() }, "Mantenimiento" to { maintenance() },
            "Temas" to { chooseTheme() }, "Fotos / fondo" to { chooseWallpaper() },
            "Widgets" to { widgets() }, "Ajustes Android" to { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        )
        val grid=GridLayout(this).apply { columnCount=2 }
        actions.forEach { (label,fn) ->
            val b=Button(this).apply { text=label; textSize=14f; setOnClickListener { fn() } }
            val lp=GridLayout.LayoutParams().apply { width=0; height=dp(68); columnSpec=GridLayout.spec(GridLayout.UNDEFINED,1f); setMargins(dp(3),dp(3),dp(3),dp(3)) }
            grid.addView(b,lp)
        }
        body.addView(grid)
        val pageRow=LinearLayout(this).apply { gravity=Gravity.CENTER }
        (0..2).forEach { n -> pageRow.addView(Button(this).apply { text="Escritorio ${n+1}"; setOnClickListener { prefs.edit().putInt("desktop",n).apply(); status.text="Escritorio ${n+1} seleccionado" } }) }
        body.addView(pageRow)
        body.addView(infoPanel("ESTADO DEL VEHÍCULO","OBD2: sin adaptador conectado\nGPS: disponible según permisos y receptor\nBluetooth: audio gestionado por Android\nCANBUS: requiere interfaz y protocolo compatibles"))
    }

    private fun musicPage() {
        body.addView(infoPanel("BIBLIOTECA MUSICAL","Reproduce archivos de audio accesibles en el dispositivo o seleccionados desde USB. El audio Bluetooth se controla mediante la aplicación o sesión multimedia del teléfono/radio."))
        val row=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        row.addView(Button(this).apply { text="Buscar música"; setOnClickListener { requestMusic() } },LinearLayout.LayoutParams(0,dp(52),1f))
        row.addView(Button(this).apply { text="Abrir USB"; setOnClickListener { pickAudioFiles() } },LinearLayout.LayoutParams(0,dp(52),1f))
        body.addView(row)
        body.addView(Button(this).apply { text="Escanear biblioteca interna"; setOnClickListener { scanMusic() } },LinearLayout.LayoutParams(-1,dp(50)))
        val controls=LinearLayout(this).apply { gravity=Gravity.CENTER }
        controls.addView(Button(this).apply { text="Anterior"; setOnClickListener { playAt((currentTrack-1).coerceAtLeast(0)) } })
        controls.addView(Button(this).apply { text="▶ / ❚❚"; setOnClickListener { togglePlayback() } })
        controls.addView(Button(this).apply { text="Siguiente"; setOnClickListener { playAt((currentTrack+1).coerceAtMost(tracks.lastIndex)) } })
        body.addView(controls)
        tracks.forEachIndexed { i,t ->
            val b=Button(this).apply { text="${t.title}\n${t.artist}"; textSize=12f; setOnClickListener { playAt(i) } }
            body.addView(b,LinearLayout.LayoutParams(-1,dp(56)))
        }
        if(tracks.isEmpty()) body.addView(infoPanel("SIN CANCIONES CARGADAS","Pulsa «Escanear biblioteca interna» o «Abrir USB» para seleccionar archivos."))
    }

    private fun toolsPage() {
        val activeCan = CanBusProfiles.load(this)
        val activeProtocol = CanBusProfiles.protocols.firstOrNull { it.code == activeCan.protocolCode }?.label ?: "Protocolo ${activeCan.protocolCode}"
        body.addView(infoPanel("VEHÍCULO","Perfil CANBUS: ${activeCan.name}\nVehículo: ${activeCan.make} ${activeCan.model} ${activeCan.year}\nProtocolo: $activeProtocol\n\nNo se muestran valores ficticios. Las lecturas aparecen únicamente con una conexión OBD2 válida."))
        body.addView(Button(this).apply { text="Diagnóstico OBD2"; setOnClickListener { diagnostic() } })
        body.addView(Button(this).apply { text="Configurar CANBUS"; setOnClickListener { canbusSettings() } })
        body.addView(Button(this).apply { text="Seleccionar perfil de vehículo"; setOnClickListener { selectCanbusProfile() } })
        body.addView(Button(this).apply { text="Importar perfil CANBUS"; setOnClickListener { importCanbusProfile() } })
        body.addView(Button(this).apply { text="Exportar perfil CANBUS"; setOnClickListener { exportCanbusProfile() } })
        body.addView(Button(this).apply { text="Duplicar perfil CANBUS activo"; setOnClickListener { duplicateCanbusProfile() } })
        body.addView(Button(this).apply { text="Mantenimiento y revisiones"; setOnClickListener { maintenance() } })
        body.addView(Button(this).apply { text="Abrir navegación"; setOnClickListener { openMaps() } })
        body.addView(Button(this).apply { text="Aplicaciones instaladas"; setOnClickListener { showApps() } })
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
        AlertDialog.Builder(this).setTitle("Perfiles CANBUS guardados")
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
        AlertDialog.Builder(this).setTitle("Configuración CANBUS / OBD-II")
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
                statusOrToast("Perfil CANBUS guardado: ${profile.name}. Reconecta el adaptador para aplicar los cambios.")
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
        val c=raw.lowercase(Locale("es","ES"))
        when {
            "inicio" in c || "principal" in c -> {page=0;render();say("Inicio")}
            "música" in c || "musica" in c || "spotify" in c -> {page=1;render();say("Abriendo música")}
            "naveg" in c || "mapa" in c -> {openMaps();say("Abriendo navegación")}
            "teléfono" in c || "telefono" in c || "llamar" in c -> openDialer()
            "aplicaciones" in c || "apps" in c -> showApps()
            "piezas" in c -> applyTheme(2)
            "diagnóstico" in c || "diagnostico" in c || "motor" in c -> diagnostic()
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
    private fun say(text:String){status.text=text;tts?.speak(text,TextToSpeech.QUEUE_FLUSH,null,"cl-${System.currentTimeMillis()}")}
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
                statusOrToast("Perfil CANBUS exportado")
            } catch (e: Exception) { statusOrToast("No se pudo exportar: ${e.localizedMessage}") }
        } else if (req == 705 && data.data != null) {
            try {
                val raw = contentResolver.openInputStream(data.data!!)?.bufferedReader()?.use { it.readText() } ?: error("Archivo vacío")
                val profile = CanBusProfiles.fromJson(raw)
                CanBusProfiles.save(this, profile)
                statusOrToast("Perfil importado y activado: ${profile.name}")
            } catch (e: Exception) { statusOrToast("No se pudo importar el perfil: ${e.localizedMessage}") }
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
        if(req==701 && results.firstOrNull()==PackageManager.PERMISSION_GRANTED)scanMusic()
        if(req==703 && results.firstOrNull()==PackageManager.PERMISSION_GRANTED)diagnostic()
    }

    override fun onDestroy(){
        speech?.destroy(); player?.release(); player=null; obd2Client?.disconnect(); obd2Client=null
        tts?.stop();tts?.shutdown()
        super.onDestroy()
    }
}
