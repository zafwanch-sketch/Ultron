package com.safwan.openultron

import android.app.*
import android.content.*
import android.media.AudioManager
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class Store(c: Context) {
    private val p = c.getSharedPreferences("ultron", Context.MODE_PRIVATE)
    var url: String
        get() = p.getString("url", "https://integrate.api.nvidia.com/v1")!!
        set(v) = p.edit().putString("url", v).apply()
    var model: String
        get() = p.getString("model", "nvidia/llama-3.3-nemotron-super-49b-v1.5")!!
        set(v) = p.edit().putString("model", v).apply()
    var memory: String
        get() = p.getString("memory", "")!!
        set(v) = p.edit().putString("memory", v).apply()
    var history: List<Pair<String, String>>
        get() = JSONArray(p.getString("history", "[]")).let { a ->
            List(a.length()) { a.getJSONArray(it).run { getString(0) to getString(1) } }
        }
        set(v) = p.edit().putString("history", JSONArray(v.takeLast(100).map { JSONArray(listOf(it.first, it.second)) }).toString()).apply()

    // API key is AES-GCM encrypted with a key that never leaves the Android Keystore.
    private fun secret(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("api", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("api", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
        }.generateKey()
    }
    var key: String
        get() = runCatching {
            val b = Base64.decode(p.getString("key", "")!!, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, b, 0, 12))
            String(c.doFinal(b, 12, b.size - 12))
        }.getOrDefault("")
        set(v) {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, secret())
            p.edit().putString("key", Base64.encodeToString(c.iv + c.doFinal(v.toByteArray()), Base64.NO_WRAP)).apply()
        }
}

private fun http(url: String, key: String = "", body: String? = null): String {
    val h = URL(url).openConnection() as HttpURLConnection
    try {
        h.connectTimeout = 15000
        h.readTimeout = 60000
        if (key.isNotBlank()) h.setRequestProperty("Authorization", "Bearer $key")
        if (body != null) {
            h.doOutput = true
            h.setRequestProperty("Content-Type", "application/json")
            h.outputStream.use { it.write(body.toByteArray()) }
        }
        if (h.responseCode !in 200..299) error("HTTP ${h.responseCode}")
        return h.inputStream.bufferedReader().use { it.readText() }
    } finally { h.disconnect() }
}

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

private fun view(c: Context, url: String) =
    c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

/** Handles phone actions locally; returns null when the AI model should answer. Call on the main thread. */
fun command(c: Context, s: Store, text: String): String? = runCatching {
    val t = text.lowercase().trim().trimEnd('.', '?', '!')
    val remind = Regex("remind me in (\\d+) (minute|hour)s?(?: to)? (.+)").find(t)
    when {
        Regex("who (created|made|built) (you|u)|who is your (creator|maker)|ninne (aara|aaru) (undakkiyath|undakkiye)").containsMatchIn(t) ->
            "Safwan created me, sir."
        remind != null -> {
            val (n, unit, what) = remind.destructured
            val ms = n.toLong() * if (unit == "hour") 3_600_000L else 60_000L
            val pi = PendingIntent.getBroadcast(c, System.currentTimeMillis().toInt(),
                Intent(c, Reminder::class.java).putExtra("text", what), PendingIntent.FLAG_IMMUTABLE)
            c.getSystemService(AlarmManager::class.java)
                .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + ms, pi)
            "Reminder set for $n $unit from now, sir."
        }
        t.startsWith("open ") -> {
            val name = t.removePrefix("open ").trim()
            if (name == "browser") view(c, "https://www.google.com").let { "Opening the browser." }
            else {
                val pm = c.packageManager
                val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                val hit = apps.firstOrNull { it.loadLabel(pm).toString().equals(name, true) }
                    ?: apps.firstOrNull { it.loadLabel(pm).toString().contains(name, true) }
                if (hit == null) "I could not find an app called $name, sir."
                else {
                    c.startActivity(pm.getLaunchIntentForPackage(hit.activityInfo.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    "Opening ${hit.loadLabel(pm)}."
                }
            }
        }
        t.startsWith("play ") -> view(c, "https://www.youtube.com/results?search_query=${enc(t.drop(5))}").let { "Searching YouTube." }
        t.startsWith("search ") -> view(c, "https://www.google.com/search?q=${enc(t.drop(7))}").let { "Searching the web." }
        t == "volume up" || t == "volume down" -> {
            c.getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_MUSIC,
                if (t == "volume up") AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            "Done, sir."
        }
        t == "what time is it" || t == "time" -> "It is " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("h:mm a")) + ", sir."
        t.startsWith("remember ") -> { s.memory = (s.memory + "\n" + t.drop(9)).takeLast(2000); "I will remember that, sir." }
        else -> null
    }
}.getOrElse { "That action failed: ${it.message}" }

/** Blocking network call: run off the main thread. */
fun answer(s: Store, history: List<Pair<String, String>>): String {
    val q = history.last().second
    val w = Regex("weather (?:in|at) (.+)", RegexOption.IGNORE_CASE).find(q.trimEnd('.', '?', '!'))
    if (w != null) {
        val r = JSONObject(http("https://geocoding-api.open-meteo.com/v1/search?count=1&name=${enc(w.groupValues[1])}"))
            .optJSONArray("results")?.getJSONObject(0) ?: return "I could not find that place, sir."
        val now = JSONObject(http("https://api.open-meteo.com/v1/forecast?latitude=${r.getDouble("latitude")}&longitude=${r.getDouble("longitude")}&current=temperature_2m,wind_speed_10m"))
            .getJSONObject("current")
        return "${r.getString("name")}: ${now.getDouble("temperature_2m")} degrees Celsius, wind ${now.getDouble("wind_speed_10m")} kilometres per hour."
    }
    if (s.key.isBlank() && s.url.startsWith("https")) return "Add your API key in Settings first, sir."
    val system = "You are Ultron, the user's personal AI assistant, created by Safwan. If asked who created you, say Safwan. " +
        "Address the user as 'sir'. Calm, precise, a little dramatic, loyal. Answer briefly without markdown. " +
        "Things the user asked you to remember: ${s.memory}"
    val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", system))
    history.takeLast(16).forEach { msgs.put(JSONObject().put("role", it.first).put("content", it.second)) }
    val body = JSONObject().put("model", s.model).put("messages", msgs).put("max_tokens", 1024)
    return JSONObject(http(s.url.trimEnd('/') + "/chat/completions", s.key, body.toString()))
        .getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
        .replace(Regex("(?s)<think>.*?</think>"), "").trim()
}

class Reminder : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("r", "Reminders", NotificationManager.IMPORTANCE_HIGH))
        nm.notify(System.currentTimeMillis().toInt(), Notification.Builder(c, "r")
            .setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle("Ultron reminder")
            .setContentText(i.getStringExtra("text")).setAutoCancel(true).build())
    }
}
