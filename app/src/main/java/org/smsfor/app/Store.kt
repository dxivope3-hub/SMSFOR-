package org.smsfor.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Rule(val sender: String, val text: String, val phone: String, val contains: Boolean, val enabled: Boolean)
object Store {
    fun prefs(c: Context) = c.getSharedPreferences("smsfor", Context.MODE_PRIVATE)
    fun rules(c: Context): List<Rule> {
        val a = JSONArray(prefs(c).getString("rules", "[]"))
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Rule(o.getString("sender"), o.optString("text"), o.getString("phone"), o.optBoolean("contains"), o.optBoolean("enabled", true))
        }
    }
    fun save(c: Context, rules: List<Rule>) {
        val a = JSONArray()
        rules.forEach { r -> a.put(JSONObject().put("sender",r.sender).put("text",r.text).put("phone",r.phone).put("contains",r.contains).put("enabled",r.enabled)) }
        prefs(c).edit().putString("rules",a.toString()).apply()
    }
    @Synchronized fun log(c: Context, message: String) {
        val p = prefs(c)
        val date = java.text.SimpleDateFormat("dd.MM HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
        val lines = ("$date  $message\n" + p.getString("log","")).lines().take(200).joinToString("\n")
        p.edit().putString("log",lines).apply()
    }
}
