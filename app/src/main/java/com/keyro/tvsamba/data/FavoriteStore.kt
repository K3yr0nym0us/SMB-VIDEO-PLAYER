package com.keyro.tvsamba.data

import android.content.Context
import org.json.JSONArray

data class Favorite(
    val path: String,
    val label: String
)

class FavoriteStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(config: ConnectionConfig): List<Favorite> {
        val raw = prefs.getString(keyFor(config), null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.getJSONObject(index)
                    add(Favorite(item.getString("path"), item.getString("label")))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(config: ConnectionConfig, favorites: List<Favorite>) {
        val array = JSONArray()
        favorites.forEach { favorite ->
            array.put(
                org.json.JSONObject()
                    .put("path", favorite.path)
                    .put("label", favorite.label)
            )
        }
        prefs.edit().putString(keyFor(config), array.toString()).apply()
    }

    fun contains(config: ConnectionConfig, path: String): Boolean {
        return load(config).any { it.path == path }
    }

    private fun keyFor(config: ConnectionConfig): String {
        return "favorites_${Integer.toHexString(config.connectionKey.hashCode())}"
    }

    private companion object {
        const val PREFS_NAME = "tv_smb_favorites"
    }
}
