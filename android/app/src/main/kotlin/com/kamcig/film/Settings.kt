package com.kamcig.film

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** The app's own settings. Every one is a line here, is remembered at once, and redraws whatever shows it. */
class Settings(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private fun <T> kept(first: T, read: (String) -> T, write: (T) -> String) = object : ReadWriteProperty<Any?, T> {
        private var state by mutableStateOf(first); private var known = false
        override fun getValue(thisRef: Any?, property: KProperty<*>): T { if (!known) { known = true; store.getString(property.name, null)?.let { s -> runCatching { read(s) }.onSuccess { state = it } } }; return state }
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) { known = true; state = value; store.edit { putString(property.name, write(value)) } }
    }
    private fun flag(first: Boolean) = kept(first, String::toBoolean, Boolean::toString)
    private fun number(first: Int) = kept(first, String::toInt, Int::toString)

    var film by kept("twilight640", { it }, { it })
    var format by kept(Format.FULL, Format::valueOf, Format::name)
    var quality by number(92)
    var album by kept("Kamcig Film", { it }, { it })     // folder inside Pictures
    var clips by flag(false)                   // offers photos with a filter as short clips too
    var autoDevelop by flag(true)              // develop new shots at once instead of on tap
    var location by flag(false)
    var grid by flag(true)
    var level by flag(true)
    var histogram by flag(true)
    var zebra by flag(false)
    var peaking by flag(true)                  // only shows in manual focus
    var volumeShutter by flag(true)
    var haptics by flag(true)
    var frames by number(0)                    // RAW frames merged into one photo; 0 = as many as the light asks for
    /** Looks saved under a name. */
    var presets: List<Pair<String, Look>> by kept(emptyList(), { s -> val a = JSONArray(s); List(a.length()) { a.getJSONObject(it).run { getString("name") to Look.of(getJSONObject("look")) } } }, { l -> JSONArray(l.map { JSONObject().put("name", it.first).put("look", it.second.json()) }).toString() })
}
