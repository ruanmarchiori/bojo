package br.bojo.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Serviço em primeiro plano enquanto o áudio está aberto: diz ao Android que o Bojo está
 * em uso, para ele não cortar o áudio nem fechar o app para economizar energia.
 * O áudio em si continua no motor em C++; este serviço só segura a prioridade.
 */
class AudioService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CANAL, "Áudio ativo", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Aparece enquanto o Bojo processa o violão"
                },
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val n: Notification = NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_bojo)
            .setContentTitle("Bojo ativo")
            .setContentText("Processando o violão da GP-180")
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        try {
            ServiceCompat.startForeground(this, ID, n, type)
        } catch (e: Exception) {
            // Sem permissão de microfone ainda: sem prioridade extra, mas o app segue funcionando.
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val CANAL = "audio"
        private const val ID = 1

        fun start(c: Context) {
            try {
                ContextCompat.startForegroundService(c, Intent(c, AudioService::class.java))
            } catch (e: Exception) {
                // Android recusou (app em segundo plano): tenta de novo na próxima abertura do áudio.
            }
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, AudioService::class.java))
        }
    }
}
