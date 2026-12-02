package com.palash.flagship

import android.app.Application
import android.content.Context
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class MainVm(app: Application) : AndroidViewModel(app) {
    private val mgr = AdbManager.get(app)
    private val prefs = app.getSharedPreferences("ft", Context.MODE_PRIVATE)

    var status by mutableStateOf("Not connected"); private set
    var connected by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var autoReapply by mutableStateOf(prefs.getBoolean("auto", true)); private set
    var consoleOut by mutableStateOf(""); private set
    var snapA by mutableStateOf<Map<String, String>?>(null); private set
    var snapB by mutableStateOf<Map<String, String>?>(null); private set
    val states = mutableStateMapOf<String, Boolean>()
    val notes = mutableStateMapOf<String, String>()
    val custom = mutableStateListOf<Toggle>()
    val all: List<Toggle> get() = Toggles.builtIn + custom

    init { loadCustom(); tryAutoConnect() }

    private suspend fun sh(cmd: String): String = withContext(Dispatchers.IO) {
        val s = mgr.openStream("shell:$cmd")
        try { readAll(s.openInputStream()) } finally { runCatching { s.close() } }
    }

    // libadb-android throws "Stream closed" at end of output instead of returning -1, so treat that as EOF.
    private fun readAll(ins: java.io.InputStream): String {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(4096)
        try {
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
            }
        } catch (e: java.io.IOException) {
            if (e.message?.contains("closed", ignoreCase = true) != true) throw e
        }
        return out.toString("UTF-8").trim()
    }

    // ---------- connection ----------
    private suspend fun connectNow(): Boolean {
        val port = AdbManager.discoverConnectPort(getApplication())
        if (port == null) { status = "Wireless debugging not found. Turn it on (Wi-Fi required)."; return false }
        return withContext(Dispatchers.IO) { mgr.connect("127.0.0.1", port) }
    }

    private fun tryAutoConnect() = viewModelScope.launch {
        try { if (connectNow()) onConnected() } catch (_: Throwable) {}
    }

    private suspend fun onConnected() {
        connected = true; status = "Connected"
        refreshStatesInternal()
        if (autoReapply) reapplyInternal()
    }

    fun pair(port: String, code: String) = viewModelScope.launch {
        busy = true; status = "Pairing…"
        try {
            val ok = withContext(Dispatchers.IO) { mgr.pair("127.0.0.1", port.trim().toInt(), code.trim()) }
            status = if (ok) "Paired. Now tap Connect." else "Pairing failed. Check the code and port."
        } catch (e: Throwable) { status = "Pair error: ${e.message}" }
        busy = false
    }

    fun connect() = viewModelScope.launch {
        busy = true; status = "Connecting…"
        try {
            if (connectNow()) onConnected()
            else if (!status.startsWith("Wireless")) status = "Connect failed. Pair first."
        } catch (e: Throwable) { status = "Connect error: ${e.message}" }
        busy = false
    }

    @JvmName("changeAutoReapply")
    fun setAutoReapply(v: Boolean) { autoReapply = v; prefs.edit().putBoolean("auto", v).apply() }

    // ---------- toggles ----------
    private suspend fun refreshStatesInternal() {
        for (t in all) states[t.id] = runCatching { sh(t.probe) == t.onValue }.getOrDefault(false)
    }

    fun refreshStates() = viewModelScope.launch { if (connected) refreshStatesInternal() }

    fun set(t: Toggle, enable: Boolean) = viewModelScope.launch {
        busy = true
        try {
            val isProp = t.on.firstOrNull()?.startsWith("setprop ") == true
            if (enable && isProp) {
                // remember the original value so "off" can restore it (empty values are rejected by the system)
                val cur = sh(t.probe)
                if (cur != t.onValue) prefs.edit().putString("orig_${t.id}", cur).apply()
            }
            val cmds = when {
                enable -> t.on
                isProp -> {
                    val key = t.on.first().split(" ")[1]
                    val o = prefs.getString("orig_${t.id}", "").orEmpty().ifBlank { "0" }
                    listOf("setprop $key '${o.replace("'", "")}'")
                }
                else -> t.off
            }
            val out = cmds.map { sh(it) }.filter { it.isNotBlank() }.joinToString("\n")
            val now = sh(t.probe) == t.onValue
            states[t.id] = now
            notes[t.id] = when {
                enable && now -> "Applied ✓"
                !enable && !now -> "Reverted ✓"
                else -> "System rejected it. ${out.take(160)}"
            }
            val ids = prefs.getStringSet("on", emptySet())!!.toMutableSet()
            if (enable && now) ids += t.id else ids -= t.id
            prefs.edit().putStringSet("on", ids).apply()
        } catch (e: Throwable) { notes[t.id] = "Error: ${e.message}" }
        busy = false
    }

    private suspend fun reapplyInternal() {
        val ids = prefs.getStringSet("on", emptySet())!!
        for (t in all.filter { it.id in ids }) {
            runCatching { t.on.forEach { sh(it) }; states[t.id] = sh(t.probe) == t.onValue }
        }
    }

    fun reapply() = viewModelScope.launch { if (connected) { busy = true; reapplyInternal(); busy = false } }

    // ---------- flag hunter ----------
    private suspend fun snapshot(): Map<String, String> {
        val m = linkedMapOf<String, String>()
        for (ns in listOf("system", "secure", "global")) {
            sh("settings list $ns").lines().forEach { l ->
                val i = l.indexOf('='); if (i > 0) m["$ns:${l.substring(0, i)}"] = l.substring(i + 1)
            }
        }
        val re = Regex("^\\[(.*?)\\]: \\[(.*)\\]$")
        sh("getprop").lines().forEach { l -> re.find(l)?.let { m["prop:${it.groupValues[1]}"] = it.groupValues[2] } }
        sh("pm list features").lines().forEach { l ->
            if (l.startsWith("feature:")) m["feature:" + l.removePrefix("feature:").substringBefore('=')] = "1"
        }
        return m
    }

    fun takeSnapshot(isA: Boolean) = viewModelScope.launch {
        if (!connected) return@launch
        busy = true
        try { val s = snapshot(); if (isA) snapA = s else snapB = s } catch (e: Throwable) { status = "Snapshot error: ${e.message}" }
        busy = false
    }

    fun diff(): List<Triple<String, String?, String?>> {
        val a = snapA ?: return emptyList(); val b = snapB ?: return emptyList()
        return (a.keys + b.keys).distinct().filter { a[it] != b[it] }.sorted().map { Triple(it, a[it], b[it]) }
    }

    fun scan(q: String): List<Pair<String, String>> {
        val m = snapB ?: snapA ?: return emptyList()
        return m.filter { it.key.contains(q, true) || it.value.contains(q, true) }.map { it.key to it.value }.sortedBy { it.first }
    }

    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    fun makeToggle(key: String, old: String?, new: String?) {
        val ns = key.substringBefore(':'); val k = key.substringAfter(':')
        val t = when (ns) {
            "system", "secure", "global" -> Toggle(
                "c_$key", "$ns/$k", "Custom toggle from Flag Hunter", Confidence.LIKELY,
                on = listOf(if (new == null) "settings delete $ns $k" else "settings put $ns $k ${q(new)}"),
                off = listOf(if (old == null) "settings delete $ns $k" else "settings put $ns $k ${q(old)}"),
                probe = "settings get $ns $k", onValue = new ?: "null", custom = true
            )
            "prop" -> Toggle(
                "c_$key", "prop $k", "Custom toggle from Flag Hunter", Confidence.EXPERIMENTAL,
                on = listOf("setprop $k ${q(new ?: "")}"), off = listOf("setprop $k ${q(old ?: "")}"),
                probe = "getprop $k", onValue = new ?: "", custom = true
            )
            else -> return
        }
        if (custom.none { it.id == t.id }) { custom += t; saveCustom() }
    }

    fun removeCustom(t: Toggle) { custom.removeAll { it.id == t.id }; saveCustom() }

    private fun saveCustom() {
        val arr = JSONArray()
        custom.forEach { t ->
            arr.put(JSONObject().put("id", t.id).put("title", t.title).put("on", JSONArray(t.on))
                .put("off", JSONArray(t.off)).put("probe", t.probe).put("v", t.onValue))
        }
        prefs.edit().putString("custom", arr.toString()).apply()
    }

    private fun loadCustom() {
        val arr = JSONArray(prefs.getString("custom", "[]"))
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            fun list(n: String) = o.getJSONArray(n).let { a -> (0 until a.length()).map { a.getString(it) } }
            custom += Toggle(o.getString("id"), o.getString("title"), "Custom toggle", Confidence.LIKELY,
                list("on"), list("off"), o.getString("probe"), o.getString("v"), true)
        }
    }

    // ---------- console ----------
    fun run(cmd: String) = viewModelScope.launch {
        if (!connected) { consoleOut = "Not connected."; return@launch }
        busy = true
        consoleOut = try { sh(cmd).ifBlank { "(no output)" } } catch (e: Throwable) { "Error: ${e.message}" }
        busy = false
    }
}
