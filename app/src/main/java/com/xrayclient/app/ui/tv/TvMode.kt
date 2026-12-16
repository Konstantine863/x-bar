package com.xrayclient.app.ui.tv

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.runtime.compositionLocalOf

/** Пользовательская настройка режима ТВ (хранится в DataStore как "auto"/"on"/"off"). */
enum class TvModeSetting(val raw: String) {
    AUTO("auto"),
    ON("on"),
    OFF("off")
}

object TvMode {
    /** Любое неизвестное или отсутствующее значение — AUTO (смартфон ведёт себя как раньше). */
    fun parse(raw: String?): TvModeSetting =
        TvModeSetting.entries.firstOrNull { it.raw == raw } ?: TvModeSetting.AUTO

    fun serialize(setting: TvModeSetting): String = setting.raw

    fun effective(setting: TvModeSetting, isTvDevice: Boolean): Boolean = when (setting) {
        TvModeSetting.ON -> true
        TvModeSetting.OFF -> false
        TvModeSetting.AUTO -> isTvDevice
    }

    fun effective(context: Context, setting: TvModeSetting): Boolean =
        effective(setting, isTvDevice(context))

    /**
     * Телевизор или ТВ-приставка: Leanback-фича либо системный uiMode = TELEVISION.
     * Обычный смартфон/планшет сюда не попадает.
     */
    fun isTvDevice(context: Context): Boolean {
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) return true
        val uiMode = context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
        return uiMode == Configuration.UI_MODE_TYPE_TELEVISION
    }
}

/** true, когда экран должен вести себя как ТВ. На смартфоне по умолчанию false. */
val LocalTvMode = compositionLocalOf { false }
