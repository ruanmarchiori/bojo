package br.bojo.app

import android.media.AudioDeviceInfo
import android.media.AudioManager

/** A GP-180 (ou outra placa USB) como o Android a vê: um dispositivo de entrada e um de saída. */
data class UsbAudio(val name: String, val inputId: Int, val outputId: Int)

private val USB_TYPES = setOf(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET)

/** Procura a placa de áudio USB. Prefere uma cujo nome tenha "GP-180". */
fun findUsbAudio(am: AudioManager): UsbAudio? {
    val ins = am.getDevices(AudioManager.GET_DEVICES_INPUTS).filter { it.type in USB_TYPES }
    val outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.type in USB_TYPES }
    if (ins.isEmpty() || outs.isEmpty()) return null
    fun pick(list: List<AudioDeviceInfo>) =
        list.firstOrNull { it.productName.toString().contains("GP-180", ignoreCase = true) } ?: list.first()
    val input = pick(ins)
    val output = pick(outs)
    return UsbAudio(output.productName.toString(), input.id, output.id)
}
