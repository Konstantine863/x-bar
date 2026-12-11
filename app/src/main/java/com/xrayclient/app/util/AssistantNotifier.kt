package com.xrayclient.app.util

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.xrayclient.app.MainActivity
import com.xrayclient.app.R

/**
 * Уведомление о готовом ответе модели. Отправляется, только когда приложение
 * свёрнуто: на переднем плане ответ и так виден в чате помощника.
 */
object AssistantNotifier {

    private const val TAG = "AssistantNotifier"
    private const val CHANNEL_ID = "assistant_channel"
    private const val NOTIFICATION_ID = 2001

    fun notifyAnswer(context: Context, text: String) {
        try {
            val manager = NotificationManagerCompat.from(context)
            if (!manager.areNotificationsEnabled()) return
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
            val pending = PendingIntent.getActivity(context, NOTIFICATION_ID, intent, flags)
            val body = text.replace('\n', ' ').trim()
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_tile_logo)
                .setContentTitle(context.getString(R.string.assistant_notify_title))
                .setContentText(body.take(200))
                .setStyle(NotificationCompat.BigTextStyle().bigText(text.take(1000)))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
            manager.notify(NOTIFICATION_ID, notification)
            AppLog.i(TAG, "уведомление о готовом ответе отправлено")
        } catch (t: Throwable) {
            AppLog.w(TAG, "не удалось отправить уведомление: " + t.message)
        }
    }
}
