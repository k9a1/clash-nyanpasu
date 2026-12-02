package org.nyanpasu.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ProfileEntry(
    val id: String,
    val name: String,
    val path: String,
    val sourceUrl: String? = null,
    val updatedAt: Long? = null
)

class ProfileStore(context: Context) {
    private val prefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private val directory = File(context.filesDir, "profiles").apply { mkdirs() }

    fun all(): List<ProfileEntry> {
        val array = runCatching { JSONArray(prefs.getString("items", "[]")) }.getOrNull()
            ?: JSONArray()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val path = item.optString("path")
                if (path.isNotBlank() && File(path).isFile) {
                    add(ProfileEntry(
                        id = item.optString("id"),
                        name = item.optString("name", File(path).name),
                        path = path,
                        sourceUrl = item.optString("url").takeIf(String::isNotBlank),
                        updatedAt = item.optLong("updatedAt").takeIf { it > 0L }
                    ))
                }
            }
        }
    }

    fun activeId(): String? = prefs.getString("activeId", null)

    fun setActive(id: String) {
        prefs.edit().putString("activeId", id).apply()
    }

    fun importLocal(context: Context, uri: android.net.Uri): ProfileEntry {
        val name = (uri.lastPathSegment ?: "profile.yaml")
            .substringAfterLast('/')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "profile.yaml" }
        val target = uniqueFile(name)
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Unable to open selected file")
        return save(ProfileEntry(java.util.UUID.randomUUID().toString(), name, target.absolutePath))
    }

    fun addSubscription(name: String, rawUrl: String): ProfileEntry {
        val url = URL(rawUrl.trim())
        require(url.protocol == "https" || url.protocol == "http") { "Only HTTP(S) subscription URLs are supported" }
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "clash.meta ClashNyanpasu-Android/0.1")
            setRequestProperty("Accept", "application/yaml, text/yaml, text/plain, */*")
        }
        try {
            connection.connect()
            check(connection.responseCode in 200..299) { "Subscription server returned HTTP ${connection.responseCode}" }
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= 10 * 1024 * 1024) { "Subscription is larger than 10 MB" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            val yaml = bytes.toString(Charsets.UTF_8)
            require(yaml.isNotBlank()) { "Subscription response is empty" }
            require(yaml.contains("proxies:") || yaml.contains("proxy-providers:") ||
                yaml.contains("proxy-groups:") || yaml.contains("mixed-port:") ||
                yaml.contains("port:")) {
                "The URL did not return a recognizable Mihomo YAML configuration"
            }
            val id = java.util.UUID.randomUUID().toString()
            val file = uniqueFile("${safeName(name)}.yaml")
            file.writeText(yaml, Charsets.UTF_8)
            return save(ProfileEntry(id, name.ifBlank { "Subscription" }, file.absolutePath, rawUrl.trim(), System.currentTimeMillis()))
        } finally {
            connection.disconnect()
        }
    }

    fun refresh(entry: ProfileEntry): ProfileEntry {
        val url = entry.sourceUrl ?: error("This profile is not a subscription")
        val replacement = addSubscription(entry.name, url)
        delete(entry.id)
        setActive(replacement.id)
        return replacement
    }

    fun delete(id: String) {
        val entry = all().firstOrNull { it.id == id } ?: return
        File(entry.path).delete()
        val remaining = all().filterNot { it.id == id }
        persist(remaining)
        if (activeId() == id) prefs.edit().remove("activeId").apply()
    }

    private fun save(entry: ProfileEntry): ProfileEntry {
        val updated = all().filterNot { it.id == entry.id } + entry
        persist(updated)
        if (activeId() == null) setActive(entry.id)
        return entry
    }

    private fun persist(entries: List<ProfileEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(JSONObject()
                .put("id", entry.id)
                .put("name", entry.name)
                .put("path", entry.path)
                .put("url", entry.sourceUrl ?: "")
                .put("updatedAt", entry.updatedAt ?: 0L))
        }
        prefs.edit().putString("items", array.toString()).apply()
    }

    private fun uniqueFile(name: String): File {
        val safe = safeName(name)
        var file = File(directory, safe)
        var index = 1
        while (file.exists()) {
            val stem = safe.substringBeforeLast('.', safe)
            val ext = safe.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
            file = File(directory, "$stem-${index++}$ext")
        }
        return file
    }

    private fun safeName(value: String): String =
        value.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_').ifBlank { "profile" }
}
