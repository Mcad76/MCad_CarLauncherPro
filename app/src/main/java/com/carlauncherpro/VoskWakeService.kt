package com.carlauncherpro

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.util.Locale
import java.text.Normalizer
import java.util.concurrent.atomic.AtomicBoolean

/** Escucha offline Vosk. Requiere importar antes un modelo español Vosk compatible. */
class VoskWakeService : Service() {
    private var recorder: AudioRecord? = null
    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private val running = AtomicBoolean(false)
    private var worker: Thread? = null
    private var wakePhrase = "hola coche"
    private var armed = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        wakePhrase = normalizeSpeech(intent?.getStringExtra(EXTRA_WAKE) ?: getSharedPreferences("carlauncher", MODE_PRIVATE).getString("wake_phrase", "Hola, coche") ?: "Hola, coche")
        val modelPath = getSharedPreferences("carlauncher_voice", MODE_PRIVATE).getString("model_path", null)
        if (modelPath.isNullOrBlank() || !File(modelPath, "conf").exists()) {
            sendStatus("Falta el modelo Vosk español. Impórtalo desde Ajustes de voz.")
            stopSelf(); return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification("Asistente offline activo · $wakePhrase"))
        if (running.compareAndSet(false, true)) worker = Thread { listen(modelPath) }.also { it.start() }
        return START_STICKY
    }

    private fun listen(path: String) {
        try {
            model = Model(path)
            recognizer = Recognizer(model!!, 16000.0f)
            val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) throw IllegalStateException("El micrófono no admite captura PCM a 16 kHz")
            recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 4096))
            if (recorder?.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("No se pudo abrir el micrófono")
            recorder?.startRecording()
            sendStatus("Escuchando frase de activación: $wakePhrase")
            val buffer = ByteArray(4096)
            while (running.get()) {
                val count = recorder?.read(buffer, 0, buffer.size) ?: -1
                if (count > 0 && recognizer?.acceptWaveForm(buffer, count) == true) {
                    val text = normalizeSpeech(JSONObject(recognizer?.result ?: "{}").optString("text"))
                    consume(text)
                }
            }
        } catch (e: Exception) {
            sendStatus("Asistente offline detenido: ${e.localizedMessage ?: "error de audio/modelo"}")
        } finally {
            running.set(false)
            runCatching { recorder?.stop() }; recorder?.release(); recorder = null
            recognizer?.close(); recognizer = null; model?.close(); model = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun normalizeSpeech(value: String): String {
        val plain = Normalizer.normalize(value.lowercase(Locale("es", "ES")), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return plain.replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
    }

    @Synchronized private fun consume(text: String) {
        if (text.isBlank()) return
        if (!armed && text.contains(wakePhrase)) {
            val commandInSameUtterance = text.substringAfter(wakePhrase).trim()
            if (commandInSameUtterance.isNotBlank()) {
                sendCommand(commandInSameUtterance)
            } else {
                armed = true
                sendStatus("Activación detectada. Di el comando.")
            }
            return
        }
        if (armed) {
            armed = false
            sendCommand(text)
        }
    }

    private fun sendCommand(command: String) {
        val launch = Intent(this, MainActivity::class.java).setAction(ACTION_COMMAND)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_COMMAND, command)
        runCatching { startActivity(launch) }.onFailure { sendStatus("Comando reconocido, pero Android no permitió abrir CarLauncher") }
    }
    private fun sendStatus(message: String) {
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_STATUS, message))
    }
    private fun notification(message: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, "Asistente de voz", NotificationManager.IMPORTANCE_LOW))
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("CarLauncher Pro").setContentText(message).setOngoing(true).build()
    }
    override fun onDestroy() {
        running.set(false)
        runCatching { recorder?.stop() }
        super.onDestroy()
    }
    companion object {
        const val ACTION_START = "com.carlauncherpro.voice.START"
        const val ACTION_STOP = "com.carlauncherpro.voice.STOP"
        const val ACTION_COMMAND = "com.carlauncherpro.voice.COMMAND"
        const val ACTION_STATUS = "com.carlauncherpro.voice.STATUS"
        const val EXTRA_WAKE = "wake_phrase"
        const val EXTRA_COMMAND = "command"
        const val EXTRA_STATUS = "status"
        private const val CHANNEL = "carlauncher_voice"
        private const val NOTIFICATION_ID = 4401
    }
}
