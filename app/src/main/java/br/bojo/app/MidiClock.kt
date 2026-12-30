package br.bojo.app

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.os.Handler
import android.os.Looper
import android.util.Log
import br.bojo.app.tempo.ClockTempo

/**
 * Ouve o clock MIDI da GP-180 pelo USB ("GP-180 MIDI"). Na GP-180, ligue "Clock Out (USB)".
 * Abre sozinho quando a pedaleira aparece e fecha quando ela sai. O tempo vai para `onTempo`
 * (na thread da tela).
 */
class MidiClock(context: Context, private val onTempo: (Float) -> Unit) {
    private val manager = context.getSystemService(Context.MIDI_SERVICE) as? MidiManager
    private val main = Handler(Looper.getMainLooper())
    private val tempo = ClockTempo()
    private var device: MidiDevice? = null
    private var port: MidiOutputPort? = null
    private var openId = -1

    /** Nome do aparelho MIDI aberto (para a tela), ou null. */
    @Volatile var deviceName: String? = null
        private set

    private val receiver = object : MidiReceiver() {
        override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
            val t = if (timestamp > 0) timestamp else System.nanoTime()
            for (i in offset until offset + count) {
                when (msg[i].toInt() and 0xFF) {
                    0xF8 -> tempo.tick(t)?.let { bpm -> main.post { onTempo(bpm) } }
                    0xFA -> tempo.reset()  // Start: recomeça a média
                }
            }
        }
    }

    private val callback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(info: MidiDeviceInfo) = refresh()
        override fun onDeviceRemoved(info: MidiDeviceInfo) {
            if (info.id == openId) close()
            refresh()
        }
    }

    @Suppress("DEPRECATION")  // a versão com Executor só existe no Android 13+
    fun start() {
        manager?.registerDeviceCallback(callback, main) ?: return
        refresh()
    }

    fun stop() {
        manager?.unregisterDeviceCallback(callback)
        close()
    }

    /** Verdadeiro se o clock está chegando (pulso no último meio segundo). */
    fun clockAlive(): Boolean = tempo.alive(System.nanoTime())

    @Suppress("DEPRECATION")
    private fun refresh() {
        val m = manager ?: return
        if (device != null) return
        val all = m.devices.filter { it.outputPortCount > 0 }
        // A GP-180 primeiro; senão, qualquer aparelho MIDI USB.
        val info = all.firstOrNull { name(it).contains("GP-180", ignoreCase = true) || name(it).contains("Valeton", ignoreCase = true) }
            ?: all.firstOrNull { it.type == MidiDeviceInfo.TYPE_USB }
            ?: return
        openId = info.id
        m.openDevice(info, { d ->
            if (d == null) { openId = -1; return@openDevice }
            device = d
            port = d.openOutputPort(0)?.also { it.connect(receiver) }
            deviceName = name(info)
            Log.i("Bojo", "MIDI aberto: $deviceName")
        }, main)
    }

    private fun close() {
        runCatching { port?.disconnect(receiver) }
        runCatching { port?.close() }
        runCatching { device?.close() }
        port = null
        device = null
        deviceName = null
        openId = -1
        tempo.reset()
    }

    private fun name(info: MidiDeviceInfo): String =
        info.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: info.properties.getString(MidiDeviceInfo.PROPERTY_PRODUCT) ?: ""
}
