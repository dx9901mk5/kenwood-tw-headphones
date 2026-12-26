package com.dx9901mk5.twsheadphones.report

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.dx9901mk5.twsheadphones.BuildConfig
import com.dx9901mk5.twsheadphones.codec.AudioEqProbe
import com.dx9901mk5.twsheadphones.rcsp.HeadphoneState
import java.io.File
import java.util.Date

/**
 * 把診斷紀錄帶進郵件 App（優先 Gmail），由使用者自己按傳送；App 不會自動寄出任何東西。
 * 藍牙位址會先遮蔽，只留後兩碼。
 */
object LogReporter {

    private const val REPORT_TO = "dx9901mk5@gmail.com"
    private const val GMAIL = "com.google.android.gm"
    private const val MAX_LOG_CHARS = 60_000
    private const val MAX_CRASH_CHARS = 12_000
    private val MAC = Regex("(?:[0-9A-Fa-f]{2}:){5}([0-9A-Fa-f]{2})")

    private fun crashFile(context: Context) = File(context.filesDir, "last_crash.txt")

    /** 閃退時把堆疊存檔，下次開啟即可一併回報。 */
    fun installCrashRecorder(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous is Recorder) return
        Thread.setDefaultUncaughtExceptionHandler(Recorder(app, previous))
    }

    private class Recorder(
        private val app: Context,
        private val next: Thread.UncaughtExceptionHandler?,
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            runCatching {
                crashFile(app).writeText(
                    "${Date()} v${BuildConfig.VERSION_NAME} thread=${t.name}\n${e.stackTraceToString()}"
                )
            }
            next?.uncaughtException(t, e)
        }
    }

    fun buildReport(context: Context, state: HeadphoneState, lines: List<String>): String {
        val crash = runCatching { crashFile(context).takeIf { it.exists() }?.readText() }.getOrNull()
        val text = buildString {
            appendLine("App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Headphone: ${state.deviceName.ifEmpty { "-" }}  link=${state.link}")
            appendLine("Battery: ${state.battery}")
            appendLine("Noise: filter=${state.filter} type=${state.noiseType} " +
                "transparent=${state.transparentFilter}/${state.transparentType}")
            appendLine("EQ preset: ${state.eqPreset} custom=${state.customEq} tuning=${state.hasTuning}")
            appendLine("Codec: ${AudioEqProbe.lastCodecSummary}")
            appendLine("SysEQ: ${AudioEqProbe.lastSysEqSummary}")
            appendLine("Last error: ${state.lastError ?: "-"}")
            appendLine()
            appendLine("---- log ----")
            appendLine(lines.joinToString("\n").takeLast(MAX_LOG_CHARS))
            if (!crash.isNullOrBlank()) {
                appendLine()
                appendLine("---- last crash ----")
                appendLine(crash.take(MAX_CRASH_CHARS))
            }
        }
        return MAC.replace(text) { "**:**:**:**:**:${it.groupValues[1]}" }
    }

    /** 開啟郵件 App 並帶好內容；回傳 false 表示手機沒有可用的郵件 App。 */
    fun sendByEmail(context: Context, intro: String, state: HeadphoneState, lines: List<String>): Boolean {
        val subject = "[KENWOOD TW] log v${BuildConfig.VERSION_NAME} ${Build.MODEL}"
        val body = "$intro\n\n\n${buildReport(context, state, lines)}"
        val base = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(REPORT_TO))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body)
        for (intent in listOf(Intent(base).setPackage(GMAIL), base)) {
            try {
                context.startActivity(intent)
                return true
            } catch (_: ActivityNotFoundException) {
                // 沒有 Gmail 就改用其他郵件 App
            }
        }
        return false
    }
}
