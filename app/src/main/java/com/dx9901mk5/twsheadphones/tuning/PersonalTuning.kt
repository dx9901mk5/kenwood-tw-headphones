package com.dx9901mk5.twsheadphones.tuning

import com.dx9901mk5.twsheadphones.rcsp.Peq
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * 個人化音頻測試演算法（純音聽閾測試 ＋ 音樂 A/B 盲測）。
 * 產出 10 段整數 dB（對應 Peq.FREQS），可直接存入自訂 EQ 並透過 0x0E03 即時套用。
 */
object PersonalTuning {

    /** 模式 A：8 個關鍵測試頻段（Hz）。 */
    val HEARING_FREQS = intArrayOf(125, 250, 500, 1000, 2000, 4000, 8000, 12000)

    /** 聽閾補償安全上限（±6 dB），避免過度補償造成刺耳或失真。 */
    private const val MAX_HEARING_COMP_DB = 6

    /**
     * 依使用者各頻段聽閾（dB，越負代表越靈敏，越接近 0 代表越難聽見）換算 10 段個人化 EQ。
     * 採用聽力學標準半增益原則（half-gain rule）：對高於中位數的頻段給予 0.5 倍補償。
     */
    fun hearingThresholdsToEq(thresholdsDb: List<Float>): List<Int> {
        if (thresholdsDb.size != HEARING_FREQS.size) return List(Peq.FREQS.size) { 0 }
        val sorted = thresholdsDb.sorted()
        val median = (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2f
        val compAtTest = DoubleArray(HEARING_FREQS.size) { i ->
            ((thresholdsDb[i] - median) * 0.5).coerceIn(-MAX_HEARING_COMP_DB.toDouble(), MAX_HEARING_COMP_DB.toDouble())
        }
        val logTest = DoubleArray(HEARING_FREQS.size) { ln(HEARING_FREQS[it].toDouble()) }

        return Peq.FREQS.map { f ->
            val v = when {
                f == 31 -> compAtTest[0] * 0.5
                f == 62 -> compAtTest[0] * 0.8
                f >= 16000 -> compAtTest.last() * 0.7
                else -> {
                    val lf = ln(f.toDouble())
                    var idx = 0
                    while (idx < logTest.size - 2 && logTest[idx + 1] < lf) idx++
                    val t = ((lf - logTest[idx]) / (logTest[idx + 1] - logTest[idx])).coerceIn(0.0, 1.0)
                    compAtTest[idx] * (1.0 - t) + compAtTest[idx + 1] * t
                }
            }
            v.roundToInt().coerceIn(-MAX_HEARING_COMP_DB, MAX_HEARING_COMP_DB)
        }
    }

    /** 模式 B：A/B 盲測單一回合的兩個候選調整向量（10 段 dB 增量）。 */
    data class AbRound(
        val deltaA: List<Int>,
        val deltaB: List<Int>,
    )

    /**
     * 5 輪音樂 A/B 盲測（依序探索：低頻量感 → 人聲定位 → 高頻解析 → 中低頻厚實度 → 動態細節）。
     * 每輪選 A、選 B 或「差不多（跳過）」皆會平滑累積，最後收斂為個人專屬 10 段 EQ。
     */
    val AB_ROUNDS: List<AbRound> = listOf(
        // 第 1 輪：低頻量感（澎湃 vs 俐落）
        AbRound(
            deltaA = listOf(3, 4, 3, 1, 0, 0, 0, 0, 0, 0),
            deltaB = listOf(-2, -2, -1, 0, 0, 0, 0, 0, 0, 0),
        ),
        // 第 2 輪：人聲與樂器平衡（人聲靠前 vs 空間寬鬆）
        AbRound(
            deltaA = listOf(0, 0, 0, 1, 2, 3, 2, 0, 0, 0),
            deltaB = listOf(0, 0, 0, 0, -2, -2, 0, 2, 1, 0),
        ),
        // 第 3 輪：高頻亮度與解析（明亮細節 vs 柔和耐聽）
        AbRound(
            deltaA = listOf(0, 0, 0, 0, 0, 0, 1, 3, 4, 3),
            deltaB = listOf(0, 0, 0, 0, 0, 0, -1, -2, -3, -2),
        ),
        // 第 4 輪：中低頻厚度（溫暖厚實 vs 清澈通透）
        AbRound(
            deltaA = listOf(0, 1, 2, 3, 2, 0, 0, 0, 0, 0),
            deltaB = listOf(0, 0, -1, -2, -2, 0, 1, 1, 0, 0),
        ),
        // 第 5 輪：動態與空氣感（更有律動 vs 自然平衡）
        AbRound(
            deltaA = listOf(2, 2, 0, 0, -1, 0, 0, 1, 2, 2),
            deltaB = listOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
        ),
    )

    fun combine(base: List<Int>, delta: List<Int>): List<Int> =
        List(Peq.FREQS.size) { i ->
            ((base.getOrElse(i) { 0 }) + (delta.getOrElse(i) { 0 })).coerceIn(-8, 8)
        }
}
