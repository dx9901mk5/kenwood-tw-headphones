package com.dx9901mk5.twsheadphones

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.annotation.RequiresApi
import java.util.Locale

data class LanguageOption(
    /** 空字串表示跟隨系統，其餘為 BCP-47 語系代碼。 */
    val tag: String,
    /** 該語系自身的語言名稱；跟隨系統為 null（由字串資源顯示）。 */
    val nativeName: String?,
)

/**
 * 介面語系切換與保存工具：
 * - Android 13+（API 33+）使用系統 LocaleManager，與系統「應用程式語言」同步。
 * - Android 8.0–12（API 26–32）以 SharedPreferences 保存並在 Activity.attachBaseContext 套用 Configuration 與 RTL 方向。
 */
object AppLanguage {
    private const val PREF_NAME = "settings"
    private const val KEY_LANGUAGE = "app_language"

    val options: List<LanguageOption> = listOf(
        LanguageOption("", null),
        LanguageOption("en", "English"),
        LanguageOption("zh-TW", "繁體中文"),
        LanguageOption("zh-CN", "简体中文"),
        LanguageOption("ja", "日本語"),
        LanguageOption("ko", "한국어"),
        LanguageOption("de", "Deutsch"),
        LanguageOption("fr", "Français"),
        LanguageOption("es", "Español"),
        LanguageOption("pt-BR", "Português (Brasil)"),
        LanguageOption("ru", "Русский"),
        LanguageOption("hi", "हिन्दी"),
        LanguageOption("id", "Bahasa Indonesia"),
        LanguageOption("vi", "Tiếng Việt"),
        LanguageOption("th", "ภาษาไทย"),
        LanguageOption("it", "Italiano"),
        LanguageOption("tr", "Türkçe"),
        LanguageOption("ar", "العربية"),
    )

    private val supportedTags: Set<String> = options.mapNotNull { it.tag.takeIf(String::isNotEmpty) }.toSet()

    fun getSelectedTag(context: Context): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return Api33.getSelectedTag(context)
        }
        val saved = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LANGUAGE, "")
            .orEmpty()
        return if (saved.isEmpty()) "" else normalizeLocale(Locale.forLanguageTag(saved))
    }

    fun apply(context: Context, tag: String) {
        if (getSelectedTag(context) == tag) return

        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE, tag)
            .commit()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (Api33.setSelectedTag(context, tag)) return
        }
        context.findActivity()?.recreate()
    }

    fun wrapContext(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return base
        }
        return runCatching {
            val saved = base.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LANGUAGE, "")
                .orEmpty()
            val config = Configuration(base.resources.configuration)
            if (saved.isEmpty()) {
                val sysLocales = Resources.getSystem().configuration.locales
                val sysLocale = if (!sysLocales.isEmpty) sysLocales[0] else Locale.getDefault()
                Locale.setDefault(sysLocale)
                config.setLocales(sysLocales)
                config.setLayoutDirection(sysLocale)
            } else {
                val locale = Locale.forLanguageTag(saved)
                Locale.setDefault(locale)
                config.setLocales(LocaleList(locale))
                config.setLayoutDirection(locale)
            }
            base.createConfigurationContext(config)
        }.getOrDefault(base)
    }

    internal fun normalizeLocale(locale: Locale?): String {
        if (locale == null) return ""
        val lang = locale.language.lowercase(Locale.ROOT)
        if (lang.isEmpty()) return ""
        return when (lang) {
            "zh" -> {
                val script = locale.script
                val country = locale.country.uppercase(Locale.ROOT)
                if (script.equals("Hant", ignoreCase = true) || country in setOf("TW", "HK", "MO")) {
                    "zh-TW"
                } else {
                    "zh-CN"
                }
            }
            "in", "id" -> "id"
            "pt" -> "pt-BR"
            else -> if (lang in supportedTags) lang else ""
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private object Api33 {
        fun getSelectedTag(context: Context): String {
            val lm = context.getSystemService(LocaleManager::class.java) ?: return ""
            val locales = lm.applicationLocales
            return if (locales.isEmpty) "" else normalizeLocale(locales[0])
        }

        fun setSelectedTag(context: Context, tag: String): Boolean {
            val lm = context.getSystemService(LocaleManager::class.java) ?: return false
            lm.applicationLocales = if (tag.isEmpty()) {
                LocaleList.getEmptyLocaleList()
            } else {
                LocaleList.forLanguageTags(tag)
            }
            return true
        }
    }
}
