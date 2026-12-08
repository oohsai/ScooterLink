package dev.hnesslink

import android.content.Context

/** Small app-private store: last bike, its AES key, button map, settings. */
class Store(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("hnesslink", Context.MODE_PRIVATE)

    var lastAddress: String?
        get() = prefs.getString("lastAddress", null)
        set(v) = prefs.edit().putString("lastAddress", v).apply()

    fun key(address: String): ByteArray? =
        prefs.getString("key.$address", null)?.let { h -> ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() } }

    fun saveKey(address: String, key: ByteArray) =
        prefs.edit().putString("key.$address", key.joinToString("") { "%02x".format(it) }).apply()

    fun deleteKey(address: String) = prefs.edit().remove("key.$address").apply()

    fun buttonMap(): ButtonMap = ButtonMap.parse(prefs.getString("buttonMap", null))
    fun saveButtonMap(map: ButtonMap) = prefs.edit().putString("buttonMap", map.serialize()).apply()

    fun settings(): Settings = Settings(
        explore = prefs.getBoolean("explore", false),
        registerColours = prefs.getBoolean("registerColours", false),
        requestPhoneScreen = prefs.getBoolean("requestPhoneScreen", false),
        keepScreenOn = prefs.getBoolean("keepScreenOn", true),
    )

    fun saveSettings(s: Settings) = prefs.edit()
        .putBoolean("explore", s.explore)
        .putBoolean("registerColours", s.registerColours)
        .putBoolean("requestPhoneScreen", s.requestPhoneScreen)
        .putBoolean("keepScreenOn", s.keepScreenOn)
        .apply()
}
