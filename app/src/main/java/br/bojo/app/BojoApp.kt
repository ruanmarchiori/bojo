package br.bojo.app

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.util.Log
import br.bojo.app.preset.PresetCodec
import br.bojo.app.state.BojoStore
import java.io.File

/**
 * O app inteiro. O estado do pedalboard mora aqui, fora da tela: na etapa 8 o editor no PC
 * vai usar o mesmo BojoStore.
 */
class BojoApp : Application() {
    lateinit var store: BojoStore
        private set

    private val main = Handler(Looper.getMainLooper())
    private val saveNow = Runnable { save() }
    private val presetFile by lazy { File(filesDir, "presets/atual.json") }

    /** Pasta dos IRs importados ("Meus arquivos"). */
    val irDir: File by lazy { File(filesDir, "irs").apply { mkdirs() } }

    /** Nomes dos IRs importados, em ordem alfabética. */
    fun irFiles(): List<String> =
        irDir.listFiles { f -> f.isFile && f.name.endsWith(".wav", ignoreCase = true) }
            ?.map { it.name }?.sortedBy { it.lowercase() } ?: emptyList()

    override fun onCreate() {
        super.onCreate()
        val saved = runCatching { presetFile.readText() }.getOrNull()?.let { PresetCodec.decode(it) }
        store = BojoStore(
            AudioEngine,
            saved?.let { PresetCodec.withCatalog(it) } ?: PresetCodec.default(),
            filePath = { name -> if (name.isEmpty()) "" else File(irDir, name).absolutePath },
        )
        // Salva 0,4 s depois da última mudança (girar um knob gera muitas mudanças seguidas).
        store.onChanged = {
            main.removeCallbacks(saveNow)
            main.postDelayed(saveNow, 400)
        }
        store.missingKeys().takeIf { it.isNotEmpty() }?.let {
            Log.e("Bojo", "Knobs sem par no motor C++: $it")
        }
    }

    /** Grava o preset atual. Escreve num arquivo temporário e troca: nunca fica um preset pela metade. */
    fun save() {
        main.removeCallbacks(saveNow)
        try {
            presetFile.parentFile?.mkdirs()
            val tmp = File(presetFile.parentFile, "atual.json.tmp")
            tmp.writeText(store.json())
            if (!tmp.renameTo(presetFile)) {
                presetFile.delete()
                tmp.renameTo(presetFile)
            }
        } catch (e: Exception) {
            Log.e("Bojo", "Não foi possível salvar o preset", e)
        }
    }
}
