package com.carlauncherpro

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.IOException
import java.util.UUID
import kotlin.concurrent.thread

/** Cliente de lectura ELM327 por Bluetooth clásico (SPP). Solo consulta PIDs estándar. */
class Obd2Client(
    private val profile: CanBusProfile,
    private val onStatus: (String) -> Unit,
    private val onData: (String) -> Unit
) {
    companion object {
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }

    @Volatile private var running = false
    @Volatile private var socket: BluetoothSocket? = null

    fun connect(device: BluetoothDevice) {
        disconnect()
        running = true
        thread(name = "CarLauncher-OBD2") {
            try {
                val s = device.createRfcommSocketToServiceRecord(SPP_UUID)
                socket = s
                s.connect()
                onStatus("OBD2 conectado: ${device.name ?: device.address}")
                listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH${if (profile.txHeader.isBlank()) 0 else 1}", profileProtocolCommand()).forEach { command(it) }
                if (profile.txHeader.isNotBlank()) command("ATSH${profile.txHeader.trim().replace(" ", "").uppercase()}")
                if (profile.rxFilter.isNotBlank()) command("ATCRA${profile.rxFilter.trim().replace(" ", "").uppercase()}")
                while (running && s.isConnected) {
                    val rpm = pid("010C")?.let { bytes ->
                        if (bytes.size >= 2) "RPM: ${(bytes[0] * 256 + bytes[1]) / 4}" else "RPM: sin respuesta"
                    } ?: "RPM: sin respuesta"
                    val temp = pid("0105")?.firstOrNull()?.let { "Refrigerante: ${it - 40} °C" } ?: "Refrigerante: sin respuesta"
                    val speed = pid("010D")?.firstOrNull()?.let { "Velocidad OBD: $it km/h" } ?: "Velocidad OBD: sin respuesta"
                    val volts = command("ATRV").trim().replace("\r", " ").replace("\n", " ")
                    onData(listOf(rpm, temp, speed, "Tensión: $volts").joinToString("\n"))
                    Thread.sleep(2000)
                }
            } catch (e: Exception) {
                if (running) onStatus("Error OBD2: ${e.localizedMessage ?: "conexión fallida"}")
            } finally {
                running = false
                try { socket?.close() } catch (_: Exception) {}
                socket = null
            }
        }
    }

    private fun profileProtocolCommand(): String = "ATSP${profile.protocolCode}"

    private fun pid(command: String): List<Int>? {
        val response = command(command).uppercase().replace("\\s".toRegex(), "")
        val marker = when (command) { "010C" -> "410C"; "0105" -> "4105"; else -> "410D" }
        val index = response.indexOf(marker)
        if (index < 0 || response.length < index + marker.length + 2) return null
        val payload = response.substring(index + marker.length).take(4)
        return try { payload.chunked(2).map { it.toInt(16) } } catch (_: Exception) { null }
    }

    @Synchronized private fun command(value: String): String {
        val s = socket ?: return ""
        return try {
            s.outputStream.write((value + "\r").toByteArray(Charsets.US_ASCII))
            s.outputStream.flush()
            val out = StringBuilder()
            val input = s.inputStream
            val deadline = System.currentTimeMillis() + 1800L
            // BluetoothSocket no ofrece soTimeout. Consultamos available() antes de leer
            // para evitar bloquear indefinidamente en InputStream.read().
            while (System.currentTimeMillis() < deadline) {
                val available = try { input.available() } catch (_: IOException) { break }
                if (available > 0) {
                    for (i in 0 until available) {
                        val b = try { input.read() } catch (_: IOException) { -1 }
                        if (b < 0) break
                        if (b.toChar() == '>') return out.toString()
                        out.append(b.toChar())
                    }
                } else {
                    try { Thread.sleep(20) } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                }
            }
            out.toString()
        } catch (_: Exception) { "" }
    }

    fun disconnect() {
        running = false
        try { socket?.close() } catch (_: Exception) {}
        socket = null
    }
}
