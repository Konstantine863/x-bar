package com.xrayclient.app.ui.theme

import androidx.annotation.StringRes
import com.xrayclient.app.R

/** Встроенные анимированные фоны. Палитры фиксированные; выбор пользовательских цветов пока не подключён. */
enum class BackgroundAnimationKind(val storedValue: String, @StringRes val titleRes: Int) {
    STARS("stars", R.string.background_anim_stars),
    AURORA("aurora", R.string.background_anim_aurora),
    METEORS("meteors", R.string.background_anim_meteors),
    ORBITS("orbits", R.string.background_anim_orbits),
    PARTICLES("particles", R.string.background_anim_particles),
    NEBULA("nebula", R.string.background_anim_nebula),
    NETWORK("network", R.string.background_anim_network),
    CIRCUIT("circuit", R.string.background_anim_circuit),
    DATA_FLOW("data_flow", R.string.background_anim_data_flow),
    DIGITAL_RAIN("digital_rain", R.string.background_anim_digital_rain),
    PIXEL_WAVE("pixel_wave", R.string.background_anim_pixel_wave),
    POLLEN("pollen", R.string.background_anim_pollen),
    LIQUID("liquid", R.string.background_anim_liquid),
    WAVES("waves", R.string.background_anim_waves),
    TOPOGRAPHY("topography", R.string.background_anim_topography),
    RIPPLES("ripples", R.string.background_anim_ripples),
    SNOW("snow", R.string.background_anim_snow);

    val mode: String get() = "animation:$storedValue"

    companion object {
        fun fromMode(mode: String?): BackgroundAnimationKind? =
            entries.firstOrNull { it.mode == mode }
    }
}
