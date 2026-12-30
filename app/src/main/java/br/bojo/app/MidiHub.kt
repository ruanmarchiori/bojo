package br.bojo.app

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiInputPort
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import br.bojo.app.foot.MidiEvent
import br.bojo.app.foot.MidiParser
import br.bojo.app.tempo.ClockTempo
import java.util.UUID

/**
 * Todo o MIDI do app:
 * - USB ("usb"): a GP-180. Recebe o clock (tempo do delay) e as mensagens dela; manda a troca de patch.
 * - Bluetooth ("bt"): o M-Vave Chocolate. Procura, conecta e reconecta sozinho.
 * Mensagens (menos o clock) vão para `onEvent`, sempre na thread da tela.
 */
class MidiHub(
    private val context: Context,
    private val onTempo: (Float) -> Unit,
    private val onEvent: (fonte: String, MidiEvent) -> Unit,
) {
    enum class Bt { DESLIGADO, CONECTANDO, CONECTADO }

    private val manager = context.getSystemService(Context.MIDI_SERVICE) as? MidiManager
    private val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    private val main = Handler(Looper.getMainLooper())
    private val tempo = ClockTempo()

    // ---- USB (GP-180) ----
    private var usbDevice: MidiDevice? = null
    private var usbOut: MidiOutputPort? = null
    private var usbIn: MidiInputPort? = null
    private var usbId = -1

    /** Nome do aparelho MIDI USB aberto, ou null. */
    @Volatile var deviceName: String? = null
        private set

    private val usbReceiver = receiver("usb")

    // ---- Bluetooth (Chocolate) ----
    private var btDevice: MidiDevice? = null
    private var btOut: MidiOutputPort? = null
    private var btAddress: String? = null
    private var btToken = 0
    private val btReceiver = receiver("bt")

    @Volatile var btState = Bt.DESLIGADO
        private set
    @Volatile var btName: String? = null
        private set

    private fun receiver(fonte: String) = object : MidiReceiver() {
        private val parser = MidiParser()
        override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
            val t = if (timestamp > 0) timestamp else System.nanoTime()
            for (e in parser.feed(msg, offset, count)) {
                when (e) {
                    MidiEvent.Clock -> if (fonte == "usb") tempo.tick(t)?.let { bpm -> main.post { onTempo(bpm) } }
                    MidiEvent.Start -> if (fonte == "usb") tempo.reset()
                    else -> main.post { onEvent(fonte, e) }
                }
            }
        }
    }

    private val callback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(info: MidiDeviceInfo) = refreshUsb()
        override fun onDeviceRemoved(info: MidiDeviceInfo) {
            if (info.id == usbId) closeUsb()
            if (info.id == btDevice?.info?.id) {
                Log.i("Bojo", "Chocolate desconectado")
                closeBt()
                retryBt()
            }
            refreshUsb()
        }
    }

    @Suppress("DEPRECATION")  // a versão com Executor só existe no Android 13+
    fun start() {
        manager?.registerDeviceCallback(callback, main) ?: return
        refreshUsb()
    }

    fun stop() {
        manager?.unregisterDeviceCallback(callback)
        stopScan()
        closeUsb()
        btAddress = null
        closeBt()
    }

    /** Verdadeiro se o clock está chegando (pulso no último meio segundo). */
    fun clockAlive(): Boolean = tempo.alive(System.nanoTime())

    /** Manda bytes para a GP-180 pelo USB. Falso se ela não está ligada. */
    fun sendUsb(bytes: ByteArray): Boolean {
        val p = usbIn ?: return false
        return runCatching { p.send(bytes, 0, bytes.size) }.isSuccess
    }

    @Suppress("DEPRECATION")
    private fun refreshUsb() {
        val m = manager ?: return
        if (usbDevice != null || usbId >= 0) return
        val all = m.devices.filter { it.type == MidiDeviceInfo.TYPE_USB && it.outputPortCount > 0 }
        // A GP-180 primeiro; senão, qualquer aparelho MIDI USB.
        val info = all.firstOrNull { name(it).contains("GP-180", true) || name(it).contains("Valeton", true) }
            ?: all.firstOrNull()
            ?: return
        usbId = info.id
        m.openDevice(info, { d ->
            if (d == null) { usbId = -1; return@openDevice }
            usbDevice = d
            usbOut = d.openOutputPort(0)?.also { it.connect(usbReceiver) }
            usbIn = if (info.inputPortCount > 0) d.openInputPort(0) else null
            deviceName = name(info)
            Log.i("Bojo", "MIDI USB aberto: $deviceName (envio: ${usbIn != null})")
        }, main)
    }

    private fun closeUsb() {
        runCatching { usbOut?.disconnect(usbReceiver) }
        runCatching { usbOut?.close() }
        runCatching { usbIn?.close() }
        runCatching { usbDevice?.close() }
        usbOut = null
        usbIn = null
        usbDevice = null
        deviceName = null
        usbId = -1
        tempo.reset()
    }

    // ---- Bluetooth ----

    /** Permissões que faltam para procurar e conectar o Chocolate. */
    fun missingBtPermissions(): List<String> {
        val need = if (Build.VERSION.SDK_INT >= 31) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return need.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
    }

    val btAvailable: Boolean get() = adapter != null && manager != null
    val btEnabled: Boolean get() = runCatching { adapter?.isEnabled == true }.getOrDefault(false)

    private var scanCb: ScanCallback? = null
    @Volatile var scanning = false
        private set

    /** Procura aparelhos MIDI Bluetooth por 15 s. Falso se não deu para começar. */
    @SuppressLint("MissingPermission")
    fun scan(onFound: (nome: String, endereco: String) -> Unit): Boolean {
        if (missingBtPermissions().isNotEmpty() || !btEnabled) return false
        val sc = adapter?.bluetoothLeScanner ?: return false
        stopScan()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, r: ScanResult) {
                val nome = runCatching { r.device.name }.getOrNull() ?: r.scanRecord?.deviceName ?: "MIDI Bluetooth"
                main.post { onFound(nome, r.device.address) }
            }
        }
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(MIDI_SERVICE)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        return runCatching { sc.startScan(listOf(filter), settings, cb) }.onSuccess {
            scanCb = cb
            scanning = true
            main.postDelayed({ stopScan() }, 15_000)
        }.isSuccess
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        val cb = scanCb ?: return
        runCatching { adapter?.bluetoothLeScanner?.stopScan(cb) }
        scanCb = null
        scanning = false
    }

    /** Conecta no aparelho Bluetooth e continua tentando se ele sumir (bateria, distância). */
    fun connectBt(address: String?) {
        if (address == btAddress && btState != Bt.DESLIGADO) return
        closeBt()
        btAddress = address
        if (address != null) openBt()
    }

    @SuppressLint("MissingPermission")
    private fun openBt() {
        val addr = btAddress ?: return
        val m = manager ?: return
        if (missingBtPermissions().isNotEmpty() || !btEnabled) { retryBt(); return }
        val dev = runCatching { adapter?.getRemoteDevice(addr) }.getOrNull() ?: return
        val token = ++btToken
        btState = Bt.CONECTANDO
        // Aparelho desligado: o Android pode demorar a responder; depois de 15 s tenta de novo.
        main.postDelayed({
            if (token == btToken && btState == Bt.CONECTANDO) { btState = Bt.DESLIGADO; retryBt() }
        }, 15_000)
        m.openBluetoothDevice(dev, { d ->
            if (token != btToken || btAddress != addr) { runCatching { d?.close() }; return@openBluetoothDevice }
            if (d == null) { btState = Bt.DESLIGADO; retryBt(); return@openBluetoothDevice }
            btDevice = d
            btOut = d.openOutputPort(0)?.also { it.connect(btReceiver) }
            btName = d.info.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: runCatching { dev.name }.getOrNull()
            btState = if (btOut != null) Bt.CONECTADO else Bt.DESLIGADO
            Log.i("Bojo", "Chocolate conectado: $btName")
        }, main)
    }

    private fun retryBt() {
        if (btAddress == null) return
        main.postDelayed({ if (btAddress != null && btState == Bt.DESLIGADO) openBt() }, 5_000)
    }

    private fun closeBt() {
        btToken++
        runCatching { btOut?.disconnect(btReceiver) }
        runCatching { btOut?.close() }
        runCatching { btDevice?.close() }
        btOut = null
        btDevice = null
        btState = Bt.DESLIGADO
    }

    private fun name(info: MidiDeviceInfo): String =
        info.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: info.properties.getString(MidiDeviceInfo.PROPERTY_PRODUCT) ?: ""

    companion object {
        /** Serviço padrão de MIDI por Bluetooth (BLE MIDI). */
        val MIDI_SERVICE: UUID = UUID.fromString("03B80E5A-EDE8-4B33-A751-6CE34EC4C700")
    }
}
