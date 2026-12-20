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
 *
 * Полный ответ в уведомление не помещаем — только короткий превью; тап открывает
 * «Помощник» с полным ответом (extras EXTRA_OPEN_ASSISTANT / EXTRA_ASSISTANT_REQUEST_ID).
 */
object AssistantNotifier {

    private const val TAG = "AssistantNotifier"
    private const val CHANNEL_ID = "assistant_channel"
    private const val NOTIFICATION_ID = 2001

    /** Extra для MainActivity: открыть экран помощника. */
    const val EXTRA_OPEN_ASSISTANT = "extra_open_assistant"

    /** Extra для MainActivity: идентификатор запроса, ответ на который пришёл. */
    const val EXTRA_ASSISTANT_REQUEST_ID = "extra_assistant_request_id"

    /**
     * Уведомление «ответ готов»: превью ответа и переход в помощника.
     * Никогда не бросает: выключенные уведомления не должны ронять фоновую задачу.
     */
    fun notifyAnswer(context: Context, requestId: Long, question: String, answer: String) {
        try {
            val manager = NotificationManagerCompat.from(context)
            if (!manager.areNotificationsEnabled()) return
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
                putExtra(EXTRA_OPEN_ASSISTANT, true)
                putExtra(EXTRA_ASSISTANT_REQUEST_ID, requestId)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
            val pending = PendingIntent.getActivity(context, NOTIFICATION_ID, intent, flags)
            val body = answer.replace('\n', ' ').trim()
            val text = if (body.isEmpty()) {
                context.getString(R.string.assistant_notify_text)
            } else {
                // Превью: полный ответ показываем только в чате помощника.
                body.take(200)
            }
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_tile_logo)
                .setContentTitle(context.getString(R.string.assistant_notify_title))
                .setContentText(text)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
            manager.notify(NOTIFICATION_ID, notification)
            AppLog.i(TAG, "уведомление о готовом ответе #$requestId отправлено")
        } catch (t: Throwable) {
            AppLog.w(TAG, "не удалось отправить уведомление: " + t.message)
        }
    }

    /** Снимает уведомление «ответ готов» (например, когда помощник открыт). */
    fun cancelAnswer(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
            .onFailure { AppLog.w(TAG, "не удалось снять уведомление: " + it.message) }
    }
}
