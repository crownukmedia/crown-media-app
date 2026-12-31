package uk.crownmedia.app

import android.content.Context
import android.content.res.Configuration
import kotlin.math.roundToInt

internal const val TV_UI_SCALE = 0.90f

internal object TvUiScale {
    val options = listOf(0.80f, 0.85f, 0.90f, 0.95f, 1f)
    private const val KEY = "tv_ui_scale"

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences("crown_appearance", Context.MODE_PRIVATE)

    fun read(context: Context): Float =
        preferences(context).getFloat(KEY, TV_UI_SCALE).takeIf { it in options } ?: TV_UI_SCALE

    fun save(context: Context, scale: Float) {
        require(scale in options)
        preferences(context).edit().putFloat(KEY, scale).apply()
    }

    fun wrap(base: Context): Context {
        val config = Configuration(base.resources.configuration)
        config.uiMode = (config.uiMode and Configuration.UI_MODE_TYPE_MASK.inv()) or Configuration.UI_MODE_TYPE_TELEVISION
        applyTo(config, read(base))
        return base.createConfigurationContext(config)
    }

    // Change the activity's dp viewport, never the window's pixel bounds or accessibility font scale.
    fun applyTo(config: Configuration, scale: Float) {
        if (scale == 1f || config.densityDpi <= 0) return
        val originalDpi = config.densityDpi
        config.densityDpi = (originalDpi * scale).roundToInt()
        val ratio = originalDpi.toFloat() / config.densityDpi
        config.screenWidthDp = (config.screenWidthDp * ratio).roundToInt()
        config.screenHeightDp = (config.screenHeightDp * ratio).roundToInt()
        config.smallestScreenWidthDp = (config.smallestScreenWidthDp * ratio).roundToInt()
    }
}
