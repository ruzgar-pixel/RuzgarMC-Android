package com.tungsten.fcl.ruzgar

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Telefonda kayitli tutulan Minecraft sunucusu. */
data class SavedServer(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val note: String = ""
) {
    /** Oyun istemcisine yazilan adres: varsayilan port (25565) yazilmaz. */
    val address: String get() = if (port == 25565) host else "$host:$port"
}

/** Kayitli sunuculari SharedPreferences icinde JSON olarak saklar. */
object RuzgarServersStore {
    private const val PREFS = "ruzgar_servers"
    private const val KEY = "servers"

    fun load(context: Context): List<SavedServer> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return emptyList()
        val out = ArrayList<SavedServer>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "")
                val host = o.optString("host", "")
                val port = o.optInt("port", 25565)
                if (id.isBlank() || host.isBlank() || port !in 1..65535) continue
                val name = o.optString("name", "").trim().ifBlank { host }
                out.add(SavedServer(id, name, host, port, o.optString("note", "")))
            }
        }
        return out
    }

    fun save(context: Context, servers: List<SavedServer>) {
        val arr = JSONArray()
        servers.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("host", s.host)
                    put("port", s.port)
                    put("note", s.note)
                }
            )
        }
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, arr.toString())
            .apply()
    }
}
