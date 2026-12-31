package br.bojo.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter

/** Janela do editor no PC: liga/desliga, endereço, QR code, código de pareamento e PCs conectados. */
@Composable
fun EditorView(
    info: EditorInfo,
    onToggle: (Boolean) -> Unit,
    onNewCode: () -> Unit,
    onClose: () -> Unit,
) {
    Janela("Editor no PC", onClose) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(
                checked = info.ligado, onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(checkedThumbColor = Madeira, checkedTrackColor = Ambar),
            )
            Spacer(Modifier.width(12.dp))
            Text(if (info.ligado) "Ligado" else "Desligado", color = TextoClaro, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        info.erro?.let { Text(it, color = Vermelho, fontSize = 13.sp) }
        if (!info.ligado) {
            Text(
                "Ligue para ajustar os timbres no navegador do PC. O PC e o tablet precisam estar na mesma rede Wi-Fi. " +
                    "Nada é instalado no PC e nada passa pela internet.",
                color = TextoSuave, fontSize = 13.sp,
            )
            return@Janela
        }
        if (info.enderecos.isEmpty()) {
            Text("O tablet não está numa rede Wi-Fi. Conecte o tablet e o PC na mesma rede.", color = Vermelho, fontSize = 14.sp)
            return@Janela
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Qr(info.enderecos.first(), Modifier.size(170.dp))
            Spacer(Modifier.width(22.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("No navegador do PC, abra:", color = TextoSuave, fontSize = 13.sp)
                info.enderecos.forEach { Text(it, color = Gelo, fontSize = 22.sp, fontWeight = FontWeight.SemiBold) }
                Spacer(Modifier.height(6.dp))
                Text("e digite o código:", color = TextoSuave, fontSize = 13.sp)
                Text(info.codigo, color = Ambar, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 8.sp)
            }
        }
        Text(
            when (info.conectados) {
                0 -> "Nenhum PC conectado."
                1 -> "1 PC conectado."
                else -> "${info.conectados} PCs conectados."
            },
            color = if (info.conectados > 0) Verde else TextoSuave, fontSize = 14.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Botao("Código novo", onClick = onNewCode)
        }
        Text(
            "Só aparelhos da rede local conseguem abrir. O som continua no tablet: se o PC ou o Wi-Fi caírem, nada muda no som. " +
                "No palco, pode deixar desligado.",
            color = TextoSuave, fontSize = 12.sp,
        )
    }
}

/** QR code desenhado com quadradinhos (claro em volta para a câmera ler). */
@Composable
private fun Qr(text: String, modifier: Modifier) {
    val m: BitMatrix? = remember(text) {
        runCatching {
            QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2))
        }.getOrNull()
    }
    Canvas(modifier.clip(RoundedCornerShape(8.dp)).background(Color.White)) {
        val mx = m ?: return@Canvas
        val cell = size.minDimension / mx.width
        for (y in 0 until mx.height) for (x in 0 until mx.width) {
            if (mx[x, y]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}
