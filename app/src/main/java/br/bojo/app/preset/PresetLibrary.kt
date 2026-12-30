package br.bojo.app.preset

import java.io.File

/**
 * Os presets salvos no aparelho, um arquivo JSON por preset, na pasta de presets.
 * A ordem da lista segue o patch da GP-180 (os sem patch vão para o fim, pelo nome).
 */
class PresetLibrary(private val dir: File) {
    init {
        dir.mkdirs()
    }

    /** Nomes dos arquivos dos presets válidos, na ordem da lista. */
    fun files(): List<String> =
        (dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray())
            .mapNotNull { f -> read(f.name)?.let { f.name to it } }
            .sortedWith(compareBy({ it.second.patch ?: Int.MAX_VALUE }, { it.second.name.lowercase() }, { it.first }))
            .map { it.first }

    fun read(file: String): Preset? =
        runCatching { File(dir, file).readText() }.getOrNull()?.let { PresetCodec.decode(it) }

    /** Grava num arquivo temporário e troca: nunca fica um preset pela metade. */
    fun write(file: String, p: Preset) {
        val dest = File(dir, file)
        val tmp = File(dir, "$file.tmp")
        tmp.writeText(PresetCodec.encode(p))
        if (!tmp.renameTo(dest)) {
            dest.delete()
            tmp.renameTo(dest)
        }
    }

    fun delete(file: String) {
        File(dir, file).delete()
    }

    /** Nome de arquivo ainda não usado. */
    fun newFile(): String {
        var n = 1
        while (File(dir, "preset-$n.json").exists()) n++
        return "preset-$n.json"
    }
}
