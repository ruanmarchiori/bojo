package br.bojo.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import br.bojo.app.pedals.Curve
import br.bojo.app.pedals.KnobSpec
import br.bojo.app.pedals.PedalCatalog
import br.bojo.app.pedals.PedalSpec
import br.bojo.app.pedals.Section
import br.bojo.app.pedals.Unidade
import br.bojo.app.preset.PedalState
import br.bojo.app.preset.Preset
import br.bojo.app.tempo.msToBpm
import br.bojo.app.tuner.Leitura
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt

private val ptBR: Locale = Locale.forLanguageTag("pt-BR")
private val LedVermelho = Color(0xFFFF6A4A)
private val Lcd = Color(0xFFF2B45C)

/** Knobs Input e Output do rack, em dB. */
val GainInSpec = KnobSpec("in", "Input", -24f, 12f, 0f, Unidade.DB, Section.FIXED, Curve.LINEAR)
val GainOutSpec = KnobSpec("out", "Output", -24f, 12f, 0f, Unidade.DB, Section.FIXED, Curve.LINEAR)

// ------------------------------------------------------------------ rack

/** Rack fixo no topo: Input, medidores, Output, visor do preset e cenas A–H. */
@Composable
fun Rack(
    preset: Preset,
    scenes: Set<String>,
    gains: Pair<Float, Float>,
    inLevel: Float,
    outLevel: Float,
    onGains: (Float, Float) -> Unit,
    onPreset: (delta: Int) -> Unit,
    onScene: (Int) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(104.dp)
            .background(Brush.verticalGradient(listOf(Color(0xFF3A3532), Color(0xFF232020), Color(0xFF1A1717))))
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Bojo", color = Ambar, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
        Knob(GainInSpec, gains.first, { onGains(it, gains.second) }, 50.dp, Verde, compact = true)
        Column(Modifier.width(130.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("ENTRADA", color = TextoSuave, fontSize = 10.sp, letterSpacing = 1.sp)
            Barra(inLevel)
            Text("SAÍDA", color = TextoSuave, fontSize = 10.sp, letterSpacing = 1.sp)
            Barra(outLevel)
        }
        Knob(GainOutSpec, gains.second, { onGains(gains.first, it) }, 50.dp, Verde, compact = true)
        Spacer(Modifier.width(4.dp))
        Seta("‹") { onPreset(-1) }
        Column(
            Modifier.width(260.dp).height(62.dp).clip(RoundedCornerShape(8.dp))
                .background(Brush.radialGradient(listOf(Color(0xFF2B1D0F), Color(0xFF120C07))))
                .border(2.dp, Color(0xFF0A0705), RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                preset.name, color = Lcd, fontSize = 21.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                (preset.patch?.let { "PATCH GP-180: $it" } ?: "SEM PATCH DA GP-180") + " · CENA " + Preset.SCENES[preset.scene],
                color = Color(0xFFB9894A), fontSize = 11.sp, letterSpacing = 1.sp,
            )
        }
        Seta("›") { onPreset(+1) }
        Spacer(Modifier.weight(1f))
        Column {
            Text("CENAS", color = TextoSuave, fontSize = 10.sp, letterSpacing = 2.sp)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Preset.SCENES.forEachIndexed { i, l ->
                    val sel = i == preset.scene
                    val exists = l.toString() in scenes
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(8.dp))
                            .background(
                                if (sel) Brush.verticalGradient(listOf(Color(0xFFF0BD75), Ambar))
                                else Brush.verticalGradient(listOf(Color(0xFF3D3734), Color(0xFF24201E))),
                            )
                            .border(1.dp, if (sel) Color(0xFFF6D29C) else Color(0xFF4A423E), RoundedCornerShape(8.dp))
                            .clickable { onScene(i) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            l.toString(), fontWeight = FontWeight.Bold, fontSize = 16.sp,
                            color = when {
                                sel -> Madeira
                                exists -> TextoClaro
                                else -> TextoSuave.copy(alpha = 0.5f)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Seta(t: String, onClick: () -> Unit) {
    Box(
        Modifier.size(width = 38.dp, height = 56.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF151211))
            .border(1.dp, Color(0xFF3A3330), RoundedCornerShape(8.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(t, color = Ambar, fontSize = 26.sp) }
}

/** Medidor em dB (-60 a 0): verde, amarelo perto do topo, vermelho no limite. */
@Composable
private fun Barra(nivel: Float) {
    val db = if (nivel > 0.000_001f) 20 * log10(nivel) else -60f
    val frac = ((db + 60f) / 60f).coerceIn(0f, 1f)
    Box(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFF0E0C0B))) {
        Box(
            Modifier.fillMaxHeight().fillMaxWidth(frac).clip(RoundedCornerShape(5.dp))
                .background(if (db > -3f) Vermelho else if (db > -9f) Color(0xFFE8C34F) else Verde),
        )
    }
}

// ------------------------------------------------------------------ pedalboard

/** Pedalboard sobre madeira: os pedais lado a lado, na ordem da cadeia. */
@Composable
fun Pedalboard(
    pedals: List<PedalState>,
    frozen: Set<String>,
    aviso: String?,
    alerta: Boolean,
    onKnob: (id: String, key: String, v: Float) -> Unit,
    onToggle: (String) -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xFF5B3A22), Color(0xFF4A2E1A), Color(0xFF3E2615))))
            .drawBehind {
                // Tábuas e veios da madeira.
                val plank = 150.dp.toPx()
                var x = plank
                while (x < size.width) {
                    drawLine(Color(0x30000000), Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                    x += plank
                }
                var y = 0f
                while (y < size.height) {
                    drawLine(Color(0x08FFFFFF), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                    y += 9.dp.toPx()
                }
            },
    ) {
        Row(
            Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).padding(horizontal = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            if (pedals.isEmpty()) {
                Text("Nenhum pedal. Toque no + da cadeia, embaixo, para pôr um.", color = TextoClaro, fontSize = 16.sp)
            }
            pedals.forEach { p ->
                val spec = PedalCatalog.byType(p.type)
                key(p.id) {
                    if (spec != null) {
                        PedalCard(spec, p, p.id in frozen, { k, v -> onKnob(p.id, k, v) }, { onToggle(p.id) }, { onOpen(p.id) })
                    } else {
                        Desconhecido(p.type)
                    }
                }
            }
        }
        if (aviso != null) {
            Text(
                aviso, color = if (alerta) Vermelho else Color(0xC0F3E9DC), fontSize = 13.sp,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 28.dp, bottom = 8.dp)
                    .clip(RoundedCornerShape(6.dp)).background(Color(0x66000000)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

/** Um pedal desenhado: nome, LED, os 4 primeiros knobs e o footswitch. Tocar no corpo abre o ajuste fino. */
@Composable
private fun PedalCard(
    spec: PedalSpec,
    state: PedalState,
    frozen: Boolean,
    onKnob: (String, Float) -> Unit,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    // Na face: os knobs mais usados (o pre-delay fica no ajuste fino).
    val face = (spec.section(Section.FIXED) + spec.section(Section.OWN)).filter { it.key != "predelay" }.take(4)
    Box(
        Modifier.size(width = 172.dp, height = 268.dp)
            .graphicsLayer { shadowElevation = 14.dp.toPx(); this.shape = shape; clip = false }
            .clip(shape)
            .background(Brush.linearGradient(listOf(Color(spec.colorTop), Color(spec.colorBottom))))
            .border(2.dp, Color(0xFF0E1113), shape)
            .clickable(onClick = onOpen)
            .padding(12.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    spec.name.uppercase(), color = TextoClaro, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Led(state.on || frozen, if (frozen) Gelo else LedVermelho, 9.dp)
            }
            Spacer(Modifier.height(4.dp))
            face.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    row.forEach { k -> Knob(k, state.value(k), { onKnob(k.key, it) }, 46.dp, Ambar, compact = true) }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
        Text("BOJO", color = Color(0x40FFFFFF), fontSize = 9.sp, letterSpacing = 3.sp, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 58.dp))
        Box(
            Modifier.align(Alignment.BottomCenter).size(50.dp).clip(CircleShape)
                .background(Brush.radialGradient(listOf(Color(0xFFECE8E2), Color(0xFF8C8680), Color(0xFF4E4945))))
                .border(3.dp, Color(0xFF1A1512), CircleShape)
                .clickable(onClick = onToggle),
        )
    }
}

@Composable
private fun Desconhecido(type: String) {
    Box(
        Modifier.size(width = 172.dp, height = 268.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x55000000)).padding(12.dp),
        contentAlignment = Alignment.Center,
    ) { Text("“$type”\nde uma versão mais nova do app", color = TextoSuave, fontSize = 13.sp) }
}

// ------------------------------------------------------------------ cadeia

private val ChipW = 112.dp
private val PlusW = 28.dp
private val Gap = 6.dp

/**
 * Faixa da cadeia: miniaturas na ordem do som, com "+" entre elas. Segurar e arrastar uma
 * miniatura muda a ordem; tocar abre o ajuste fino.
 */
@Composable
fun Cadeia(
    pedals: List<PedalState>,
    onAdd: (at: Int) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
    onOpen: (String) -> Unit,
) {
    val step = with(LocalDensity.current) { (ChipW + PlusW + Gap * 2).toPx() }
    var dragging by remember { mutableStateOf<String?>(null) }
    var dx by remember { mutableFloatStateOf(0f) }
    val order by rememberUpdatedState(pedals)
    Row(
        Modifier.fillMaxWidth().height(74.dp)
            .background(Brush.verticalGradient(listOf(Color(0xFF211B17), Color(0xFF191411))))
            .horizontalScroll(rememberScrollState(), enabled = dragging == null)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Gap),
    ) {
        Text("CADEIA", color = TextoSuave, fontSize = 10.sp, letterSpacing = 2.sp, modifier = Modifier.padding(end = 8.dp))
        Mais { onAdd(0) }
        pedals.forEachIndexed { i, p ->
            val spec = PedalCatalog.byType(p.type)
            val me = dragging == p.id
            key(p.id) {
                Row(
                    Modifier.zIndex(if (me) 1f else 0f)
                        .graphicsLayer { translationX = if (me) dx else 0f; scaleX = if (me) 1.06f else 1f; scaleY = scaleX }
                        .size(width = ChipW, height = 48.dp).clip(RoundedCornerShape(9.dp))
                        .background(
                            if (spec != null) Brush.verticalGradient(listOf(Color(spec.colorTop), Color(spec.colorBottom)))
                            else Brush.verticalGradient(listOf(Painel, Painel)),
                        )
                        .border(2.dp, if (me) Ambar else Color(0x66000000), RoundedCornerShape(9.dp))
                        .pointerInput(p.id) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { dragging = p.id; dx = 0f },
                                onDragEnd = {
                                    val from = order.indexOfFirst { it.id == p.id }
                                    val to = (from + (dx / step).roundToInt()).coerceIn(0, order.size - 1)
                                    dragging = null
                                    dx = 0f
                                    if (from >= 0 && to != from) onMove(from, to)
                                },
                                onDragCancel = { dragging = null; dx = 0f },
                            ) { c, d -> c.consume(); dx += d.x }
                        }
                        .clickable { onOpen(p.id) }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Led(p.on, LedVermelho, 5.dp)
                    Spacer(Modifier.width(4.dp))
                    Text(spec?.name ?: p.type, color = TextoClaro, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Mais { onAdd(i + 1) }
        }
        Text("segure e arraste para mudar a ordem · + põe um pedal", color = Color(0xFF7D6F64), fontSize = 11.sp, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun Mais(onClick: () -> Unit) {
    Box(
        Modifier.size(PlusW).clip(CircleShape).border(2.dp, Color(0xFF6A5C52), CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text("+", color = Color(0xFFA8998C), fontSize = 17.sp) }
}

// ------------------------------------------------------------------ barra inferior

@Composable
fun BarraInferior(
    bpm: String,
    gp: Pair<String, Color>,
    cpu: Float,
    choco: Pair<String, Color>,
    onMidi: () -> Unit,
    editor: Pair<String, Color?>,
    onEditor: () -> Unit,
    onTuner: () -> Unit,
    onTap: () -> Unit,
    onFiles: () -> Unit,
    onSave: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(58.dp).background(Color(0xFF120E0C)).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // A parte da esquerda rola de lado quando a tela é estreita (celular); a da direita fica sempre à vista.
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Botao("Afinador", onClick = onTuner)
            Botao("Tap", onClick = onTap, width = 84.dp)
            Botao("♩ $bpm")
            Botao(gp.first, dot = gp.second)
            Botao(choco.first, dot = choco.second, onClick = onMidi)
            Spacer(Modifier.width(8.dp))
            val pct = (cpu * 100).roundToInt()
            Text(
                "Processador $pct%", fontSize = 12.sp, maxLines = 1,
                color = if (cpu > 0.8f) Vermelho else if (cpu > 0.5f) Ambar else TextoSuave,
            )
        }
        Botao(editor.first, dot = editor.second, onClick = onEditor)
        Botao("Meus arquivos", onClick = onFiles)
        Botao("Salvar", onClick = onSave, destaque = true)
    }
}

@Composable
fun Botao(
    text: String,
    onClick: (() -> Unit)? = null,
    dot: Color? = null,
    destaque: Boolean = false,
    width: Dp? = null,
    cor: Color = TextoClaro,
) {
    Row(
        Modifier.height(40.dp).let { if (width != null) it.width(width) else it }
            .clip(RoundedCornerShape(9.dp))
            .background(if (destaque) Ambar else Color(0xFF241D19))
            .border(1.dp, if (destaque) Ambar else Color(0xFF3B322C), RoundedCornerShape(9.dp))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (dot != null) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text, fontSize = 14.sp, maxLines = 1,
            color = if (destaque) Madeira else cor,
            fontWeight = if (destaque) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

// ------------------------------------------------------------------ sobreposições

/** Fundo escuro por cima da tela; tocar fora do conteúdo fecha. */
@Composable
fun Sobre(onClose: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color(0xB0000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        // O conteúdo engole os toques (não fecha ao tocar dentro).
        Box(Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}) {
            content()
        }
    }
}

/** Painel simples (lista, salvar, arquivos). */
@Composable
fun Janela(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.widthIn(min = 460.dp, max = 640.dp).heightIn(max = 620.dp).clip(RoundedCornerShape(18.dp)).background(Painel)
            .verticalScroll(rememberScrollState()).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = TextoClaro, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(
                "Fechar ✕", color = Ambar, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClose).padding(8.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        content()
    }
}

@Composable
fun Item(text: String, sub: String? = null, cor: Color = TextoClaro, swatch: Pair<Long, Long>? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (swatch != null) {
            Box(
                Modifier.size(30.dp).clip(RoundedCornerShape(7.dp))
                    .background(Brush.verticalGradient(listOf(Color(swatch.first), Color(swatch.second)))),
            )
            Spacer(Modifier.width(12.dp))
        }
        Column {
            Text(text, color = cor, fontSize = 16.sp)
            if (sub != null) Text(sub, color = TextoSuave, fontSize = 12.sp)
        }
    }
}

/** "+" da cadeia: todos os pedais do catálogo. */
@Composable
fun ListaPedais(onPick: (String) -> Unit, onClose: () -> Unit) {
    Janela("Pôr pedal", onClose) {
        PedalCatalog.all.forEach { s ->
            Item(s.name, s.subtitle, swatch = s.colorTop to s.colorBottom) { onPick(s.type) }
        }
    }
}

/** Afinador: a nota, o ponteiro e os cents. Verde quando está a menos de 5 cents. */
@Composable
fun AfinadorView(leitura: Leitura?, onClose: () -> Unit) {
    Column(
        Modifier.width(560.dp).clip(RoundedCornerShape(20.dp)).background(Painel).padding(horizontal = 30.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("AFINADOR", color = TextoSuave, fontSize = 13.sp, letterSpacing = 2.sp)
            Spacer(Modifier.weight(1f))
            Text(
                "Fechar ✕", color = Ambar, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClose).padding(8.dp),
            )
        }
        val afinado = leitura != null && abs(leitura.cents) < 5f
        Text(
            leitura?.let { it.nota } ?: "–",
            color = if (leitura == null) TextoSuave else if (afinado) Verde else Ambar,
            fontSize = 84.sp, fontWeight = FontWeight.ExtraBold,
        )
        val cents = leitura?.cents ?: 0f
        Canvas(Modifier.fillMaxWidth().height(56.dp)) {
            val w = size.width
            drawRect(Brush.horizontalGradient(listOf(Color(0xFF4A1F1C), Color(0xFF3B3420), Color(0xFF1F3B24), Color(0xFF3B3420), Color(0xFF4A1F1C))))
            for (c in -50..50 step 10) {
                val x = w * (c + 50) / 100f
                drawLine(Color(0x55F3E9DC), Offset(x, size.height * 0.7f), Offset(x, size.height), 2f)
            }
            if (leitura != null) {
                val x = w * (cents.coerceIn(-50f, 50f) + 50f) / 100f
                drawLine(TextoClaro, Offset(x, 0f), Offset(x, size.height), 8f, cap = StrokeCap.Round)
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            Text("−50", color = TextoSuave, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(
                leitura?.let { String.format(ptBR, "%s%d · %.1f Hz · %+d cents", it.nota, it.oitava, it.hz, it.cents.roundToInt()) }
                    ?: "toque uma corda solta",
                color = TextoClaro, fontSize = 14.sp,
            )
            Spacer(Modifier.weight(1f))
            Text("+50", color = TextoSuave, fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "O afinador ouve a cópia do violão que vem da GP-180. O som seco segue direto para a mesa.",
            color = TextoSuave, fontSize = 12.sp,
        )
    }
}

/** Salvar: renomear, patch da GP-180, salvar como novo e apagar. */
@Composable
fun SalvarView(
    preset: Preset,
    canDelete: Boolean,
    onRename: (String) -> Unit,
    onPatch: (Int?) -> Unit,
    onSaveAs: (String) -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    var nome by remember { mutableStateOf(preset.name) }
    var patch by remember { mutableStateOf(preset.patch?.toString() ?: "") }
    var novo by remember { mutableStateOf("") }
    var confirmar by remember { mutableStateOf(false) }
    Janela("Salvar", onClose) {
        Text("Os ajustes já ficam salvos sozinhos no preset aberto.", color = TextoSuave, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(nome, { nome = it }, label = { Text("Nome do preset") }, singleLine = true, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            Botao("Renomear", onClick = { onRename(nome) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                patch, { patch = it.filter(Char::isDigit).take(3) }, label = { Text("Patch da GP-180 (vazio = nenhum)") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            Botao("Ligar ao patch", onClick = { onPatch(patch.toIntOrNull()) })
        }
        Text("Na etapa 6, trocar de patch na GP-180 abre este preset sozinho.", color = TextoSuave, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(novo, { novo = it }, label = { Text("Nome do preset novo") }, singleLine = true, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            Botao("Salvar como novo", onClick = { onSaveAs(novo) }, destaque = true)
        }
        Spacer(Modifier.height(10.dp))
        if (canDelete) {
            if (!confirmar) Item("Apagar este preset", cor = Vermelho) { confirmar = true }
            else Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Apagar “${preset.name}”?", color = Vermelho, fontSize = 15.sp)
                Spacer(Modifier.width(12.dp))
                Botao("Sim, apagar", onClick = onDelete, cor = Vermelho)
                Spacer(Modifier.width(8.dp))
                Botao("Não", onClick = { confirmar = false })
            }
        }
    }
}

/** Meus arquivos: IRs importados e exportar/importar preset. */
@Composable
fun ArquivosView(
    irs: List<String>,
    onImportIr: () -> Unit,
    onDeleteIr: (String) -> Unit,
    onExport: () -> Unit,
    onImportPreset: () -> Unit,
    onClose: () -> Unit,
) {
    var apagar by remember { mutableStateOf<String?>(null) }
    Janela("Meus arquivos", onClose) {
        Text("IRs (WAV) para o IR Reverb", color = TextoSuave, fontSize = 13.sp)
        if (irs.isEmpty()) Text("Nenhum IR importado ainda.", color = TextoSuave, fontSize = 14.sp, modifier = Modifier.padding(12.dp))
        irs.forEach { f ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(f, color = TextoClaro, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (apagar == f) {
                    Botao("Apagar mesmo", onClick = { onDeleteIr(f); apagar = null }, cor = Vermelho)
                    Spacer(Modifier.width(6.dp))
                    Botao("Não", onClick = { apagar = null })
                } else {
                    Text(
                        "apagar", color = Vermelho, fontSize = 13.sp,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { apagar = f }.padding(6.dp),
                    )
                }
            }
        }
        Item("+ Importar WAV…", cor = Ambar, onClick = onImportIr)
        Spacer(Modifier.height(10.dp))
        Text("Presets", color = TextoSuave, fontSize = 13.sp)
        Item("Exportar este preset (arquivo .json)…", cor = Ambar, onClick = onExport)
        Item("Importar preset…", cor = Ambar, onClick = onImportPreset)
    }
}

/** Escolha do IR: o embutido ou um dos arquivos importados; e o botão de importar. */
@Composable
fun EscolhaIr(current: String, files: List<String>, bad: Boolean, onPick: (String) -> Unit, onImport: () -> Unit) {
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
fun PainelTempo(ms: Float, followsClock: Boolean, clockBpm: Float?, midiName: String?, onTap: () -> Unit) {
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
            Text(String.format(ptBR, "♩ = %.1f bpm", bpm), color = Gelo, fontSize = 20.sp, fontWeight = FontWeight.Medium)
            Text(origem, color = if (followsClock && clockBpm != null) Verde else TextoSuave, fontSize = 12.sp)
        }
        Spacer(Modifier.width(12.dp))
        Footswitch("Tap", onTap, 62.dp)
    }
}
