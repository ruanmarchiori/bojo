package br.bojo.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.bojo.app.pedals.KnobGesture
import br.bojo.app.pedals.KnobSpec
import kotlin.math.cos
import kotlin.math.sin

val Madeira = Color(0xFF1B1512)
val Painel = Color(0xFF2A211C)
val Ambar = Color(0xFFE0A458)
val TextoClaro = Color(0xFFF3E9DC)
val TextoSuave = Color(0xFFB8A898)
val Verde = Color(0xFF6CCB7A)
val Vermelho = Color(0xFFE0645A)
val Gelo = Color(0xFF8FD3F0)

/**
 * Knob desenhado: gire o dedo em volta dele como num knob de verdade (horário aumenta);
 * perto do centro, arrastar para cima aumenta. Toque duplo volta ao padrão. `value` e `onChange` usam a unidade real.
 */
@Composable
fun Knob(spec: KnobSpec, value: Float, onChange: (Float) -> Unit, size: Dp, accent: Color, compact: Boolean = false) {
    val pos = spec.posOf(value)
    val current by rememberUpdatedState(pos)
    val change by rememberUpdatedState(onChange)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(spec.label.uppercase(), color = TextoClaro, fontSize = if (compact) 10.sp else 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(if (compact) 2.dp else 6.dp))
        Canvas(
            Modifier.size(size)
                .pointerInput(spec) {
                    // Posição local durante o arraste: não depende de a tela já ter redesenhado.
                    var p = 0f
                    detectDragGestures(onDragStart = { p = current }) { c, _ ->
                        c.consume()
                        val cx = this.size.width / 2f
                        val cy = this.size.height / 2f
                        val from = c.previousPosition
                        val to = c.position
                        p = KnobGesture.step(p, from.x - cx, from.y - cy, to.x - cx, to.y - cy, this.size.width / 2f)
                        change(spec.valueAt(p))
                    }
                }
                .pointerInput(spec) { detectTapGestures(onDoubleTap = { change(spec.default) }) },
        ) {
            val r = this.size.minDimension / 2f
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val ring = r * 0.9f
            val stroke = r * 0.09f
            val arcTopLeft = Offset(c.x - ring, c.y - ring)
            val arcSize = Size(ring * 2, ring * 2)
            // Trilho e valor: 270° de curso, começando embaixo à esquerda.
            drawArc(Color(0xFF14100D), 135f, 270f, false, arcTopLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            drawArc(accent, 135f, 270f * pos, false, arcTopLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            // Corpo do knob.
            val body = r * 0.68f
            drawCircle(Color(0xFF0E0B09), body + r * 0.04f, c.copy(y = c.y + r * 0.04f))
            drawCircle(
                Brush.radialGradient(listOf(Color(0xFF4A3E36), Color(0xFF221B17)), c.copy(x = c.x - body * 0.3f, y = c.y - body * 0.3f), body * 1.4f),
                body, c,
            )
            // Ponteiro.
            val a = Math.toRadians((135.0 + 270.0 * pos))
            val p1 = Offset(c.x + (body * 0.25f) * cos(a).toFloat(), c.y + (body * 0.25f) * sin(a).toFloat())
            val p2 = Offset(c.x + (body * 0.88f) * cos(a).toFloat(), c.y + (body * 0.88f) * sin(a).toFloat())
            drawLine(TextoClaro, p1, p2, strokeWidth = r * 0.07f, cap = StrokeCap.Round)
        }
        Spacer(Modifier.height(if (compact) 1.dp else 4.dp))
        Text(spec.format(value), color = accent, fontSize = if (compact) 11.sp else 15.sp, fontWeight = FontWeight.Medium)
    }
}

/** LED do pedal: aceso com brilho em volta, apagado escuro. */
@Composable
fun Led(on: Boolean, color: Color, size: Dp = 14.dp) {
    Canvas(Modifier.size(size * 2)) {
        val c = Offset(this.size.width / 2, this.size.height / 2)
        val r = size.toPx() / 2
        if (on) drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.55f), Color.Transparent), c, r * 2), r * 2, c)
        drawCircle(if (on) color else Color(0xFF3A302A), r, c)
        drawCircle(Color.White.copy(alpha = if (on) 0.5f else 0.1f), r * 0.35f, c.copy(x = c.x - r * 0.3f, y = c.y - r * 0.3f))
    }
}

/** Footswitch metálico: tocar alterna. */
@Composable
fun Footswitch(label: String, onClick: () -> Unit, size: Dp = 78.dp) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(size).clip(CircleShape)
                .background(Brush.radialGradient(listOf(Color(0xFFE6E2DC), Color(0xFF8C8680), Color(0xFF4E4945))))
                .border(3.dp, Color(0xFF1A1512), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(size * 0.55f).clip(CircleShape)
                    .background(Brush.radialGradient(listOf(Color(0xFFBDB7B0), Color(0xFF6E6862)))),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(label, color = TextoSuave, fontSize = 13.sp)
    }
}

@Composable
private fun Text(text: String, color: Color, fontSize: androidx.compose.ui.unit.TextUnit, fontWeight: FontWeight? = null) =
    androidx.compose.material3.Text(text, color = color, fontSize = fontSize, fontWeight = fontWeight)
