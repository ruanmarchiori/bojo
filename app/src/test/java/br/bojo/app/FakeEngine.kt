package br.bojo.app

import br.bojo.app.state.EngineLink

/**
 * Motor falso: anota o que recebeu. Índices dos knobs do Hall iguais aos do C++ (HallPedal.h);
 * os outros tipos têm som, mas nenhum knob conhecido.
 */
internal class FakeEngine(var running: Boolean = true) : EngineLink {
    val hallKeys = listOf("decay", "predelay", "mix", "tone", "mod", "size", "lowend", "mid")
    val withSound = setOf("hall", "ir", "plate", "delay")
    val log = mutableListOf<String>()
    override val isRunning get() = running
    override fun paramIndex(type: String, key: String) = if (type == "hall") hallKeys.indexOf(key) else -1
    private var n = 0
    override fun chainBegin() { log += "begin"; n = 0 }
    override fun chainAdd(type: String): Int {
        log += "add $type"
        return if (type in withSound) n++ else -1
    }
    override fun chainKeep(oldSlot: Int, type: String): Int {
        log += "keep $oldSlot $type"
        return n++
    }
    override fun chainParam(slot: Int, param: Int, value: Float) { log += "cp $slot $param $value" }
    override fun chainFlags(slot: Int, on: Boolean, persist: Boolean, freeze: Boolean) {
        log += "flags $slot $on $persist $freeze"
    }
    override fun chainCommit(): Boolean { log += "commit"; return running }
    override fun setParam(slot: Int, param: Int, value: Float): Boolean { log += "set $slot $param $value"; return true }
    override fun setFlag(slot: Int, flag: Int, value: Boolean): Boolean { log += "flag $slot $flag $value"; return true }
    var fileOk = true
    override fun chainFile(slot: Int, key: String, path: String): Boolean { log += "file $slot $key $path"; return fileOk }
}
