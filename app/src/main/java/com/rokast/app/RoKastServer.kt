package com.rokast.app

import android.content.Context
import android.net.wifi.WifiManager
import android.text.format.Formatter
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

 data class MediaItem(val id: String = UUID.randomUUID().toString(), val title: String, val url: String, val mime: String = "video/*")

object MediaQueue {
    val items = CopyOnWriteArrayList<MediaItem>()
    @Volatile var updatedAt: Long = System.currentTimeMillis()
    fun add(item: MediaItem) {
        items.removeAll { it.url == item.url }
        items.add(0, item)
        while (items.size > 100) items.removeAt(items.lastIndex)
        updatedAt = System.currentTimeMillis()
    }
    fun clear() { items.clear(); updatedAt = System.currentTimeMillis() }
    fun json(): String = JSONObject().apply {
        put("items", JSONArray().also { a -> items.forEach { a.put(JSONObject().put("id", it.id).put("title", it.title).put("url", it.url).put("mime", it.mime)) } })
        put("updatedAt", updatedAt)
    }.toString()
}

class RoKastServer : NanoHTTPD(8765) {
    override fun serve(session: IHTTPSession): Response {
        return when (session.uri) {
            "/api/health" -> newFixedLengthResponse(Response.Status.OK, "application/json", "{\"app\":\"RoKast\",\"status\":\"ok\",\"protocol\":1}")
            "/api/queue" -> newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", MediaQueue.json())
            else -> newFixedLengthResponse(Response.Status.NOT_FOUND, "application/json", "{\"error\":\"not_found\"}")
        }.also { it.addHeader("Access-Control-Allow-Origin", "*") }
    }
}

fun localIp(context: Context): String {
    return try {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        Formatter.formatIpAddress(wifi.connectionInfo.ipAddress).takeIf { it != "0.0.0.0" } ?: "Verifique o Wi-Fi"
    } catch (_: Exception) { "Verifique o Wi-Fi" }
}
