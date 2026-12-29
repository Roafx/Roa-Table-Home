package com.roa.tablethome

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.os.Build

/**
 * Recibe la alarma de un recordatorio: notificacion con sonido y abre la
 * app, donde Remy lo dice hablando y lo muestra en pantalla.
 * Limite honesto: con la app cerrada y Android moderno, abrir la pantalla
 * sola puede bloquearse; la notificacion con sonido si llega.
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val text = intent.getStringExtra("reminder_text") ?: "Recordatorio"
        val id = intent.getLongExtra("reminder_id", System.currentTimeMillis())

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("reminder_text", text)
            putExtra("reminder_id", id)
        }
        val pending = PendingIntent.getActivity(
            context, id.hashCode(), openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "roa_reminders", "Recordatorios de Roa",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Avisos de Remy a la hora que Roa pide"
                setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), null)
            }
            manager.createNotificationChannel(channel)
        }
        val notification = android.app.Notification.Builder(context, "roa_reminders")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Remy · Recordatorio")
            .setContentText(text)
            .setStyle(android.app.Notification.BigTextStyle().bigText(text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
            .build()
        manager.notify(id.hashCode(), notification)

        // Si la app esta abierta (o el sistema lo permite), Remy lo dice hablando.
        try {
            context.startActivity(openIntent)
        } catch (e: Exception) {
            // En segundo plano Android puede bloquearlo; queda la notificacion.
        }
    }
}
