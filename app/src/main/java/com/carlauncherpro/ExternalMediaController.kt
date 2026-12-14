package com.carlauncherpro

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager

class ExternalMediaController(private val context: Context) {
    fun sessions(): List<MediaController> = try {
        val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        manager.getActiveSessions(ComponentName(context, CarMediaNotificationListener::class.java))
    } catch (_: SecurityException) { emptyList() } catch (_: Exception) { emptyList() }

    fun control(action: String): String {
        val session = sessions().firstOrNull { it.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING }
            ?: sessions().firstOrNull() ?: return "No hay sesión multimedia externa activa"
        val controls = session.transportControls
        when (action) {
            "play" -> controls.play()
            "pause" -> controls.pause()
            "next" -> controls.skipToNext()
            "previous" -> controls.skipToPrevious()
        }
        return "${session.packageName}: ${session.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "reproductor externo"}"
    }

    fun description(): String = sessions().joinToString("\n") { c ->
        val title = c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Sin título"
        val artist = c.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: c.packageName
        val state = when (c.playbackState?.state) {
            android.media.session.PlaybackState.STATE_PLAYING -> "Reproduciendo"
            android.media.session.PlaybackState.STATE_PAUSED -> "Pausado"
            else -> "Disponible"
        }
        "$state · $title · $artist"
    }.ifBlank { "No se ha autorizado el acceso a sesiones multimedia o no hay sesiones activas" }
}
