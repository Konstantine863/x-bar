package com.xrayclient.app.service

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.xrayclient.app.R
import com.xrayclient.app.core.AssistantTaskManager
import com.xrayclient.app.core.LlamaRunner
import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Foreground-сервис генерации локальной модели: удерживает процесс, пока приложение
 * свёрнуто, и показывает уведомление прогресса. Выполняет один запрос из
 * AssistantTaskManager; дублирование задач исключено (один job, single-flight в менеджере).
 */
class AssistantInferenceService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForeground первым делом: система даёт на это ~5 секунд после startForegroundService.
        startForeground(NOTIFICATION_ID, progressNotification())
        if (job?.isActive != true) {
            job = scope.launch {
                try {
                    AssistantTaskManager.executePending(applicationContext)
                } finally {
                    withContext(Dispatchers.Main) {
                        ServiceCompat.stopForeground(
                            this@AssistantInferenceService,
                            ServiceCompat.STOP_FOREGROUND_REMOVE
                        )
                        stopSelf()
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        // Прерываем генерацию и очищаем дочерний процесс llama-completion.
        job?.cancel()
        scope.cancel()
        runCatching { LlamaRunner.destroyRunningProcess() }
            .onFailure { AppLog.w(TAG, "не удалось очистить процесс llama: ${it.message}") }
        super.onDestroy()
    }

    private fun progressNotification(): Notification =
        NotificationCompat.Builder(this, SERVICE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_logo)
            .setContentTitle(getString(R.string.assistant_fgs_title))
            .setContentText(getString(R.string.assistant_fgs_text))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    private companion object {
        const val TAG = "AssistantInferenceService"
        const val NOTIFICATION_ID = 2002
        const val SERVICE_CHANNEL_ID = "assistant_service_channel"
    }
}
