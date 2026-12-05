package com.grabber.app

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

sealed interface DlState {
    data object Idle : DlState
    data class Running(val percent: Float, val text: String) : DlState
    data class Done(val name: String, val where: String) : DlState
    data class Failed(val message: String) : DlState
}

object Engine {
    val ready = MutableStateFlow(false)
    val status = MutableStateFlow("Загрузка движка…")
    val state = MutableStateFlow<DlState>(DlState.Idle)
}

data class Item(val name: String, val uri: String, val audio: Boolean)

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("grabber", Context.MODE_PRIVATE)

    fun dest(c: Context): String = sp(c).getString("dest", "phone") ?: "phone"
    fun setDest(c: Context, v: String) = sp(c).edit().putString("dest", v).apply()

    fun usb(c: Context): String? = sp(c).getString("usb", null)
    fun setUsb(c: Context, v: String) = sp(c).edit().putString("usb", v).apply()

    fun history(c: Context): List<Item> {
        val raw = sp(c).getString("history", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Item(o.getString("name"), o.getString("uri"), o.getBoolean("audio"))
        }
    }

    private fun saveHistory(c: Context, list: List<Item>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("name", it.name).put("uri", it.uri).put("audio", it.audio))
        }
        sp(c).edit().putString("history", arr.toString()).apply()
    }

    @Synchronized
    fun addHistory(c: Context, item: Item) = saveHistory(c, listOf(item) + history(c))

    @Synchronized
    fun removeHistory(c: Context, item: Item) =
        saveHistory(c, history(c).filter { it.uri != item.uri })
}
