package com.dx9901mk5.twsheadphones.rcsp

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 一組使用者自訂 EQ：名稱可改，gains 為 [Peq.FREQS] 各頻段的增益（dB）；空 gains 表示尚未儲存。 */
data class EqSlot(val name: String, val gains: List<Int>)

/**
 * 五組自訂 EQ 存在手機端（SharedPreferences）。
 * 耳機不保存自訂 EQ，由 App 套用時送出，重新連線後再送一次。
 */
object EqSlots {
    const val COUNT = 5
    private const val PREF = "eq_slots"
    private const val KEY = "slots"

    fun load(context: Context, defaultName: (Int) -> String): List<EqSlot> {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, null)
        val saved = runCatching {
            val arr = JSONArray(raw ?: "[]")
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                val g = o.optJSONArray("gains") ?: JSONArray()
                EqSlot(o.optString("name"), List(g.length()) { g.getInt(it) })
            }
        }.getOrDefault(emptyList())
        return List(COUNT) { i ->
            val s = saved.getOrNull(i)
            EqSlot(s?.name?.takeIf { it.isNotBlank() } ?: defaultName(i + 1), s?.gains.orEmpty())
        }
    }

    fun save(context: Context, slots: List<EqSlot>) {
        val arr = JSONArray()
        slots.forEach { s ->
            arr.put(JSONObject().put("name", s.name).put("gains", JSONArray(s.gains)))
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }
}
