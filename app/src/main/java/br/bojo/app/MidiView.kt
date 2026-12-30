package br.bojo.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.bojo.app.foot.Acao
import br.bojo.app.foot.BotaoPe
import br.bojo.app.foot.MidiConfig
import br.bojo.app.pedals.PedalCatalog
import br.bojo.app.preset.PedalState
import br.bojo.app.preset.Preset

/** Nome da ação para a tela. */
fun rotulo(a: Acao?, pedals: List<PedalState>): String = when (a) {
    null, Acao.Nada -> "nada"
    Acao.CenaAnterior -> "cena anterior"
    Acao.CenaSeguinte -> "próxima cena"
    is Acao.Cena -> "cena " + Preset.SCENES.getOrElse(a.n) { '?' }
    Acao.PresetAnterior -> "preset anterior"
    Acao.PresetSeguinte -> "próximo preset"
    is Acao.LigaDesliga -> "liga/desliga o pedal ${a.posicao + 1}" +
        (pedals.getOrNull(a.posicao)?.let { p -> " (" + (PedalCatalog.byType(p.type)?.name ?: p.type) + ")" } ?: "")
    Acao.Freeze -> "Freeze"
    Acao.Tap -> "Tap"
}

private fun acoes(pedals: List<PedalState>): List<Acao> =
    listOf(Acao.CenaAnterior, Acao.CenaSeguinte) + (0..7).map { Acao.Cena(it) } +
        listOf(Acao.PresetAnterior, Acao.PresetSeguinte) +
        (0 until maxOf(pedals.size, 4)).map { Acao.LigaDesliga(it) } +
        listOf(Acao.Freeze, Acao.Tap)

/**
 * Janela de MIDI: o Chocolate (Bluetooth), os botões do pé com "Aprender", a troca de patch
 * da GP-180 e um monitor do que chega pelo MIDI.
 */
@Composable
fun MidiView(
    cfg: MidiConfig,
    pedals: List<PedalState>,
    aprendendo: Int?,
    bt: MidiHub.Bt,
    btName: String?,
    scanning: Boolean,
    found: List<Pair<String, String>>,
    usbName: String?,
    monitor: List<String>,
    onCfg: (MidiConfig) -> Unit,
    onLearn: (Int?) -> Unit,
    onScan: () -> Unit,
    onConnect: (nome: String, endereco: String) -> Unit,
    onForget: () -> Unit,
    onSendPatch: () -> Unit,
    onClose: () -> Unit,
) {
    Column(
        Modifier.widthIn(max = 980.dp).fillMaxWidth(0.94f).fillMaxHeight(0.94f).clip(RoundedCornerShape(18.dp))
            .background(Painel).verticalScroll(rememberScrollState()).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Controle pelo pé (MIDI)", color = TextoClaro, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Botao("Fechar ✕", onClick = onClose)
        }

        // ---- Chocolate ----
        Titulo("M-Vave Chocolate (Bluetooth)")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val (txt, cor) = when {
                bt == MidiHub.Bt.CONECTADO -> "Conectado: ${btName ?: cfg.chocolateNome ?: "Chocolate"}" to Verde
                bt == MidiHub.Bt.CONECTANDO -> "Procurando ${cfg.chocolateNome ?: "o Chocolate"}… (ligue o Chocolate)" to Ambar
                cfg.chocolate != null -> "${cfg.chocolateNome ?: "Chocolate"} desligado; o app conecta sozinho quando ele ligar" to TextoSuave
                else -> "Nenhum aparelho escolhido" to TextoSuave
            }
            Box(Modifier.size(10.dp).clip(CircleShape).background(cor))
            Text(txt, color = TextoClaro, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Botao(if (scanning) "Procurando…" else "Procurar", onClick = if (scanning) null else onScan)
            if (cfg.chocolate != null) Botao("Esquecer", onClick = onForget)
        }
        if (scanning || found.isNotEmpty()) {
            if (found.isEmpty()) Text("Ligue o Chocolate perto do tablet…", color = TextoSuave, fontSize = 13.sp)
            found.forEach { (nome, addr) ->
                Item(nome, "toque para conectar · $addr", cor = Ambar) { onConnect(nome, addr) }
            }
        }

        // ---- botões ----
        Titulo("Botões do pé")
        Text(
            "Toque em “Aprender” e pise no botão do Chocolate (ou da GP-180). Segurar o botão faz a segunda ação.",
            color = TextoSuave, fontSize = 13.sp,
        )
        cfg.botoes.forEachIndexed { i, b ->
            LinhaBotao(
                b, pedals, aprendendo == i,
                onLearn = { onLearn(if (aprendendo == i) null else i) },
                onChange = { nb -> onCfg(cfg.copy(botoes = cfg.botoes.toMutableList().also { it[i] = nb })) },
                onRemove = { onCfg(cfg.copy(botoes = cfg.botoes.filterIndexed { k, _ -> k != i })) },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (cfg.botoes.size < 12) Botao("+ Botão", onClick = {
                onCfg(cfg.copy(botoes = cfg.botoes + BotaoPe(nome = ('A' + cfg.botoes.size).toString(), apertar = Acao.CenaSeguinte)))
            })
            Botao("Voltar ao mapa inicial", onClick = { onCfg(cfg.copy(botoes = MidiConfig.padrao().botoes)) })
        }

        // ---- GP-180 ----
        Titulo("Troca de patch da GP-180 (USB)")
        Text(
            if (usbName != null) "Ligada: $usbName" else "GP-180 MIDI não encontrada (ligue o cabo USB-C).",
            color = if (usbName != null) Verde else TextoSuave, fontSize = 13.sp,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Mensagem:", color = TextoClaro, fontSize = 14.sp)
            Chip("Program Change", cfg.patchModo == MidiConfig.PATCH_PC) { onCfg(cfg.copy(patchModo = MidiConfig.PATCH_PC)) }
            Chip("CC", cfg.patchModo == MidiConfig.PATCH_CC) { onCfg(cfg.copy(patchModo = MidiConfig.PATCH_CC)) }
            Chip("Desligado", cfg.patchModo == MidiConfig.PATCH_OFF) { onCfg(cfg.copy(patchModo = MidiConfig.PATCH_OFF)) }
        }
        if (cfg.patchModo != MidiConfig.PATCH_OFF) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Passo("Canal", cfg.patchCanal, 1, 16) { onCfg(cfg.copy(patchCanal = it)) }
                if (cfg.patchModo == MidiConfig.PATCH_CC) Passo("Número do CC", cfg.patchCc, 0, 127) { onCfg(cfg.copy(patchCc = it)) }
            }
            Chave("O patch 1 é o valor 0 na mensagem", cfg.patchDe1) { onCfg(cfg.copy(patchDe1 = it)) }
            Chave("Trocar de patch na GP-180 abre o preset ligado a ele", cfg.seguirGp) { onCfg(cfg.copy(seguirGp = it)) }
            Text(
                "Trocar de preset no app (setas ou pé) manda a GP-180 para o patch ligado ao preset (em “Salvar”).",
                color = TextoSuave, fontSize = 12.sp,
            )
            Botao("Mandar agora o patch deste preset", onClick = onSendPatch)
        }

        // ---- monitor ----
        Titulo("O que chega pelo MIDI")
        if (monitor.isEmpty()) Text("Nada ainda. Pise num botão ou troque de patch na GP-180.", color = TextoSuave, fontSize = 13.sp)
        monitor.forEach { Text(it, color = Gelo, fontSize = 13.sp) }
    }
}

@Composable
private fun Titulo(t: String) {
    Spacer(Modifier.height(8.dp))
    Text(t, color = Ambar, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun LinhaBotao(
    b: BotaoPe,
    pedals: List<PedalState>,
    learning: Boolean,
    onLearn: () -> Unit,
    onChange: (BotaoPe) -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0x22000000)).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(b.nome, color = TextoClaro, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(28.dp))
        Column(Modifier.width(220.dp)) {
            Text(
                if (learning) "Pise no botão…" else b.disparo?.descricao() ?: "ainda não aprendido",
                color = if (learning) Ambar else if (b.disparo != null) TextoClaro else TextoSuave,
                fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Botao(if (learning) "Cancelar" else "Aprender", onClick = onLearn, destaque = learning)
        Text("apertar:", color = TextoSuave, fontSize = 12.sp)
        EscolhaAcao(b.apertar, pedals, permiteNada = false) { onChange(b.copy(apertar = it ?: Acao.Nada)) }
        Text("segurar:", color = TextoSuave, fontSize = 12.sp)
        EscolhaAcao(b.segurar, pedals, permiteNada = true) { onChange(b.copy(segurar = it)) }
        Spacer(Modifier.weight(1f))
        Text(
            "✕", color = Vermelho, fontSize = 16.sp,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onRemove).padding(6.dp),
        )
    }
}

@Composable
private fun EscolhaAcao(atual: Acao?, pedals: List<PedalState>, permiteNada: Boolean, onPick: (Acao?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Text(
            rotulo(atual, pedals) + " ▾", color = Gelo, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 190.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x33000000))
                .clickable { open = true }.padding(horizontal = 10.dp, vertical = 8.dp),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (permiteNada) DropdownMenuItem(text = { Text("nada") }, onClick = { open = false; onPick(null) })
            acoes(pedals).forEach { a ->
                DropdownMenuItem(text = { Text(rotulo(a, pedals)) }, onClick = { open = false; onPick(a) })
            }
        }
    }
}

@Composable
private fun Chip(t: String, sel: Boolean, onClick: () -> Unit) = Botao(t, onClick = onClick, destaque = sel)

@Composable
private fun Passo(rotulo: String, v: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("$rotulo:", color = TextoClaro, fontSize = 14.sp)
        Botao("−", onClick = { onChange((v - 1).coerceIn(min, max)) }, width = 44.dp)
        Text("$v", color = Gelo, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.widthIn(min = 32.dp))
        Botao("+", onClick = { onChange((v + 1).coerceIn(min, max)) }, width = 44.dp)
    }
}

@Composable
private fun Chave(t: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(
            checked = on, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Madeira, checkedTrackColor = Ambar),
        )
        Spacer(Modifier.width(10.dp))
        Text(t, color = TextoClaro, fontSize = 14.sp)
    }
}
