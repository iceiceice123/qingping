package com.qingping.app

import android.content.Context
import android.content.Intent
import org.json.JSONObject

object RuleStore {
    const val PREFS = "qingping_rules"
    const val KEY_CONFIG = "config_json"
    const val ACTION_CONFIG_CHANGED = "com.qingping.app.CONFIG_CHANGED"

    @Volatile
    private var cachedSpec: DefaultSpec? = null

    fun spec(context: Context): DefaultSpec {
        cachedSpec?.let { return it }
        return synchronized(this) {
            cachedSpec ?: run {
                val json = context.applicationContext.assets.open("default-config.json")
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
                RuleEngine.parseSpec(json).also { cachedSpec = it }
            }
        }
    }

    fun load(context: Context): AppConfig {
        val spec = spec(context)
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CONFIG, null) ?: return RuleEngine.createDefaultConfig(spec)
        return runCatching {
            RuleEngine.normalizeConfig(JSONObject(raw), spec)
        }.getOrElse {
            RuleEngine.createDefaultConfig(spec)
        }
    }

    fun save(context: Context, config: AppConfig) {
        val appContext = context.applicationContext
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CONFIG, RuleEngine.toJson(config).toString())
            .apply()
        appContext.sendBroadcast(Intent(ACTION_CONFIG_CHANGED).setPackage(appContext.packageName))
    }
}
