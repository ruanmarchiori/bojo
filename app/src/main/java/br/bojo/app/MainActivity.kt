package br.bojo.app

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.provider.OpenableColumns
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
import androidx.compose.foundation.horizontalScroll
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
import androidx.lifecycle.lifecycleScope
import br.bojo.app.pedals.PedalCatalog
import br.bojo.app.preset.PedalState
import br.bojo.app.state.BojoStore
import br.bojo.app.tempo.TapTempo
import br.bojo.app.tempo.msToBpm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.log10
import kotlin.math.max

class MainActivity : ComponentActivity() {
    private lateinit var audioManager: AudioManager
    private val app get() = application as BojoApp
    private val device = mutableStateOf<UsbAudio?>(null)
    private val running = mutableStateOf(false)
    private val error = mutableStateOf<String?>(null)
    private val hasMic = mutableStateOf(false)
    private val irFiles = mutableStateOf<List<String>>(emptyList())
    private val notice = mutableStateOf<String?>(null)
    private var importFor: String? = null
    private lateinit var midi: MidiClock
    private val midiName = mutableStateOf<String?>(null)

    // "Importar IR": o usuário escolhe um WAV; o app guarda uma cópia na pasta de IRs.
    private val pickIr = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val pedalId = importFor
        if (uri != null && pedalId != null) importIr(uri, pedalId)
    }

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
        irFiles.value = app.irFiles()
        // Clock da GP-180: o tap da pedaleira comanda o tempo do delay.
        midi = MidiClock(this) { bpm -> app.store.setClock(bpm) }
        midi.start()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Ambar, background = Madeira, surface = Painel)) {
                Tela(
                    store = app.store,
                    device = device.value,
                    running = running.value,
                    hasMic = hasMic.value,
                    error = error.value,
                    irFiles = irFiles.value,
                    notice = notice.value,
                    onImportIr = { pedalId ->
                        importFor = pedalId
                        pickIr.launch(arrayOf("audio/wav", "audio/x-wav", "audio/vnd.wave", "audio/*"))
                    },
                    midiName = midiName.value,
                    onTick = {
                        running.value = AudioEngine.isRunning
                        checkDropped()
                        midiName.value = midi.deviceName
                        if (!midi.clockAlive() && app.store.state.value.clockBpm != null) app.store.setClock(null)
                    },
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
        midi.stop()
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

    /** Copia o WAV escolhido para a pasta de IRs e passa a usá-lo no pedal. */
    private fun importIr(uri: Uri, pedalId: String) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "ir.wav"
                    val name = safeWavName(raw)
                    val tmp = File(app.irDir, "$name.tmp")
                    contentResolver.openInputStream(uri)?.use { input ->
                        tmp.outputStream().use { input.copyTo(it) }
                    } ?: error("não foi possível ler o arquivo")
                    val head = ByteArray(12)
                    val n = tmp.inputStream().use { it.read(head) }
                    val isWav = n == 12 && String(head, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                        String(head, 8, 4, Charsets.US_ASCII) == "WAVE"
                    if (!isWav) {
                        tmp.delete()
                        error("o arquivo não é um WAV")
                    }
                    val dest = File(app.irDir, name)
                    dest.delete()
                    if (!tmp.renameTo(dest)) error("não foi possível guardar o arquivo")
                    name
                }
            }
            result.onSuccess { name ->
                irFiles.value = app.irFiles()
                app.store.setFile(pedalId, "ir", name)
                notice.value = if (pedalId in app.store.state.value.badFiles) {
                    "$name foi guardado, mas o formato não é aceito (use WAV PCM 16/24/32 bits ou float). Ficou o IR embutido."
                } else {
                    "IR importado: $name"
                }
            }.onFailure { notice.value = "Não deu para importar o IR: ${it.message}" }
        }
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
    irFiles: List<String>,
    notice: String?,
    onImportIr: (pedalId: String) -> Unit,
    midiName: String?,
    onTick: () -> Unit,
) {
    val tap = remember { TapTempo() }
    var inLevel by remember { mutableFloatStateOf(0f) }
    var outLevel by remember { mutableFloatStateOf(0f) }
    var cpu by remember { mutableFloatStateOf(0f) }
    var selected by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf("") }
    val board by store.state.collectAsState()

    LaunchedEffect(Unit) {
        while (true) {
            onTick()
            // Medidores com queda suave.
            inLevel = max(AudioEngine.inputLevel(), inLevel * 0.85f)
            outLevel = max(AudioEngine.outputLevel(), outLevel * 0.85f)
            cpu = if (AudioEngine.isRunning) max(AudioEngine.cpuLoad(), cpu * 0.97f) else 0f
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
            Text("etapa 3 · ${board.preset.name}", color = TextoSuave, fontSize = 16.sp)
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
                Spacer(Modifier.height(12.dp))
                Carga(cpu)
                Spacer(Modifier.height(10.dp))
                Text(info, color = TextoSuave, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                val aviso = when {
                    error != null -> error
                    !hasMic -> "Permita o acesso ao áudio para o app ouvir a GP-180."
                    device == null -> "Ligue a GP-180 no tablet pelo cabo USB-C."
                    !running -> "Conectando o áudio da ${device.name}…"
                    notice != null -> notice
                    else -> "O som seco vai direto da GP-180 para a mesa. Aqui sai só o reverb."
                }
                val alerta = error != null || !hasMic || (device != null && !running)
                Text(aviso, color = if (alerta) Vermelho else TextoSuave, fontSize = 13.sp)
            }

            // Etapa 3: um pedal de cada vez, escolhido nas abas. A cadeia arrastável vem na etapa 5.
            val pedals = board.preset.pedals.filter { PedalCatalog.byType(it.type) != null }
            val pedal = pedals.firstOrNull { it.id == selected } ?: pedals.firstOrNull()
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Abas(pedals, pedal?.id) { selected = it }
                val spec = pedal?.let { PedalCatalog.byType(it.type) }
                if (pedal != null && spec != null) {
                    key(pedal.id) {
                        PedalView(
                            spec = spec,
                            state = pedal,
                            frozen = pedal.id in board.frozen,
                            onKnob = { k, v -> store.setKnob(pedal.id, k, v) },
                            onToggleOn = { store.toggleOn(pedal.id) },
                            onTogglePersist = { store.togglePersist(pedal.id) },
                            onToggleFreeze = { store.toggleFreeze(pedal.id) },
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            extra = when {
                                spec.fileKey != null -> {
                                    {
                                        EscolhaIr(
                                            current = pedal.files[spec.fileKey].orEmpty(),
                                            files = irFiles,
                                            bad = pedal.id in board.badFiles,
                                            onPick = { store.setFile(pedal.id, spec.fileKey, it) },
                                            onImport = { onImportIr(pedal.id) },
                                        )
                                    }
                                }
                                spec.tempoKey != null -> {
                                    {
                                        val tk = spec.tempoKey
                                        PainelTempo(
                                            ms = pedal.value(spec.knob(tk)!!),
                                            followsClock = spec.knob("sync")?.let { pedal.value(it) >= 0.5f } == true,
                                            clockBpm = board.clockBpm,
                                            midiName = midiName,
                                            onTap = {
                                                tap.tap(System.nanoTime())?.let { ms -> store.setKnob(pedal.id, tk, ms) }
                                            },
                                        )
                                    }
                                }
                                else -> null
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Abas dos pedais: o nome e um LED aceso quando o pedal está ligado. */
@Composable
private fun Abas(pedals: List<PedalState>, selected: String?, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        pedals.forEach { p ->
            val spec = PedalCatalog.byType(p.type) ?: return@forEach
            val sel = p.id == selected
            Row(
                Modifier.clip(RoundedCornerShape(12.dp))
                    .background(if (sel) Color(spec.colorTop) else Painel)
                    .border(2.dp, if (sel) Ambar else Color.Transparent, RoundedCornerShape(12.dp))
                    .clickable { onSelect(p.id) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Led(p.on, Ambar, 10.dp)
                Spacer(Modifier.width(8.dp))
                Text(spec.name, color = if (sel) TextoClaro else TextoSuave, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Escolha do IR: o embutido ou um dos arquivos importados; e o botão de importar. */
@Composable
private fun EscolhaIr(
    current: String,
    files: List<String>,
    bad: Boolean,
    onPick: (String) -> Unit,
    onImport: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.width(260.dp)) {
        Text("IR", color = TextoClaro, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Box {
            Text(
                (if (current.isEmpty()) "Embutido (sala média)" else current) + "  ▾",
                color = Gelo, fontSize = 15.sp, maxLines = 1,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0x33000000))
                    .clickable { open = true }.padding(horizontal = 12.dp, vertical = 10.dp),
            )
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text("Embutido (sala média)") }, onClick = { open = false; onPick("") })
                files.forEach { f -> DropdownMenuItem(text = { Text(f) }, onClick = { open = false; onPick(f) }) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Importar WAV…", color = Ambar, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onImport() }.padding(4.dp),
        )
        if (bad) Text("Não deu para ler este arquivo; tocando o IR embutido.", color = Vermelho, fontSize = 12.sp)
    }
}

/** Tempo do delay: de onde vem (clock da GP-180, tap ou knob) e o botão Tap. */
@Composable
private fun PainelTempo(ms: Float, followsClock: Boolean, clockBpm: Float?, midiName: String?, onTap: () -> Unit) {
    val bpm = msToBpm(ms)
    val origem = when {
        followsClock && clockBpm != null -> "seguindo o tap da GP-180"
        followsClock && midiName != null -> "sem clock: ligue Clock Out (USB) na GP-180"
        followsClock -> "GP-180 MIDI não encontrada; vale o knob e o Tap"
        else -> "tempo pelo knob e pelo Tap"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(230.dp)) {
            Text("TEMPO", color = TextoClaro, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                String.format(java.util.Locale.forLanguageTag("pt-BR"), "♩ = %.1f bpm", bpm),
                color = Gelo, fontSize = 20.sp, fontWeight = FontWeight.Medium,
            )
            Text(origem, color = if (followsClock && clockBpm != null) Verde else TextoSuave, fontSize = 12.sp)
        }
        Spacer(Modifier.width(12.dp))
        Footswitch("Tap", onTap, 62.dp)
    }
}

/** Carga do processador: quanto do tempo de cada bloco de áudio o app gasta. Acima de ~80%, risco de estalos. */
@Composable
private fun Carga(load: Float) {
    val pct = (load * 100).toInt()
    Text("Processador: $pct%", color = if (load > 0.8f) Vermelho else TextoSuave, fontSize = 13.sp)
    Spacer(Modifier.height(6.dp))
    Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFF14100D))) {
        Box(
            Modifier.fillMaxHeight().fillMaxWidth(load.coerceIn(0f, 1f)).clip(RoundedCornerShape(5.dp))
                .background(if (load > 0.8f) Vermelho else if (load > 0.5f) Ambar else Verde),
        )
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
