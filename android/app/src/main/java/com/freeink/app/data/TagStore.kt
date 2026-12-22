package com.freeink.app.data

import android.content.Context

data class SavedTag(
    val address: String,
    val name: String,
    val alias: String = "",
    val width: Int? = null,
    val height: Int? = null,
)

class TagStore(context: Context) {
    private val preferences = context.getSharedPreferences("freeink", Context.MODE_PRIVATE)

    fun save(tag: SavedTag) {
        preferences.edit()
            .putString("tag.address", tag.address)
            .putString("tag.name", tag.name)
            .putString("tag.alias", tag.alias)
            .putInt("tag.width", tag.width ?: 0)
            .putInt("tag.height", tag.height ?: 0)
            .apply()
    }

    fun load(): SavedTag? {
        val address = preferences.getString("tag.address", null) ?: return null
        val name = preferences.getString("tag.name", null) ?: return null
        val width = preferences.getInt("tag.width", 0).takeIf { it > 0 }
        val height = preferences.getInt("tag.height", 0).takeIf { it > 0 }
        return SavedTag(
            address = address,
            name = name,
            alias = preferences.getString("tag.alias", "").orEmpty(),
            width = width,
            height = height,
        )
    }
}
