package com.dx9901mk5.twsheadphones.rcsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 達發即時等化器（0x0E03）的係數計算與封包內容。
 *
 * 這個指令會整個取代耳機原本的調音曲線，所以送出的是「原廠曲線＋使用者調整」，
 * 最多 10 段。只影響耳機記憶體，不寫入儲存區；重新選擇內建音效即還原。
 */
object Peq {
    val FREQS = intArrayOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
    const val MAX_GAIN = 10
    private const val MAX_STAGES = 10
    private const val USER_Q = 1.41

    /** 取樣率代碼 → Hz。 */
    private val RATES = mapOf(1 to 44100.0, 2 to 48000.0, 5 to 88200.0, 6 to 96000.0)
    private val DEFAULT_RATES = listOf(1, 2)

    private const val GRID = 120
    private const val FINE = 600
    private val grid = DoubleArray(GRID) { 20.0 * 1000.0.pow(it / (GRID - 1.0)) }
    /** 找峰值用的細格點，避免漏掉窄頻段的尖峰。 */
    private val fine = DoubleArray(FINE) { 20.0 * 1000.0.pow(it / (FINE - 1.0)) }

    class Band(val f: Double, val g: Double, val q: Double)

    class Stage(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        val maxCoef get() = max(abs(b0), max(abs(b1) / 2, abs(b2)))

        fun magSq(f: Double, fs: Double): Double {
            val w = 2 * PI * f / fs
            val c1 = cos(w); val c2 = cos(2 * w); val s1 = sin(w); val s2 = sin(2 * w)
            val nr = b0 + b1 * c1 + b2 * c2; val ni = b1 * s1 + b2 * s2
            val dr = 1 + a1 * c1 + a2 * c2; val di = a1 * s1 + a2 * s2
            return (nr * nr + ni * ni) / (dr * dr + di * di)
        }
    }

    /** 某一取樣率的完整曲線。 */
    class Filter(val stages: List<Stage>, val gain: Double) {
        fun db(f: Double, fs: Double): Double =
            10 * log10(stages.fold(gain * gain) { acc, s -> acc * s.magSq(f, fs) }.coerceAtLeast(1e-12))
    }

    /** 耳機內建音效的內容：取樣率代碼 → 曲線。 */
    class Curve(val filters: Map<Int, Filter>) {
        fun describe(): String {
            val (id, filter) = filters.entries.first()
            val fs = RATES.getValue(id)
            return "rates=${filters.keys} stages=${filter.stages.size} dB=" +
                FREQS.joinToString(",") { "%.1f".format(java.util.Locale.US, filter.db(it.toDouble(), fs)) }
        }
    }

    private fun peaking(b: Band, fs: Double): Stage {
        val a = 10.0.pow(b.g / 40)
        val w = 2 * PI * b.f / fs
        val alpha = sin(w) / (2 * b.q)
        val a0 = 1 + alpha / a
        return Stage(
            (1 + alpha * a) / a0, -2 * cos(w) / a0, (1 - alpha * a) / a0,
            -2 * cos(w) / a0, (1 - alpha / a) / a0,
        )
    }

    /** [peaking] 的反算；不是峰值型（例如擱架型）時回傳 null。 */
    private fun toBand(s: Stage, fs: Double): Band? {
        val c = -s.a1 / (1 + s.a2)
        val down = (1 - s.a2) / (1 + s.a2)
        val up = (s.b0 - s.b2) / (s.b0 + s.b2)
        if (abs(c) >= 1 || !(down > 1e-6) || !(up > 1e-6) || !up.isFinite()) return null
        val w = acos(c)
        return Band(w * fs / (2 * PI), 20 * log10(up / down), sin(w) / (2 * sqrt(up * down)))
    }

    // ---- 讀取 ----

    private fun u16(d: ByteArray, i: Int) = (d[i].toInt() and 0xFF) or ((d[i + 1].toInt() and 0xFF) shl 8)

    /** 解析內建音效內容：<區塊數 u16> 00 00 <取樣率 u16, 字數 u16, 係數…>…；格式不符回傳 null。 */
    fun parse(d: ByteArray): Curve? {
        if (d.size < 8) return null
        val count = u16(d, 0)
        if (count !in 1..10) return null
        var pos = 4
        val out = LinkedHashMap<Int, Filter>()
        repeat(count) {
            if (pos + 6 > d.size) return null
            val rate = u16(d, pos)
            val words = u16(d, pos + 2)
            val n = u16(d, pos + 4)
            if (n !in 1..MAX_STAGES || words != 3 + 10 * n || pos + 4 + words * 2 > d.size) return null
            fun i32(k: Int): Double {
                val p = pos + 6 + k * 4
                return ((u16(d, p) shl 16) or u16(d, p + 2)).toDouble()
            }
            val q31 = 2147483648.0
            val stages = List(n) { s ->
                val k = s * 5
                Stage(i32(k) / q31, i32(k + 1) / q31 * 2, i32(k + 2) / q31, i32(k + 3) / q31 * 2, i32(k + 4) / q31)
            }
            if (rate in RATES) out[rate] = Filter(stages, i32(n * 5) / 67108864.0)
            pos += 4 + words * 2
        }
        return if (out.isEmpty()) null else Curve(out)
    }

    /** 解析內建音效清單，依序回傳每組音效（藍牙音樂用途）的內容編號。 */
    fun parseGroups(d: ByteArray): List<Int> {
        if (d.size < 2) return emptyList()
        var pos = 2
        val keys = ArrayList<Int>()
        repeat(u16(d, 0).coerceAtMost(20)) {
            if (pos + 2 > d.size) return keys
            val n = u16(d, pos)
            pos += 2
            if (n !in 1..8 || pos + n * 4 > d.size) return keys
            keys += (0 until n).firstOrNull { u16(d, pos + it * 4) == 0 }?.let { u16(d, pos + it * 4 + 2) } ?: 0
            pos += n * 4
        }
        return keys
    }

    // ---- 產生 ----

    /** 產生 0x0E03 的內容。[base] 為原廠曲線；null 表示讀不到，此時只套用使用者調整。[lead] 在 V3 晶片（AB1568_V3/AB1585）為 0x01，舊版為 0x00。 */
    fun payload(gains: List<Int>, base: Curve?, lead: Int = 0x01): ByteArray {
        val user = FREQS.indices.mapNotNull { i ->
            val g = (gains.getOrNull(i) ?: 0).coerceIn(-MAX_GAIN, MAX_GAIN)
            if (g == 0) null else Band(FREQS[i].toDouble(), g.toDouble(), USER_Q)
        }
        val rates = base?.filters?.keys?.toList() ?: DEFAULT_RATES
        val filters: Map<Int, Filter>
        val basePeak: Double
        if (base == null) {
            basePeak = 0.0
            val bands = user.ifEmpty { listOf(Band(1000.0, 0.0, USER_Q)) }
            filters = rates.associateWith { r -> Filter(bands.map { peaking(it, RATES.getValue(r)) }, 1.0) }
        } else {
            basePeak = base.filters.maxOf { (r, f) -> peakDb(f, RATES.getValue(r)) }
            filters = if (base.filters.values.all { it.stages.size + user.size <= MAX_STAGES }) {
                // 段數夠就原封不動保留原廠曲線，後面接上使用者調整
                base.filters.mapValues { (r, f) ->
                    Filter(f.stages + user.map { peaking(it, RATES.getValue(r)) }, f.gain)
                }
            } else {
                val ref = if (2 in base.filters) 2 else base.filters.keys.first()
                val fs = RATES.getValue(ref)
                val factory = base.filters.getValue(ref)
                val userStages = Filter(user.map { peaking(it, fs) }, 1.0)
                val (bands, offset) = fit(
                    DoubleArray(GRID) { factory.db(grid[it], fs) },
                    DoubleArray(GRID) { userStages.db(grid[it], fs) },
                    factory.stages.map { toBand(it, fs) },
                    fs,
                )
                rates.associateWith { r ->
                    Filter(bands.map { peaking(it, RATES.getValue(r)) }, 10.0.pow(offset / 20))
                }
            }
        }
        // 提高頻段時整體降低，峰值不超過原廠曲線，避免破音或突然變大聲
        val peak = filters.maxOf { (r, f) -> peakDb(f, RATES.getValue(r)) }
        val trim = 10.0.pow(-max(0.0, peak - max(basePeak, 0.0)) / 20)
        val out = ArrayList<Int>()
        out += filters.size
        out += 0
        filters.forEach { (r, f) ->
            val words = encode(Filter(f.stages, f.gain * trim), RATES.getValue(r))
            out += r
            out += words.size
            out += words
        }
        val bytes = ByteArray(1 + out.size * 2)
        bytes[0] = lead.toByte()
        out.forEachIndexed { i, v ->
            bytes[1 + i * 2] = v.toByte()
            bytes[2 + i * 2] = (v shr 8).toByte()
        }
        return bytes
    }

    private fun peakDb(f: Filter, fs: Double) = fine.maxOf { if (it < fs / 2) f.db(it, fs) else -200.0 }

    /** 定點化。各段先縮放使中途訊號不超過 0 dB（留 1.5 dB 餘裕），總增益放最後補回。 */
    private fun encode(f: Filter, fs: Double): List<Int> {
        val words = ArrayList<Int>()
        words += f.stages.size
        val acc = DoubleArray(FINE) { 1.0 }
        var scale = 1.0
        fun put(v: Double, bits: Int) {
            val i = (v * (1L shl bits)).roundToLong().coerceIn(-8388608, 8388607).toInt() shl 8
            words += (i ushr 16) and 0xFFFF
            words += i and 0xFFFF
        }
        f.stages.forEach { s ->
            for (i in 0 until FINE) acc[i] *= s.magSq(fine[i].coerceAtMost(fs * 0.49), fs)
            val next = max(scale * s.maxCoef, HEADROOM * sqrt(acc.max()))
            val div = next / scale
            put(s.b0 / div, 23); put(s.b1 / div, 22); put(s.b2 / div, 23); put(s.a1, 22); put(s.a2, 23)
            scale = next
        }
        put(f.gain * scale, 18)
        return words
    }

    private const val HEADROOM = 1.19

    // ---- 把任意曲線近似成 10 段 ----

    private const val PARAMS = MAX_STAGES * 3 + 1

    private fun band(p: DoubleArray, k: Int) = Band(exp(p[k * 3]), p[k * 3 + 1], exp(p[k * 3 + 2]))

    private fun bandDb(b: Band, fs: Double): DoubleArray {
        val s = peaking(b, fs)
        return DoubleArray(GRID) { 10 * log10(s.magSq(grid[it], fs)) }
    }

    private fun weight(i: Int) = if (grid[i] < 30 || grid[i] > 16000) 0.3 else 1.0

    /**
     * 找出最接近「[factory]＋[user]」（dB）的 10 段與整體增益。
     * 結果會受起點影響，所以從兩個起點各算一次取較準的：
     * 平均分布的 10 段，以及原廠各段 [stages] 再逐步加入使用者調整。
     */
    private fun fit(
        factory: DoubleArray, user: DoubleArray, stages: List<Band?>, fs: Double,
    ): Pair<List<Band>, Double> {
        val target = DoubleArray(GRID) { factory[it] + user[it] }
        val mean = target.average()
        val even = DoubleArray(PARAMS)
        for (k in 0 until MAX_STAGES) {
            val near = grid.indices.minBy { abs(ln(grid[it] / FREQS[k])) }
            even[k * 3] = ln(FREQS[k].toDouble())
            even[k * 3 + 1] = ((target[near] - mean) * 0.7).coerceIn(-12.0, 12.0)
            even[k * 3 + 2] = ln(1.2)
        }
        even[PARAMS - 1] = mean
        var best = descend(even, target, fs)

        val known = stages.filterNotNull()
        if (known.size == stages.size) {
            var p = DoubleArray(PARAMS)
            for (k in 0 until MAX_STAGES) {
                val b = known.getOrNull(k) ?: Band(FREQS[k].toDouble(), 0.0, 1.2)
                p[k * 3] = ln(b.f)
                p[k * 3 + 1] = b.g
                p[k * 3 + 2] = ln(b.q)
            }
            p[PARAMS - 1] = factory.average() - sum(p, fs).average()
            for (step in 1..STEPS) {
                val part = DoubleArray(GRID) { factory[it] + user[it] * step / STEPS }
                val r = descend(p, part, fs)
                p = r.first
                if (step == STEPS && r.second < best.second) best = r
            }
        }
        val p = best.first
        return List(MAX_STAGES) { band(p, it) } to p[PARAMS - 1]
    }

    private const val STEPS = 4

    private fun sum(q: DoubleArray, fs: Double): DoubleArray {
        val y = DoubleArray(GRID) { q[PARAMS - 1] }
        for (k in 0 until MAX_STAGES) bandDb(band(q, k), fs).forEachIndexed { i, v -> y[i] += v }
        return y
    }

    /** 阻尼最小平方法，回傳參數與誤差。 */
    private fun descend(start: DoubleArray, target: DoubleArray, fs: Double): Pair<DoubleArray, Double> {
        var p = start
        fun cost(y: DoubleArray) = y.indices.sumOf { val e = (y[it] - target[it]) * weight(it); e * e }

        var y = sum(p, fs)
        var best = cost(y)
        var lambda = 0.01
        for (iter in 0 until 80) {
            val jac = Array(PARAMS) { DoubleArray(GRID) }
            for (k in 0 until MAX_STAGES) {
                val now = bandDb(band(p, k), fs)
                for (j in 0..2) {
                    val step = p.copyOf().also { it[k * 3 + j] += 1e-4 }
                    val moved = bandDb(band(step, k), fs)
                    for (i in 0 until GRID) jac[k * 3 + j][i] = (moved[i] - now[i]) / 1e-4 * weight(i)
                }
            }
            for (i in 0 until GRID) jac[PARAMS - 1][i] = weight(i)
            val res = DoubleArray(GRID) { (target[it] - y[it]) * weight(it) }
            val ata = Array(PARAMS) { r -> DoubleArray(PARAMS) { c -> dot(jac[r], jac[c]) } }
            val atb = DoubleArray(PARAMS) { dot(jac[it], res) }
            var improved = false
            for (attempt in 0 until 8) {
                val m = Array(PARAMS) { r ->
                    ata[r].copyOf().also { it[r] += lambda * (ata[r][r] + 1e-3) + 1e-9 }
                }
                val d = solve(m, atb.copyOf())
                val q = DoubleArray(PARAMS) { p[it] + d[it] }
                for (k in 0 until MAX_STAGES) {
                    q[k * 3] = q[k * 3].coerceIn(ln(20.0), ln(18000.0))
                    q[k * 3 + 1] = q[k * 3 + 1].coerceIn(-15.0, 15.0)
                    q[k * 3 + 2] = q[k * 3 + 2].coerceIn(ln(0.3), ln(8.0))
                }
                val ny = sum(q, fs)
                val c = cost(ny)
                if (c < best) {
                    improved = best - c > best * 1e-5
                    p = q; y = ny; best = c
                    lambda = max(lambda / 4, 1e-7)
                    break
                }
                lambda *= 4
            }
            if (!improved) break
        }
        return p to best
    }

    private fun dot(a: DoubleArray, b: DoubleArray): Double {
        var s = 0.0
        for (i in a.indices) s += a[i] * b[i]
        return s
    }

    /** 高斯消去法（部分樞軸）。 */
    private fun solve(m: Array<DoubleArray>, b: DoubleArray): DoubleArray {
        val n = b.size
        for (c in 0 until n) {
            val pivot = (c until n).maxBy { abs(m[it][c]) }
            val row = m[c]; m[c] = m[pivot]; m[pivot] = row
            val t = b[c]; b[c] = b[pivot]; b[pivot] = t
            if (abs(m[c][c]) < 1e-15) continue
            for (r in c + 1 until n) {
                val f = m[r][c] / m[c][c]
                if (f == 0.0) continue
                for (k in c until n) m[r][k] -= f * m[c][k]
                b[r] -= f * b[c]
            }
        }
        val x = DoubleArray(n)
        for (r in n - 1 downTo 0) {
            var s = b[r]
            for (k in r + 1 until n) s -= m[r][k] * x[k]
            x[r] = if (abs(m[r][r]) < 1e-15) 0.0 else s / m[r][r]
        }
        return x
    }
}
