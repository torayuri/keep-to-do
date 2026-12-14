package com.torayuri.todaytodo

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color

/** テーマ設定（テーマカラー・ライト/ダーク・ウィジェット背景の濃さ） */
object ThemePrefs {
    private const val PREFS = "theme"

    data class Accent(
        val name: String,
        /** ヘッダーなどの背景色 */
        val accent: Int,
        /** ヘッダー上の文字色 */
        val onAccent: Int,
        /** ボタン・★などの強調色 */
        val strong: Int,
    )

    private val DARK_TEXT = Color.parseColor("#202124")
    private val WHITE = Color.WHITE

    val ACCENTS = listOf(
        Accent("イエロー", Color.parseColor("#F6C343"), DARK_TEXT, Color.parseColor("#C79300")),
        Accent("オレンジ", Color.parseColor("#FFAE6B"), DARK_TEXT, Color.parseColor("#E8710A")),
        Accent("レッド", Color.parseColor("#F28B82"), DARK_TEXT, Color.parseColor("#D93025")),
        Accent("ピンク", Color.parseColor("#F8A5C2"), DARK_TEXT, Color.parseColor("#D63384")),
        Accent("パープル", Color.parseColor("#B39DDB"), DARK_TEXT, Color.parseColor("#7E57C2")),
        Accent("ブルー", Color.parseColor("#8AB4F8"), DARK_TEXT, Color.parseColor("#1A73E8")),
        Accent("ミント", Color.parseColor("#7FD8BE"), DARK_TEXT, Color.parseColor("#00897B")),
        Accent("グリーン", Color.parseColor("#A5D6A7"), DARK_TEXT, Color.parseColor("#2E7D32")),
        Accent("ネイビー", Color.parseColor("#1F3A5F"), WHITE, Color.parseColor("#3D6EB4")),
        Accent("グレー", Color.parseColor("#5F6368"), WHITE, Color.parseColor("#5F6368")),
    )

    const val MODE_SYSTEM = 0
    const val MODE_LIGHT = 1
    const val MODE_DARK = 2
    val MODE_LABELS = listOf("端末の設定に合わせる", "ライト", "ダーク")

    /** ウィジェット背景の不透明度 (0-255) */
    val WIDGET_ALPHAS = listOf(255, 200, 120)
    val WIDGET_ALPHA_LABELS = listOf("不透明", "少し透ける", "かなり透ける")

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun accentIndex(c: Context) = prefs(c).getInt("accent", 0).coerceIn(ACCENTS.indices)
    fun accent(c: Context) = ACCENTS[accentIndex(c)]
    fun mode(c: Context) = prefs(c).getInt("mode", MODE_SYSTEM)
    fun widgetAlphaIndex(c: Context) = prefs(c).getInt("widgetAlpha", 0).coerceIn(WIDGET_ALPHAS.indices)
    fun widgetAlpha(c: Context) = WIDGET_ALPHAS[widgetAlphaIndex(c)]

    fun set(c: Context, accent: Int? = null, mode: Int? = null, widgetAlpha: Int? = null) {
        prefs(c).edit().apply {
            accent?.let { putInt("accent", it) }
            mode?.let { putInt("mode", it) }
            widgetAlpha?.let { putInt("widgetAlpha", it) }
        }.apply()
        TodoWidget.updateAll(c)
    }

    /** ライト/ダークの指定を反映した Context（values-night の色が選ばれる） */
    fun themed(base: Context): Context {
        val night = when (mode(base)) {
            MODE_LIGHT -> Configuration.UI_MODE_NIGHT_NO
            MODE_DARK -> Configuration.UI_MODE_NIGHT_YES
            else -> return base
        }
        val config = Configuration(base.resources.configuration)
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        return base.createConfigurationContext(config)
    }
}
