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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlin.math.log10
import kotlin.math.max

private val Madeira = Color(0xFF1B1512)
private val Painel = Color(0xFF2A211C)
private val Ambar = Color(0xFFE0A458)
private val TextoClaro = Color(0xFFF3E9DC)
private val TextoSuave = Color(0xFFB8A898)
private val Verde = Color(0xFF6CCB7A)
private val Vermelho = Color(0xFFE0645A)

class MainActivity : ComponentActivity() {
    private lateinit var audioManager: AudioManager
    private val device = mutableStateOf<UsbAudio?>(null)
    private val wantOn = mutableStateOf(false)
    private val running = mutableStateOf(false)
    private val error = mutableStateOf<String?>(null)
    private val hasMic = mutableStateOf(false)

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        hasMic.value = ok
        if (ok && wantOn.value) startAudio()
    }

    // GP-180 ligada ou desligada do cabo: atualiza a tela e reconecta sozinho se o efeito estava ligado.
    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refreshDevice()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refreshDevice()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Tela sempre acesa durante o uso: evita o Android cortar o áudio para economizar energia.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        hasMic.value = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        audioManager.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
        refreshDevice()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Ambar, background = Madeira, surface = Painel)) {
                Tela(
                    device = device.value,
                    on = wantOn.value,
                    running = running.value,
                    error = error.value,
                    onToggle = { toggle() },
                    onVolume = { AudioEngine.setVolume(it) },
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
        } else if (wantOn.value) {
            startAudio()
        }
    }

    private fun toggle() {
        if (wantOn.value) {
            wantOn.value = false
            AudioEngine.stop()
            running.value = false
            error.value = null
            return
        }
        wantOn.value = true
        if (!hasMic.value) {
            askMic.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        startAudio()
    }

    private fun startAudio() {
        val d = device.value
        if (d == null) {
            error.value = null
            return
        }
        val code = AudioEngine.start(d.inputId, d.outputId)
        running.value = code == 0
        error.value = if (code == 0) null else "Não foi possível abrir o áudio da ${d.name} (código $code)."
    }

    // O fluxo caiu (cabo mexeu, outro app pegou o áudio): tenta de novo enquanto o efeito estiver ligado.
    private var lastRetry = 0L
    private fun checkDropped() {
        if (!wantOn.value || AudioEngine.isRunning || device.value == null || !hasMic.value) return
        val now = System.currentTimeMillis()
        if (now - lastRetry < 2000) return
        lastRetry = now
        startAudio()
    }
}

@Composable
private fun Tela(
    device: UsbAudio?,
    on: Boolean,
    running: Boolean,
    error: String?,
    onToggle: () -> Unit,
    onVolume: (Float) -> Unit,
    onTick: () -> Unit,
) {
    var volume by remember { mutableFloatStateOf(0.5f) }
    var inLevel by remember { mutableFloatStateOf(0f) }
    var outLevel by remember { mutableFloatStateOf(0f) }
    var info by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        AudioEngine.setVolume(volume)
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
        Modifier.fillMaxSize().background(Madeira).padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Bojo", color = Ambar, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(16.dp))
            Text("etapa 1 · caminho do som", color = TextoSuave, fontSize = 16.sp)
            Spacer(Modifier.weight(1f))
            Estado(device, running, on)
        }

        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Cartao(Modifier.weight(1f)) {
                Text("Medidores", color = TextoClaro, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(16.dp))
                Medidor("Entrada (violão da GP-180)", inLevel)
                Spacer(Modifier.height(14.dp))
                Medidor("Saída (só o reverb)", outLevel)
                Spacer(Modifier.height(14.dp))
                Text(info, color = TextoSuave, fontSize = 13.sp)
            }
            Cartao(Modifier.weight(1f)) {
                Text("Reverb", color = TextoClaro, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                Text("Volume do efeito: ${(volume * 100).toInt()}%", color = TextoSuave, fontSize = 15.sp)
                Slider(
                    value = volume,
                    onValueChange = { volume = it; onVolume(it) },
                    colors = SliderDefaults.colors(thumbColor = Ambar, activeTrackColor = Ambar),
                )
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = onToggle,
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = if (on) Vermelho else Ambar),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(if (on) "Desligar efeito" else "Ligar efeito", fontSize = 20.sp, color = Madeira)
                }
            }
        }

        val aviso = when {
            error != null -> error
            device == null -> "Ligue a GP-180 no tablet pelo cabo USB-C."
            on && !running -> "Reconectando o áudio da ${device.name}…"
            else -> "O som seco do violão vai direto da GP-180 para a mesa. Aqui sai só o reverb."
        }
        Text(aviso, color = if (error != null || (on && !running)) Vermelho else TextoSuave, fontSize = 15.sp)
    }
}

@Composable
private fun Estado(device: UsbAudio?, running: Boolean, on: Boolean) {
    val (texto, cor) = when {
        device == null -> "GP-180 não conectada" to Vermelho
        running -> "${device.name} · efeito ligado" to Verde
        on -> "${device.name} · reconectando" to Vermelho
        else -> "${device.name} · conectada" to Ambar
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).clip(RoundedCornerShape(6.dp)).background(cor))
        Spacer(Modifier.width(8.dp))
        Text(texto, color = TextoClaro, fontSize = 15.sp)
    }
}

@Composable
private fun Cartao(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(Painel).padding(22.dp),
        content = content,
    )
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
