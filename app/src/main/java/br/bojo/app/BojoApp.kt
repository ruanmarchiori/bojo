package br.bojo.app

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import br.bojo.app.preset.Preset
import br.bojo.app.preset.PresetCodec
import br.bojo.app.preset.PresetLibrary
import br.bojo.app.state.BojoStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import kotlin.math.pow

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
        refreshList()
    }

    /** Grava o preset aberto. */
    fun save() {
        main.removeCallbacks(saveNow)
        try {
            library.write(currentFile, store.saved())
            prefs.edit().putString("atual", currentFile).apply()
            refreshList()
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
        val list = library.files()
        if (list.size < 2) return
        val i = list.indexOf(currentFile).coerceAtLeast(0)
        open(list[((i + delta) % list.size + list.size) % list.size])
    }

    fun open(file: String) {
        val p = library.read(file) ?: return
        if (file != currentFile) save()
        currentFile = file
        store.load(p)
        save()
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
