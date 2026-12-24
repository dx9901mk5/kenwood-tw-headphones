package com.dx9901mk5.twsheadphones.rcsp

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 使用者勾選的耳機；viaSpp 記住這支耳機要用 SPP 還是 BLE 連線。 */
data class SavedDevice(val address: String, val name: String, val viaSpp: Boolean = false)

/** 勾選清單存在手機端，重開 App 仍保留。 */
object SavedDevices {
    private const val PREF = "saved_devices"
    private const val KEY = "devices"

    fun load(context: Context): List<SavedDevice> = runCatching {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, null)
        val arr = JSONArray(raw ?: "[]")
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            SavedDevice(o.getString("address"), o.getString("name"), o.optBoolean("spp"))
        }
    }.getOrDefault(emptyList())

    fun save(context: Context, devices: List<SavedDevice>) {
        val arr = JSONArray()
        devices.forEach {
            arr.put(JSONObject().put("address", it.address).put("name", it.name).put("spp", it.viaSpp))
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }
}
