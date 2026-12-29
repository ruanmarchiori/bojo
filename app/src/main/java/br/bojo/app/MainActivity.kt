package br.bojo.app

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlin.math.log10
import kotlin.math.max

/** Estado do pedal Hall na tela. Cada mudança vai para o motor e fica salva no aparelho. */
class HallState(private val store: HallStore) {
    val knobs = mutableStateMapOf<String, Float>().apply { HallSpec.all.forEach { put(it.key, store.knob(it)) } }
    var on by mutableStateOf(store.on)
        private set
    var persist by mutableStateOf(store.persist)
        private set
    var freeze by mutableStateOf(false)  // nunca começa congelado
        private set

    fun pos(spec: KnobSpec) = knobs[spec.key] ?: spec.default

    fun setKnob(spec: KnobSpec, p: Float) {
        knobs[spec.key] = p
        store.setKnob(spec, p)
        AudioEngine.setParam(spec.param, spec.value(p))
    }

    fun toggleOn() { on = !on; store.on = on; AudioEngine.setParam(Param.ON, if (on) 1f else 0f) }
    fun togglePersist() { persist = !persist; store.persist = persist; AudioEngine.setParam(Param.PERSIST, if (persist) 1f else 0f) }
    fun toggleFreeze() { freeze = !freeze; AudioEngine.setParam(Param.FREEZE, if (freeze) 1f else 0f) }

    /** Manda tudo para o motor (ao abrir o app). */
    fun pushAll() {
        HallSpec.all.forEach { AudioEngine.setParam(it.param, it.value(pos(it))) }
        AudioEngine.setParam(Param.ON, if (on) 1f else 0f)
        AudioEngine.setParam(Param.PERSIST, if (persist) 1f else 0f)
        AudioEngine.setParam(Param.FREEZE, if (freeze) 1f else 0f)
    }
}

class MainActivity : ComponentActivity() {
    private lateinit var audioManager: AudioManager
    private lateinit var hall: HallState
    private val device = mutableStateOf<UsbAudio?>(null)
    private val running = mutableStateOf(false)
    private val error = mutableStateOf<String?>(null)
    private val hasMic = mutableStateOf(false)

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        hasMic.value = ok
        if (ok) startAudio()
    }

    // GP-180 ligada ou desligada do cabo: atualiza a tela e reconecta sozinho.
    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refreshDevice()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refreshDevice()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Tela sempre acesa durante o uso: evita o Android cortar o áudio para economizar energia.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        hall = HallState(HallStore(this))
        hall.pushAll()
        hasMic.value = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        audioManager.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
        refreshDevice()
        if (!hasMic.value) askMic.launch(Manifest.permission.RECORD_AUDIO)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Ambar, background = Madeira, surface = Painel)) {
                Tela(
                    hall = hall,
                    device = device.value,
                    running = running.value,
                    hasMic = hasMic.value,
                    error = error.value,
                    onTick = { running.value = AudioEngine.isRunning; checkDropped() },
                )
            }
        }
    }

    override fun onDestroy() {
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        AudioEngine.stop()
        super.onDestroy()
    }

    private fun refreshDevice() {
        val found = findUsbAudio(audioManager)
        val changed = found?.inputId != device.value?.inputId || found?.outputId != device.value?.outputId
        device.value = found
        if (!changed) return
        if (found == null) {
            AudioEngine.stop()
            running.value = false
            error.value = null
        } else {
            startAudio()
        }
    }

    private fun startAudio() {
        val d = device.value ?: return
        if (!hasMic.value) return
        val code = AudioEngine.start(d.inputId, d.outputId)
        running.value = code == 0
        error.value = if (code == 0) null else "Não foi possível abrir o áudio da ${d.name} (código $code)."
    }

    // O fluxo caiu (cabo mexeu, outro app pegou o áudio): tenta de novo a cada 2 s.
    private var lastRetry = 0L
    private fun checkDropped() {
        if (AudioEngine.isRunning || device.value == null || !hasMic.value) return
        val now = System.currentTimeMillis()
        if (now - lastRetry < 2000) return
        lastRetry = now
        startAudio()
    }
}

@Composable
private fun Tela(
    hall: HallState,
    device: UsbAudio?,
    running: Boolean,
    hasMic: Boolean,
    error: String?,
    onTick: () -> Unit,
) {
    var inLevel by remember { mutableFloatStateOf(0f) }
    var outLevel by remember { mutableFloatStateOf(0f) }
    var info by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        while (true) {
            onTick()
            // Medidores com queda suave.
            inLevel = max(AudioEngine.inputLevel(), inLevel * 0.85f)
            outLevel = max(AudioEngine.outputLevel(), outLevel * 0.85f)
            info = if (AudioEngine.isRunning) {
                val lat = AudioEngine.outputLatencyMs
                "${AudioEngine.sampleRate} Hz · entrada ${AudioEngine.inputChannels} canais" +
                    (if (lat > 0) " · saída ~${lat.toInt()} ms" else "")
            } else ""
            delay(50)
        }
    }

    Column(
        Modifier.fillMaxSize().background(Madeira).padding(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Bojo", color = Ambar, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(16.dp))
            Text("etapa 2 · Hall", color = TextoSuave, fontSize = 16.sp)
            Spacer(Modifier.weight(1f))
            Estado(device, running)
        }

        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(
                Modifier.width(270.dp).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(Painel).padding(20.dp),
            ) {
                Text("Medidores", color = TextoClaro, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(14.dp))
                Medidor("Entrada (violão da GP-180)", inLevel)
                Spacer(Modifier.height(12.dp))
                Medidor("Saída (só o efeito)", outLevel)
                Spacer(Modifier.height(10.dp))
                Text(info, color = TextoSuave, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                val aviso = when {
                    error != null -> error
                    !hasMic -> "Permita o acesso ao áudio para o app ouvir a GP-180."
                    device == null -> "Ligue a GP-180 no tablet pelo cabo USB-C."
                    !running -> "Conectando o áudio da ${device.name}…"
                    else -> "O som seco vai direto da GP-180 para a mesa. Aqui sai só o reverb."
                }
                val alerta = error != null || !hasMic || (device != null && !running)
                Text(aviso, color = if (alerta) Vermelho else TextoSuave, fontSize = 13.sp)
            }

            PedalHall(hall, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

private val CorpoHall = Color(0xFF26404D)
private val CorpoHallEscuro = Color(0xFF182A33)

@Composable
private fun PedalHall(hall: HallState, modifier: Modifier) {
    var avancado by remember { mutableStateOf(false) }
    Column(
        modifier.clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(CorpoHall, CorpoHallEscuro)))
            .border(2.dp, Color(0xFF0F1A20), RoundedCornerShape(22.dp))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("HALL", color = TextoClaro, fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
            Spacer(Modifier.width(14.dp))
            Text("salão grande e natural", color = TextoSuave, fontSize = 14.sp)
            Spacer(Modifier.weight(1f))
            Led(hall.freeze, Gelo)
            Text("freeze", color = TextoSuave, fontSize = 12.sp)
            Spacer(Modifier.width(14.dp))
            Led(hall.on, Ambar)
            Text(if (hall.on) "ligado" else "desligado", color = TextoSuave, fontSize = 12.sp)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            HallSpec.fixed.forEach { spec ->
                Knob(spec, hall.pos(spec), { hall.setKnob(spec, it) }, 92.dp, Ambar)
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            HallSpec.own.forEach { spec ->
                Knob(spec, hall.pos(spec), { hall.setKnob(spec, it) }, 76.dp, Gelo)
                Spacer(Modifier.width(22.dp))
            }
            Spacer(Modifier.weight(1f))
            Footswitch(if (hall.freeze) "Freeze ligado" else "Freeze", { hall.toggleFreeze() }, 70.dp)
            Spacer(Modifier.width(28.dp))
            Footswitch(if (hall.on) "Desligar" else "Ligar", { hall.toggleOn() }, 84.dp)
        }

        Text(
            if (avancado) "Avançado ▴" else "Avançado ▾",
            color = Ambar, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { avancado = !avancado }.padding(6.dp),
        )
        AnimatedVisibility(avancado) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x33000000)).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HallSpec.advanced.forEach { spec ->
                    Knob(spec, hall.pos(spec), { hall.setKnob(spec, it) }, 72.dp, Gelo)
                    Spacer(Modifier.width(28.dp))
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = hall.persist,
                            onCheckedChange = { hall.togglePersist() },
                            colors = SwitchDefaults.colors(checkedThumbColor = Madeira, checkedTrackColor = Ambar),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text("Persist", color = TextoClaro, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        if (hall.persist) "Ao desligar, a cauda termina sozinha, sem corte."
                        else "Ao desligar, o reverb some na hora.",
                        color = TextoSuave, fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("Toque duplo num knob volta ao valor padrão.", color = TextoSuave, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun Estado(device: UsbAudio?, running: Boolean) {
    val (texto, cor) = when {
        device == null -> "GP-180 não conectada" to Vermelho
        running -> "${device.name} · áudio ativo" to Verde
        else -> "${device.name} · conectando" to Ambar
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).clip(RoundedCornerShape(6.dp)).background(cor))
        Spacer(Modifier.width(8.dp))
        Text(texto, color = TextoClaro, fontSize = 15.sp)
    }
}

/** Medidor em dB (-60 a 0), verde, com aviso vermelho perto do topo. */
@Composable
private fun Medidor(rotulo: String, nivel: Float) {
    val db = if (nivel > 0.000_001f) 20 * log10(nivel) else -60f
    val frac = ((db + 60f) / 60f).coerceIn(0f, 1f)
    Text(rotulo, color = TextoSuave, fontSize = 13.sp)
    Spacer(Modifier.height(6.dp))
    Box(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).background(Color(0xFF14100D))) {
        Box(
            Modifier.fillMaxHeight().fillMaxWidth(frac).clip(RoundedCornerShape(7.dp))
                .background(if (db > -3f) Vermelho else Verde),
        )
    }
}
