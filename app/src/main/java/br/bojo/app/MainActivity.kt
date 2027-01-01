package br.bojo.app

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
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
import br.bojo.app.foot.MidiEvent
import br.bojo.app.foot.PatchMidi
import br.bojo.app.preset.Preset
import br.bojo.app.preset.PresetCodec
import android.os.SystemClock
import br.bojo.app.state.BojoStore
import br.bojo.app.tempo.msToBpm
import br.bojo.app.tuner.Afinador
import br.bojo.app.tuner.Leitura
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
    private val notice = mutableStateOf<String?>(null)
    private var importFor: String? = null
    private lateinit var midi: MidiHub
    private val midiName = mutableStateOf<String?>(null)
    private val midiUi = mutableStateOf(MidiUi())
    private val found = mutableStateListOf<Pair<String, String>>()
    private val monitor = mutableStateListOf<String>()

    // Bluetooth (procurar o Chocolate): pede a permissão e, se der, começa a procurar.
    private val askBt = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.all { it }) scanBt() else notice.value = "Sem a permissão de Bluetooth o app não acha o Chocolate."
    }

    // "Importar IR": o usuário escolhe um WAV; o app guarda uma cópia na pasta de IRs.
    private val pickIr = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val pedalId = importFor
        if (uri != null && pedalId != null) importIr(uri, pedalId)
    }

    // Exportar o preset aberto num arquivo .json escolhido pelo usuário.
    private val exportPreset = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching {
            contentResolver.openOutputStream(uri)?.use { it.write(app.store.json().toByteArray()) }
        }.onSuccess { notice.value = "Preset exportado." }.onFailure { notice.value = "Não deu para exportar o preset." }
    }

    // Importar um preset de arquivo: entra na lista e abre.
    private val importPreset = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val p = runCatching {
            contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull()?.let { PresetCodec.decode(it) }
        if (p == null) notice.value = "Esse arquivo não é um preset do Bojo."
        else { app.import(p); notice.value = "Preset importado: ${p.name}" }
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
        app.refreshIrs()
        // Clock da GP-180: o tap da pedaleira comanda o tempo do delay.
        // Chocolate e GP-180: pisadas viram ações, a GP-180 pode trocar o preset.
        midi = MidiHub(this, onTempo = { bpm -> app.store.setClock(bpm) }, onEvent = { fonte, e -> onMidi(fonte, e) })
        midi.start()
        midi.connectBt(app.midi.value.chocolate)
        // Trocar de preset no app manda a GP-180 para o patch ligado a ele.
        app.onPresetOpened = { p, fromGp -> if (!fromGp) sendPatch(p) }

        // Celular: esconde as barras do sistema para sobrar altura (puxar da borda mostra de novo).
        if (resources.configuration.smallestScreenWidthDp < 600) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, window.decorView).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
        // APK novo chegou pelo editor no PC.
        lifecycleScope.launch { app.update.collect { pediuPermissaoInstalar = false; abrirAtualizacao() } }

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Ambar, background = Madeira, surface = Painel)) {
              // No celular deitado, o desenho do tablet encolhe por igual para caber; no tablet, nada muda.
              BoxWithConstraints(Modifier.fillMaxSize().background(Madeira).windowInsetsPadding(WindowInsets.displayCutout)) {
                val escala = escalaDaTela(maxWidth.value, maxHeight.value)
                val d = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(d.density * escala, d.fontScale)) {
                Tela(
                    app = app,
                    store = app.store,
                    device = device.value,
                    running = running.value,
                    hasMic = hasMic.value,
                    error = error.value,
                    irFiles = app.irs.collectAsState().value,
                    notice = notice.value,
                    onImportIr = { pedalId ->
                        importFor = pedalId
                        pickIr.launch(arrayOf("audio/wav", "audio/x-wav", "audio/vnd.wave", "audio/*"))
                    },
                    onDeleteIr = { name -> deleteIr(name) },
                    onExport = { exportPreset.launch(safeFileName(app.store.preset.name) + ".json") },
                    onImportPreset = { importPreset.launch(arrayOf("application/json", "text/*", "*/*")) },
                    onNotice = { notice.value = it },
                    midiName = midiName.value,
                    midiUi = midiUi.value,
                    found = found,
                    monitor = monitor,
                    onLearn = { i -> app.foot.aprender(i); midiUi.value = midiUi.value.copy(aprendendo = app.foot.aprendendo) },
                    onScan = { startScan() },
                    onConnect = { nome, addr ->
                        midi.stopScan()
                        found.clear()
                        app.setMidi(app.midi.value.copy(chocolate = addr, chocolateNome = nome))
                        midi.connectBt(addr)
                    },
                    onForget = {
                        app.setMidi(app.midi.value.copy(chocolate = null, chocolateNome = null))
                        midi.connectBt(null)
                    },
                    onSendPatch = {
                        val p = app.store.preset
                        notice.value = when {
                            p.patch == null -> "Este preset não tem patch da GP-180 (escolha em Salvar)."
                            sendPatch(p) -> "Patch ${p.patch} mandado para a GP-180."
                            else -> "Não deu para mandar: a GP-180 MIDI não está ligada."
                        }
                    },
                    onTick = {
                        running.value = AudioEngine.isRunning
                        checkDropped()
                        midiName.value = midi.deviceName
                        if (!midi.clockAlive() && app.store.state.value.clockBpm != null) app.store.setClock(null)
                        app.foot.poll(SystemClock.uptimeMillis()).forEach { app.perform(it) }
                        val ui = MidiUi(midi.btState, midi.btName, midi.scanning, app.foot.aprendendo)
                        if (ui != midiUi.value) midiUi.value = ui
                    },
                )
                }
              }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        abrirAtualizacao()
    }

    private var pediuPermissaoInstalar = false

    /** APK novo recebido pelo editor no PC: abre o instalador do Android (o toque em Atualizar é do usuário). */
    private fun abrirAtualizacao() {
        val apk = app.update.value?.first ?: return
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            // Só na primeira vez: o Android pede para permitir que o Bojo instale apps.
            if (!pediuPermissaoInstalar) {
                pediuPermissaoInstalar = true
                runCatching { startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) }
            }
            return
        }
        pediuPermissaoInstalar = false
        app.updateOpened()
        val uri = FileProvider.getUriForFile(this, "$packageName.arquivos", apk)
        runCatching {
            startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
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
            app.applyGains()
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
                app.refreshIrs()
                if (pedalId.isEmpty()) {
                    notice.value = "IR importado: $name"
                    return@onSuccess
                }
                app.store.setFile(pedalId, "ir", name)
                notice.value = if (pedalId in app.store.state.value.badFiles) {
                    "$name foi guardado, mas o formato não é aceito (use WAV PCM 16/24/32 bits ou float). Ficou o IR embutido."
                } else {
                    "IR importado: $name"
                }
            }.onFailure { notice.value = "Não deu para importar o IR: ${it.message}" }
        }
    }

    private fun deleteIr(name: String) {
        app.deleteIr(name)
        notice.value = "IR apagado: $name"
    }

    /** Uma mensagem MIDI (já na thread da tela). */
    private fun onMidi(fonte: String, e: MidiEvent) {
        monitor.add(0, (if (fonte == "bt") "Bluetooth" else "USB") + " · " + e.descricao())
        while (monitor.size > 8) monitor.removeAt(monitor.lastIndex)
        val cfg = app.midi.value
        if (fonte == "usb" && cfg.seguirGp) PatchMidi.lerPatch(cfg, e)?.let { app.openPatch(it) }
        app.foot.onEvent(fonte, e, SystemClock.uptimeMillis()).forEach { app.perform(it) }
        midiUi.value = midiUi.value.copy(aprendendo = app.foot.aprendendo)
    }

    /** Manda a GP-180 para o patch do preset. Falso se não tem patch ou a GP-180 não está ligada. */
    private fun sendPatch(p: Preset): Boolean {
        val msg = p.patch?.let { PatchMidi.mensagem(app.midi.value, it) } ?: return false
        return midi.sendUsb(msg)
    }

    private fun startScan() {
        if (!midi.btAvailable) { notice.value = "Este aparelho não tem Bluetooth MIDI."; return }
        val missing = midi.missingBtPermissions()
        if (missing.isNotEmpty()) askBt.launch(missing.toTypedArray()) else scanBt()
    }

    private fun scanBt() {
        if (!midi.btEnabled) { notice.value = "Ligue o Bluetooth do tablet."; return }
        found.clear()
        val ok = midi.scan { nome, addr -> if (found.none { it.second == addr }) found.add(nome to addr) }
        if (!ok) notice.value = "Não deu para procurar no Bluetooth."
        midiUi.value = midiUi.value.copy(scanning = midi.scanning)
        // Reconecta o aparelho salvo se a permissão acabou de chegar.
        midi.connectBt(app.midi.value.chocolate)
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

/** Nome de arquivo sem caracteres problemáticos. */
private fun safeFileName(name: String): String =
    name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").trim().ifEmpty { "preset" }.take(60)

/** Qual janela está aberta por cima do pedalboard. */
private sealed interface Janelas {
    data class Ajuste(val id: String) : Janelas
    data class Por(val at: Int) : Janelas
    data object Afinador : Janelas
    data object Arquivos : Janelas
    data object Salvar : Janelas
    data object Midi : Janelas
    data object Editor : Janelas
}

/** Estado do MIDI para a tela. */
data class MidiUi(
    val bt: MidiHub.Bt = MidiHub.Bt.DESLIGADO,
    val btName: String? = null,
    val scanning: Boolean = false,
    val aprendendo: Int? = null,
)

@Composable
private fun Tela(
    app: BojoApp,
    store: BojoStore,
    device: UsbAudio?,
    running: Boolean,
    hasMic: Boolean,
    error: String?,
    irFiles: List<String>,
    notice: String?,
    onImportIr: (pedalId: String) -> Unit,
    onDeleteIr: (String) -> Unit,
    onExport: () -> Unit,
    onImportPreset: () -> Unit,
    onNotice: (String?) -> Unit,
    midiName: String?,
    midiUi: MidiUi,
    found: List<Pair<String, String>>,
    monitor: List<String>,
    onLearn: (Int?) -> Unit,
    onScan: () -> Unit,
    onConnect: (String, String) -> Unit,
    onForget: () -> Unit,
    onSendPatch: () -> Unit,
    onTick: () -> Unit,
) {
    var inLevel by remember { mutableFloatStateOf(0f) }
    var outLevel by remember { mutableFloatStateOf(0f) }
    var cpu by remember { mutableFloatStateOf(0f) }
    var janela by remember { mutableStateOf<Janelas?>(null) }
    var leitura by remember { mutableStateOf<Leitura?>(null) }
    val tapMs by app.tapMs.collectAsState()
    val midiCfg by app.midi.collectAsState()
    val editorInfo by app.editor.collectAsState()
    val board by store.state.collectAsState()
    val gains by app.gains.collectAsState()
    val presets by app.presets.collectAsState()

    LaunchedEffect(Unit) {
        while (true) {
            onTick()
            // Medidores com queda suave.
            inLevel = max(AudioEngine.inputLevel(), inLevel * 0.85f)
            outLevel = max(AudioEngine.outputLevel(), outLevel * 0.85f)
            cpu = if (AudioEngine.isRunning) max(AudioEngine.cpuLoad(), cpu * 0.97f) else 0f
            delay(50)
        }
    }
    // Afinador: lê a nota 12 vezes por segundo só enquanto está aberto.
    LaunchedEffect(janela == Janelas.Afinador) {
        if (janela != Janelas.Afinador) return@LaunchedEffect
        var semNota = 0
        while (true) {
            val hz = withContext(Dispatchers.Default) { AudioEngine.tunerHz() }
            val nova = Afinador.ler(hz)
            if (nova != null) {
                semNota = 0
                val antes = leitura
                // Suaviza o ponteiro quando a nota não mudou.
                leitura = if (antes != null && antes.nota == nova.nota && antes.oitava == nova.oitava) {
                    nova.copy(cents = antes.cents * 0.6f + nova.cents * 0.4f)
                } else nova
            } else if (++semNota > 8) leitura = null
            delay(80)
        }
    }
    // Avisos somem depois de alguns segundos.
    LaunchedEffect(notice) {
        if (notice != null) { delay(6000); onNotice(null) }
    }

    val preset = board.preset
    val aviso = when {
        error != null -> error
        !hasMic -> "Permita o acesso ao áudio para o app ouvir a GP-180."
        device == null -> "Ligue a GP-180 no tablet pelo cabo USB-C."
        !running -> "Conectando o áudio da ${device.name}…"
        notice != null -> notice
        else -> null
    }
    val alerta = error != null || !hasMic || device == null || !running

    // Tempo mostrado na barra: o clock da GP-180, senão o primeiro delay, senão o último tap.
    val delayPedal = preset.pedals.firstOrNull { PedalCatalog.byType(it.type)?.tempoKey != null }
    val bpmText = run {
        val spec = delayPedal?.let { PedalCatalog.byType(it.type) }
        val follows = spec?.knob("sync")?.let { delayPedal.value(it) >= 0.5f } == true
        val ms = spec?.tempoKey?.let { spec.knob(it) }?.let { delayPedal.value(it) }
        val clock = board.clockBpm
        when {
            clock != null && (delayPedal == null || follows) -> String.format(ptBR, "%.1f · GP-180", clock)
            ms != null -> String.format(ptBR, "%.1f", msToBpm(ms))
            tapMs != null -> String.format(ptBR, "%.1f · tap", msToBpm(tapMs ?: 500f))
            else -> "—"
        }
    }
    val choco = when (midiUi.bt) {
        MidiHub.Bt.CONECTADO -> "Chocolate" to Verde
        MidiHub.Bt.CONECTANDO -> "Chocolate · procurando" to Ambar
        MidiHub.Bt.DESLIGADO -> (if (midiCfg.chocolate != null) "Chocolate desligado" else "MIDI · pé") to Color(0xFF6A5C52)
    }
    val gp = when {
        device == null -> "GP-180 desligada" to Vermelho
        running -> "GP-180" + (if (midiName != null) " · MIDI" else "") to Verde
        else -> "GP-180 · conectando" to Ambar
    }

    Box(Modifier.fillMaxSize().background(Madeira)) {
        Column(Modifier.fillMaxSize()) {
            Rack(
                preset = preset,
                scenes = remember(preset) { store.sceneNames() },
                gains = gains,
                inLevel = inLevel,
                outLevel = outLevel,
                onGains = { i, o -> app.setGains(i, o) },
                onPreset = { app.stepPreset(it) },
                onScene = { store.selectScene(it) },
            )
            Pedalboard(
                pedals = preset.pedals,
                frozen = board.frozen,
                aviso = aviso,
                alerta = alerta,
                onKnob = { id, k, v -> store.setKnob(id, k, v) },
                onToggle = { store.toggleOn(it) },
                onOpen = { janela = Janelas.Ajuste(it) },
                modifier = Modifier.weight(1f),
            )
            Cadeia(
                pedals = preset.pedals,
                onAdd = { janela = Janelas.Por(it) },
                onMove = { a, b -> store.movePedal(a, b) },
                onOpen = { janela = Janelas.Ajuste(it) },
            )
            BarraInferior(
                bpm = bpmText,
                gp = gp,
                cpu = cpu,
                onTuner = { janela = Janelas.Afinador },
                choco = choco,
                onMidi = { janela = Janelas.Midi },
                editor = when {
                    !editorInfo.ligado -> "Editor no PC" to null
                    editorInfo.conectados > 0 -> "Editor · PC ligado" to Verde
                    else -> "Editor · esperando" to Ambar
                },
                onEditor = { app.updateEditor(); janela = Janelas.Editor },
                onTap = { app.tap() },
                onFiles = { janela = Janelas.Arquivos },
                onSave = { janela = Janelas.Salvar },
            )
        }

        val fechar = { janela = null }
        when (val j = janela) {
            is Janelas.Ajuste -> {
                val pedal = preset.pedal(j.id)
                val spec = pedal?.let { PedalCatalog.byType(it.type) }
                if (pedal == null || spec == null) LaunchedEffect(j) { janela = null }
                else Sobre(fechar) {
                    Column(Modifier.fillMaxWidth(0.9f).fillMaxHeight(0.92f)) {
                        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Botao("Remover da cadeia", onClick = { store.removePedal(pedal.id); janela = null }, cor = Vermelho)
                            Spacer(Modifier.weight(1f))
                            Botao("Fechar ✕", onClick = fechar)
                        }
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
                                                onTap = { app.tap() },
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
            is Janelas.Por -> Sobre(fechar) {
                ListaPedais(onPick = { type ->
                    val id = store.addPedal(type, j.at)
                    janela = id?.let { Janelas.Ajuste(it) }
                }, onClose = fechar)
            }
            Janelas.Afinador -> Sobre(fechar) { AfinadorView(leitura, fechar) }
            Janelas.Arquivos -> Sobre(fechar) {
                ArquivosView(
                    irs = irFiles,
                    onImportIr = { onImportIr("") },
                    onDeleteIr = onDeleteIr,
                    onExport = onExport,
                    onImportPreset = { janela = null; onImportPreset() },
                    onClose = fechar,
                )
            }
            Janelas.Salvar -> Sobre(fechar) {
                SalvarView(
                    preset = preset,
                    canDelete = presets.size > 1,
                    onRename = { store.setName(it); onNotice("Nome salvo.") },
                    onPatch = { store.setPatch(it); onNotice(if (it == null) "Sem patch da GP-180." else "Ligado ao patch $it da GP-180.") },
                    onSaveAs = { app.saveAs(it); janela = null; onNotice("Preset novo salvo.") },
                    onDelete = { app.deleteCurrent(); janela = null },
                    onClose = fechar,
                )
            }
            Janelas.Midi -> Sobre({ onLearn(null); janela = null }) {
                MidiView(
                    cfg = midiCfg,
                    pedals = preset.pedals,
                    aprendendo = midiUi.aprendendo,
                    bt = midiUi.bt,
                    btName = midiUi.btName,
                    scanning = midiUi.scanning,
                    found = found,
                    usbName = midiName,
                    monitor = monitor,
                    onCfg = { app.setMidi(it) },
                    onLearn = onLearn,
                    onScan = onScan,
                    onConnect = onConnect,
                    onForget = onForget,
                    onSendPatch = onSendPatch,
                    onClose = { onLearn(null); janela = null },
                )
            }
            Janelas.Editor -> Sobre(fechar) {
                EditorView(
                    info = editorInfo,
                    onToggle = { if (it) app.startEditor() else app.stopEditor() },
                    onNewCode = { app.newEditorCode() },
                    onClose = fechar,
                )
            }
            null -> {}
        }
    }
}

private val ptBR: java.util.Locale = java.util.Locale.forLanguageTag("pt-BR")
