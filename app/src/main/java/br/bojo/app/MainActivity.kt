package br.bojo.app

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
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
import br.bojo.app.pedals.PedalCatalog
import br.bojo.app.state.BojoStore
import kotlinx.coroutines.delay
import kotlin.math.log10
import kotlin.math.max

class MainActivity : ComponentActivity() {
    private lateinit var audioManager: AudioManager
    private val app get() = application as BojoApp
    private val device = mutableStateOf<UsbAudio?>(null)
    private val running = mutableStateOf(false)
    private val error = mutableStateOf<String?>(null)
    private val hasMic = mutableStateOf(false)

    // Microfone (para ouvir a GP-180) e, no Android 13+, a notificação de "Bojo ativo".
    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        val ok = r[Manifest.permission.RECORD_AUDIO] == true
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
        // Prioridade de desempenho contínuo, quando o aparelho oferece (evita queda de clock no meio do show).
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isSustainedPerformanceModeSupported) window.setSustainedPerformanceMode(true)
        hasMic.value = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        audioManager.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
        refreshDevice()
        val wanted = buildList {
            if (!hasMic.value) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                    this@MainActivity, Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
            ) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (wanted.isNotEmpty()) askPermissions.launch(wanted.toTypedArray())

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Ambar, background = Madeira, surface = Painel)) {
                Tela(
                    store = app.store,
                    device = device.value,
                    running = running.value,
                    hasMic = hasMic.value,
                    error = error.value,
                    onTick = { running.value = AudioEngine.isRunning; checkDropped() },
                )
            }
        }
    }

    override fun onStop() {
        app.save()
        super.onStop()
    }

    override fun onDestroy() {
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        stopAudio()
        super.onDestroy()
    }

    private fun stopAudio() {
        AudioEngine.stop()
        AudioService.stop(this)
        running.value = false
    }

    private fun refreshDevice() {
        val found = findUsbAudio(audioManager)
        val changed = found?.inputId != device.value?.inputId || found?.outputId != device.value?.outputId
        device.value = found
        if (!changed) return
        if (found == null) {
            stopAudio()
            error.value = null
        } else {
            startAudio()
        }
    }

    private fun startAudio() {
        val d = device.value ?: return
        if (!hasMic.value) return
        val code = AudioEngine.start(d.inputId, d.outputId)
        if (code == 0) {
            // O áudio abriu do zero: monta a cadeia de pedais com o estado atual.
            app.store.pushChain()
            AudioService.start(this)
        }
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
    store: BojoStore,
    device: UsbAudio?,
    running: Boolean,
    hasMic: Boolean,
    error: String?,
    onTick: () -> Unit,
) {
    var inLevel by remember { mutableFloatStateOf(0f) }
    var outLevel by remember { mutableFloatStateOf(0f) }
    var info by remember { mutableStateOf("") }
    val board by store.state.collectAsState()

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
            Text("etapa 2 · ${board.preset.name}", color = TextoSuave, fontSize = 16.sp)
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

            // Etapa 2: um pedal na tela. O pedalboard com a cadeia inteira vem na etapa 5.
            val pedal = board.preset.pedals.firstOrNull { PedalCatalog.byType(it.type) != null }
            val spec = pedal?.let { PedalCatalog.byType(it.type) }
            if (pedal != null && spec != null) {
                PedalView(
                    spec = spec,
                    state = pedal,
                    frozen = pedal.id in board.frozen,
                    onKnob = { key, v -> store.setKnob(pedal.id, key, v) },
                    onToggleOn = { store.toggleOn(pedal.id) },
                    onTogglePersist = { store.togglePersist(pedal.id) },
                    onToggleFreeze = { store.toggleFreeze(pedal.id) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            } else {
                Spacer(Modifier.weight(1f))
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
