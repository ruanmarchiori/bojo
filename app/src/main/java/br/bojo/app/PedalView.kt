package br.bojo.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.bojo.app.pedals.PedalSpec
import br.bojo.app.pedals.Section
import br.bojo.app.preset.PedalState

/**
 * Qualquer pedal, desenhado a partir da descrição dele (PedalSpec): knobs fixos em cima,
 * os próprios embaixo, e o "Avançado" abrindo por baixo. Pedal novo não precisa de tela nova.
 */
@Composable
fun PedalView(
    spec: PedalSpec,
    state: PedalState,
    frozen: Boolean,
    onKnob: (key: String, value: Float) -> Unit,
    onToggleOn: () -> Unit,
    onTogglePersist: () -> Unit,
    onToggleFreeze: () -> Unit,
    modifier: Modifier = Modifier,
    /** Algo próprio do pedal ao lado dos knobs próprios (a escolha do IR no IR Reverb). */
    extra: (@Composable () -> Unit)? = null,
) {
    var avancado by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier.clip(shape)
            .background(Brush.verticalGradient(listOf(Color(spec.colorTop), Color(spec.colorBottom))))
            .border(2.dp, Color(0xFF0F1A20), shape)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(spec.name.uppercase(), color = TextoClaro, fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
            Spacer(Modifier.width(14.dp))
            Text(spec.subtitle, color = TextoSuave, fontSize = 14.sp)
            Spacer(Modifier.weight(1f))
            if (spec.hasFreeze) {
                Led(frozen, Gelo)
                Text("freeze", color = TextoSuave, fontSize = 12.sp)
                Spacer(Modifier.width(14.dp))
            }
            Led(state.on, Ambar)
            Text(if (state.on) "ligado" else "desligado", color = TextoSuave, fontSize = 12.sp)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            spec.section(Section.FIXED).forEach { k ->
                Knob(k, state.value(k), { onKnob(k.key, it) }, 92.dp, Ambar)
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            spec.section(Section.OWN).forEach { k ->
                Knob(k, state.value(k), { onKnob(k.key, it) }, 76.dp, Gelo)
                Spacer(Modifier.width(22.dp))
            }
            extra?.invoke()
            Spacer(Modifier.weight(1f))
            if (spec.hasFreeze) {
                Footswitch(if (frozen) "Freeze ligado" else "Freeze", onToggleFreeze, 70.dp)
                Spacer(Modifier.width(28.dp))
            }
            Footswitch(if (state.on) "Desligar" else "Ligar", onToggleOn, 84.dp)
        }

        Text(
            if (avancado) "Avançado ▴" else "Avançado ▾",
            color = Ambar, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { avancado = !avancado }.padding(6.dp),
        )
        AnimatedVisibility(avancado) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x33000000)).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                spec.section(Section.ADVANCED).forEach { k ->
                    Knob(k, state.value(k), { onKnob(k.key, it) }, 72.dp, Gelo)
                    Spacer(Modifier.width(28.dp))
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = state.persist,
                            onCheckedChange = { onTogglePersist() },
                            colors = SwitchDefaults.colors(checkedThumbColor = Madeira, checkedTrackColor = Ambar),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text("Persist", color = TextoClaro, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        if (state.persist) "Ao desligar, a cauda termina sozinha, sem corte."
                        else "Ao desligar, o efeito some na hora.",
                        color = TextoSuave, fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("Toque duplo num knob volta ao valor padrão.", color = TextoSuave, fontSize = 12.sp)
                }
            }
        }
    }
}
