package com.xrayclient.app.core

import android.content.Context
import com.xrayclient.app.util.AppLog
import java.io.File

/**
 * xray ищет geoip.dat/geosite.dat на диске, а они лежат в assets AAR.
 * Копируем один раз в filesDir/xray-assets и отдаём путь ядру.
 */
object GeoAssets {
    private const val TAG = "GeoAssets"
    private const val DIR_NAME = "xray-assets"
    private val FILES = listOf("geoip.dat", "geosite.dat")

    fun ensure(context: Context): String {
        val dir = File(context.filesDir, DIR_NAME)
        if (FILES.all { File(dir, it).length() > 0 }) return dir.absolutePath
        val startedAt = System.currentTimeMillis()
        try {
            dir.mkdirs()
            FILES.forEach { name ->
                context.assets.open(name).use { input ->
                    File(dir, name).outputStream().use { output -> input.copyTo(output) }
                }
                AppLog.d(TAG, "[GEO] скопирован $name (${File(dir, name).length()} байт)")
            }
            AppLog.i(TAG, "[GEO] ассеты готовы за ${System.currentTimeMillis() - startedAt} мс: ${dir.absolutePath}")
        } catch (t: Throwable) {
            AppLog.e(TAG, "[GEO] не удалось подготовить geo-ассеты", t)
        }
        return dir.absolutePath
    }
}
