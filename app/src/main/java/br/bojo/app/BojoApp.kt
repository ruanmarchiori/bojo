package br.bojo.app

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import br.bojo.app.editor.EditorHost
import br.bojo.app.editor.EditorProtocol
import br.bojo.app.editor.EditorServer
import br.bojo.app.editor.isLocalAddress
import br.bojo.app.editor.APK_MAX_BYTES
import br.bojo.app.editor.ApkInfo
import br.bojo.app.editor.checarApk
import br.bojo.app.editor.pareceApk
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest
import br.bojo.app.foot.Acao
import br.bojo.app.foot.FootController
import br.bojo.app.foot.MidiConfig
import br.bojo.app.preset.Preset
import br.bojo.app.preset.PresetCodec
import br.bojo.app.preset.PresetLibrary
import br.bojo.app.state.BojoStore
import br.bojo.app.tempo.TapTempo
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import kotlin.math.pow

/** Editor no PC: ligado, endereços para abrir no navegador, código e quantos PCs estão conectados. */
data class EditorInfo(
    val ligado: Boolean = false,
    val enderecos: List<String> = emptyList(),
    val codigo: String = "",
    val conectados: Int = 0,
    val erro: String? = null,
)

/** Um preset da lista (para as setas do visor). */
data class PresetItem(val file: String, val name: String, val patch: Int?)

/**
 * O app inteiro. O estado do pedalboard mora aqui, fora da tela: na etapa 8 o editor no PC
 * vai usar o mesmo BojoStore.
 */
class BojoApp : Application() {
    lateinit var store: BojoStore
        private set
    lateinit var library: PresetLibrary
        private set

    private val main = Handler(Looper.getMainLooper())
    private val saveNow = Runnable { save() }
    private val prefs by lazy { getSharedPreferences("bojo", Context.MODE_PRIVATE) }

    /** Arquivo do preset que está aberto. */
    var currentFile: String = ""
        private set

    private val _presets = MutableStateFlow<List<PresetItem>>(emptyList())
    val presets: StateFlow<List<PresetItem>> = _presets.asStateFlow()

    /** Knobs Input e Output do rack, em dB (valem para todos os presets). */
    private val _gains = MutableStateFlow(0f to 0f)
    val gains: StateFlow<Pair<Float, Float>> = _gains.asStateFlow()

    /** MIDI: botões do pé e troca de patch da GP-180 (valem para todos os presets). */
    private val _midi = MutableStateFlow(MidiConfig.padrao())
    val midi: StateFlow<MidiConfig> = _midi.asStateFlow()
    val foot = FootController()

    /** Chamado quando outro preset abre: `fromGp` = foi a GP-180 que trocou (não mandar o patch de volta). */
    var onPresetOpened: ((Preset, fromGp: Boolean) -> Unit)? = null

    private val tapTempo = TapTempo()
    private val _tapMs = MutableStateFlow<Float?>(null)
    /** Último tempo do Tap (tela ou pé), em ms. */
    val tapMs: StateFlow<Float?> = _tapMs.asStateFlow()

    private val scope = MainScope()
    private val _irs = MutableStateFlow<List<String>>(emptyList())
    /** IRs importados ("Meus arquivos"), em ordem alfabética. */
    val irs: StateFlow<List<String>> = _irs.asStateFlow()

    fun refreshIrs() {
        _irs.value = irFiles()
    }

    /** Apaga um IR importado; os pedais deste preset que usavam ele voltam para o embutido. */
    fun deleteIr(name: String) {
        File(irDir, safeWavName(name)).delete()
        refreshIrs()
        store.preset.pedals.filter { it.files["ir"] == name }.forEach { store.setFile(it.id, "ir", "") }
    }

    // ---- editor no PC (etapa 8) ----

    private val editorHost = object : EditorHost {
        override val store get() = this@BojoApp.store
        override fun stepPreset(delta: Int) = this@BojoApp.stepPreset(delta)
        override fun openFile(file: String) = this@BojoApp.open(file)
        override fun saveAs(name: String) = this@BojoApp.saveAs(name)
        override fun import(p: Preset) = this@BojoApp.import(p)
        override fun tap() = this@BojoApp.tap()
        override fun deleteIr(name: String) = this@BojoApp.deleteIr(name)
    }
    private var editorServer: EditorServer? = null
    private val editorJobs = mutableListOf<Job>()
    private val editorHtml by lazy { assets.open("editor/index.html").bufferedReader().use { it.readText() } }
    private val _editor = MutableStateFlow(EditorInfo())
    val editor: StateFlow<EditorInfo> = _editor.asStateFlow()

    /** Liga o servidor do editor na rede local. */
    fun startEditor() {
        if (editorServer != null) return
        val s = EditorServer(
            editorHost,
            html = { editorHtml },
            stateText = { EditorProtocol.state(store, presets.value, irs.value, currentFile) },
            saveIr = { name, bytes -> saveWav(irDir, name, bytes).also { refreshIrs() } },
            receiveApk = { bytes -> receiveApk(bytes) },
        )
        if (!s.start()) {
            _editor.value = EditorInfo(erro = "Não deu para abrir o editor: as portas 8080 a 8089 estão ocupadas.")
            return
        }
        editorServer = s
        prefs.edit().putBoolean("editorLigado", true).apply()
        // Cada mudança no tablet vai para os editores (no máximo ~30 vezes por segundo).
        editorJobs += scope.launch {
            combine(store.state, presets, irs) { _, _, _ -> }.collect { s.publish(); delay(30) }
        }
        editorJobs += scope.launch { s.clients.collect { updateEditor() } }
        updateEditor()
    }

    fun stopEditor() {
        editorJobs.forEach { it.cancel() }
        editorJobs.clear()
        editorServer?.stop()
        editorServer = null
        _editor.value = EditorInfo()
        prefs.edit().putBoolean("editorLigado", false).apply()
    }

    /** Código novo: quem for parear depois precisa dele. */
    fun newEditorCode() {
        editorServer?.pairing?.renew()
        updateEditor()
    }

    /** Atualiza os endereços (a rede pode ter mudado). */
    fun updateEditor() {
        val s = editorServer ?: return
        _editor.value = EditorInfo(true, lanAddresses().map { "http://$it:${s.port}" }, s.pairing.code, s.clients.value)
    }

    private fun lanAddresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .mapNotNull { it.hostAddress }
            .filter { isLocalAddress(it) && !it.startsWith("127.") }
    }.getOrDefault(emptyList())

    /** Pasta dos IRs importados ("Meus arquivos"). */
    val irDir: File by lazy { File(filesDir, "irs").apply { mkdirs() } }

    /** Nomes dos IRs importados, em ordem alfabética. */
    fun irFiles(): List<String> =
        irDir.listFiles { f -> f.isFile && f.name.endsWith(".wav", ignoreCase = true) }
            ?.map { it.name }?.sortedBy { it.lowercase() } ?: emptyList()

    override fun onCreate() {
        super.onCreate()
        library = PresetLibrary(File(filesDir, "presets"))
        var file = prefs.getString("atual", null)?.takeIf { library.read(it) != null }
            ?: library.files().firstOrNull()
        val first = file == null
        if (file == null) file = library.newFile()
        currentFile = file
        val p = library.read(file) ?: PresetCodec.default()
        store = BojoStore(
            AudioEngine,
            p,
            filePath = { name -> if (name.isEmpty()) "" else File(irDir, name).absolutePath },
        )
        if (first) save()
        // Salva 0,4 s depois da última mudança (girar um knob gera muitas mudanças seguidas).
        store.onChanged = {
            main.removeCallbacks(saveNow)
            main.postDelayed(saveNow, 400)
        }
        store.missingKeys().takeIf { it.isNotEmpty() }?.let {
            Log.e("Bojo", "Knobs sem par no motor C++: $it")
        }
        _gains.value = prefs.getFloat("ganhoEntrada", 0f) to prefs.getFloat("ganhoSaida", 0f)
        _midi.value = prefs.getString("midi", null)?.let { MidiConfig.decode(it) } ?: MidiConfig.padrao()
        foot.botoes = _midi.value.botoes
        foot.onAprendeu = { setMidi(_midi.value.copy(botoes = foot.botoes)) }
        refreshList()
        refreshIrs()
        // Editor deixado ligado (por exemplo, antes de atualizar o app pelo próprio editor): volta ligado.
        if (prefs.getBoolean("editorLigado", false)) startEditor()
    }

    // ---- atualizar o app pelo editor no PC ----
    private val _update = MutableStateFlow<Pair<File, Long>?>(null)
    /** APK novo conferido (com a hora da chegada), esperando a tela abrir o instalador do Android. */
    val update: StateFlow<Pair<File, Long>?> = _update.asStateFlow()

    fun updateOpened() { _update.value = null }

    /** Guarda o APK mandado pelo PC, confere se é do Bojo com a mesma chave e pede a instalação. */
    fun receiveApk(bytes: ByteArray): String {
        if (bytes.size > APK_MAX_BYTES) error("Arquivo grande demais para ser o APK do Bojo.")
        if (!pareceApk(bytes)) error("Esse arquivo não é um APK.")
        val dir = File(cacheDir, "atualizacao").apply { mkdirs() }
        val tmp = File(dir, "novo.tmp")
        val apk = File(dir, "bojo-novo.apk")
        tmp.writeBytes(bytes)
        apk.delete()
        if (!tmp.renameTo(apk)) error("Não deu para guardar o APK no tablet.")
        val motivo = checarApk(apkInfo(packageArchiveInfo(apk)), apkInfo(installedInfo())!!)
        if (motivo != null) { apk.delete(); error(motivo) }
        _update.value = apk to System.nanoTime()
        return "APK recebido. No tablet, toque em Atualizar (na primeira vez, permita instalar apps do Bojo)."
    }

    @Suppress("DEPRECATION")
    private fun flags() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    private fun packageArchiveInfo(f: File): PackageInfo? = runCatching { packageManager.getPackageArchiveInfo(f.absolutePath, flags()) }.getOrNull()
    private fun installedInfo(): PackageInfo? = runCatching { packageManager.getPackageInfo(packageName, flags()) }.getOrNull()

    @Suppress("DEPRECATION")
    private fun apkInfo(p: PackageInfo?): ApkInfo? {
        p ?: return null
        val certs = if (Build.VERSION.SDK_INT >= 28) {
            p.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        } else p.signatures
        val sha = MessageDigest.getInstance("SHA-256")
        val signers = certs.orEmpty().filterNotNull().map { c -> sha.digest(c.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
        val version = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()
        return ApkInfo(p.packageName, version, signers)
    }

    /** Grava o preset aberto. */
    fun save() {
        main.removeCallbacks(saveNow)
        try {
            val p = store.saved()
            library.write(currentFile, p)
            prefs.edit().putString("atual", currentFile).apply()
            // Só relê a pasta se o nome ou o patch mudou (a ordem da lista depende deles).
            val item = PresetItem(currentFile, p.name, p.patch)
            if (_presets.value.firstOrNull { it.file == currentFile } != item) refreshList()
        } catch (e: Exception) {
            Log.e("Bojo", "Não foi possível salvar o preset", e)
        }
    }

    private fun refreshList() {
        _presets.value = library.files().mapNotNull { f ->
            if (f == currentFile) store.preset.let { PresetItem(f, it.name, it.patch) }
            else library.read(f)?.let { PresetItem(f, it.name, it.patch) }
        }
    }

    /** Preset anterior (-1) ou seguinte (+1) da lista, dando a volta. */
    fun stepPreset(delta: Int) {
        save()
        val list = _presets.value.map { it.file }
        if (list.size < 2) return
        val i = list.indexOf(currentFile).coerceAtLeast(0)
        open(list[((i + delta) % list.size + list.size) % list.size])
    }

    fun open(file: String, fromGp: Boolean = false) {
        val p = library.read(file) ?: return
        if (file != currentFile) save()
        currentFile = file
        store.load(p)
        save()
        onPresetOpened?.invoke(store.preset, fromGp)
    }

    /** A GP-180 trocou para o patch: abre o preset ligado a ele (se houver e não for o aberto). */
    fun openPatch(patch: Int) {
        if (store.preset.patch == patch) return
        val file = _presets.value.firstOrNull { it.patch == patch }?.file ?: return
        open(file, fromGp = true)
    }

    fun setMidi(c: MidiConfig) {
        _midi.value = c
        if (foot.botoes != c.botoes) foot.botoes = c.botoes
        prefs.edit().putString("midi", MidiConfig.encode(c)).apply()
    }

    /** Tap (tela ou pé): o tempo vai para todos os delays. */
    fun tap() {
        tapTempo.tap(System.nanoTime())?.let { ms ->
            _tapMs.value = ms
            store.setTempoMs(ms)
        }
    }

    /** Faz o que a pisada pede. */
    fun perform(a: Acao) {
        when (a) {
            Acao.Nada -> {}
            Acao.CenaAnterior -> store.stepScene(-1)
            Acao.CenaSeguinte -> store.stepScene(1)
            is Acao.Cena -> store.selectScene(a.n)
            Acao.PresetAnterior -> stepPreset(-1)
            Acao.PresetSeguinte -> stepPreset(1)
            is Acao.LigaDesliga -> store.togglePosition(a.posicao)
            Acao.Freeze -> store.toggleFreezeAll()
            Acao.Tap -> tap()
        }
    }

    /** Preset novo: cópia do atual com outro nome (o "Salvar como"). */
    fun saveAs(name: String) {
        save()
        val file = library.newFile()
        val p = store.saved().copy(name = name.trim().ifEmpty { "Preset novo" }, patch = null)
        library.write(file, p)
        open(file)
    }

    /** Apaga o preset aberto e abre o próximo. O último preset não é apagado. */
    fun deleteCurrent(): Boolean {
        val list = library.files()
        if (list.size < 2) return false
        val next = list[(list.indexOf(currentFile) + 1) % list.size]
        library.delete(currentFile)
        currentFile = next
        library.read(next)?.let { store.load(it) }
        save()
        refreshList()  // o apagado sai da lista
        return true
    }

    /** Coloca um preset vindo de arquivo na lista e abre. */
    fun import(p: Preset) {
        save()
        val file = library.newFile()
        library.write(file, p.copy(patch = null))
        open(file)
    }

    fun setGains(inDb: Float, outDb: Float) {
        _gains.value = inDb to outDb
        prefs.edit().putFloat("ganhoEntrada", inDb).putFloat("ganhoSaida", outDb).apply()
        applyGains()
    }

    fun applyGains() {
        val (i, o) = _gains.value
        AudioEngine.setGains(10f.pow(i / 20f), 10f.pow(o / 20f))
    }
}
