package com.rokast.app

import android.content.Context
import android.net.wifi.WifiManager
import android.text.format.Formatter
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** Media catalog exposed to Roku Media Player through UPnP AV / DLNA. */
data class MediaItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val mime: String = guessMime(url)
)

object MediaQueue {
    val items = java.util.concurrent.CopyOnWriteArrayList<MediaItem>()
    @Volatile var updatedAt: Long = System.currentTimeMillis()
    fun add(item: MediaItem) {
        items.removeAll { it.url == item.url }
        items.add(0, item)
        while (items.size > 300) items.removeAt(items.lastIndex)
        updatedAt = System.currentTimeMillis()
    }
    fun clear() { items.clear(); updatedAt = System.currentTimeMillis() }
    fun find(id: String): MediaItem? = items.firstOrNull { it.id == id }
    fun json(): String = JSONObject().apply {
        put("items", JSONArray().also { a -> items.forEach { a.put(JSONObject().put("id", it.id).put("title", it.title).put("url", it.url).put("mime", it.mime)) } })
        put("updatedAt", updatedAt)
    }.toString()
}

fun guessMime(value: String): String {
    val path = runCatching { URL(value).path.lowercase() }.getOrDefault(value.substringBefore('?').lowercase())
    return when {
        path.endsWith(".mp4") || path.endsWith(".m4v") -> "video/mp4"
        path.endsWith(".mkv") -> "video/x-matroska"
        path.endsWith(".mov") -> "video/quicktime"
        path.endsWith(".mp3") -> "audio/mpeg"
        path.endsWith(".m3u8") -> "application/vnd.apple.mpegurl"
        path.endsWith(".m3u") -> "audio/x-mpegurl"
        path.endsWith(".jpg") || path.endsWith(".jpeg") -> "image/jpeg"
        path.endsWith(".png") -> "image/png"
        else -> "video/mp4" // DLNA profile fallback; actual codec support remains device-dependent.
    }
}

class RoKastServer(private val context: Context) : NanoHTTPD(8765) {
    private val running = AtomicBoolean(false)
    private var ssdpThread: Thread? = null
    private var ssdpSocket: DatagramSocket? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private val uuid = "uuid:${UUID.randomUUID()}"

    override fun start(timeout: Int, daemon: Boolean) {
        super.start(timeout, daemon)
        startSsdp()
    }

    override fun stop() {
        running.set(false)
        ssdpSocket?.close()
        ssdpThread?.interrupt()
        ssdpThread = null
        runCatching { multicastLock?.release() }
        multicastLock = null
        super.stop()
    }

    override fun serve(session: IHTTPSession): Response {
        val path = session.uri
        return when {
            path == "/api/health" -> xmlOrJson(Response.Status.OK, "application/json", "{\"app\":\"RoKast\",\"status\":\"ok\",\"protocol\":\"DLNA/UPnP AV\"}")
            path == "/api/queue" -> xmlOrJson(Response.Status.OK, "application/json; charset=utf-8", MediaQueue.json())
            path == "/device.xml" -> xmlResponse(deviceDescription())
            path == "/upnp/scpd/contentdirectory.xml" -> xmlResponse(contentDirectoryScpd())
            path == "/upnp/scpd/connectionmanager.xml" -> xmlResponse(connectionManagerScpd())
            path == "/upnp/control/contentdirectory" && session.method == Method.POST -> browse(session)
            path == "/upnp/control/connectionmanager" && session.method == Method.POST -> connectionManager(session)
            path.startsWith("/upnp/event/") && session.method.name == "SUBSCRIBE" -> subscriptionResponse()
            path.startsWith("/media/") -> streamMedia(session, path.removePrefix("/media/"))
            else -> newFixedLengthResponse(Response.Status.NOT_FOUND, "application/json", "{\"error\":\"not_found\"}")
        }.also {
            it.addHeader("Access-Control-Allow-Origin", "*")
            it.addHeader("Connection", "close")
        }
    }

    private fun startSsdp() {
        if (!running.compareAndSet(false, true)) return
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        multicastLock = wifi.createMulticastLock("RoKast-DLNA").apply { setReferenceCounted(false); acquire() }
        ssdpThread = Thread {
            try {
                val socket = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(1900))
                    soTimeout = 1000
                }
                ssdpSocket = socket
                val buffer = ByteArray(4096)
                while (running.get()) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        val request = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        if (request.startsWith("M-SEARCH", true)) {
                            val st = request.lineSequence().firstOrNull { it.startsWith("ST:", true) }
                                ?.substringAfter(':')?.trim() ?: ""
                            val targets = listOf("ssdp:all", "upnp:rootdevice", "urn:schemas-upnp-org:device:MediaServer:1", "urn:schemas-upnp-org:service:ContentDirectory:1")
                            if (targets.any { st.equals(it, true) }) {
                                val ip = localIp(context).takeIf { it != "0.0.0.0" } ?: continue
                                val location = "http://$ip:8765/device.xml"
                                val response = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nEXT:\r\nLOCATION: $location\r\nSERVER: Android/1.0 UPnP/1.1 RoKast/0.2\r\nST: $st\r\nUSN: $uuid::$st\r\n\r\n"
                                val bytes = response.toByteArray(Charsets.UTF_8)
                                socket.send(DatagramPacket(bytes, bytes.size, packet.address, packet.port))
                            }
                        }
                    } catch (_: java.net.SocketTimeoutException) { }
                    catch (_: Exception) { if (running.get()) continue }
                }
            } catch (_: Exception) { }
        }.apply { name = "RoKast-SSDP"; isDaemon = true; start() }
    }

    private fun browse(session: IHTTPSession): Response {
        val body = postBody(session)
        val objectId = Regex("<ObjectID>(.*?)</ObjectID>", RegexOption.IGNORE_CASE).find(body)?.groupValues?.get(1) ?: "0"
        val browseFlag = Regex("<BrowseFlag>(.*?)</BrowseFlag>", RegexOption.IGNORE_CASE).find(body)?.groupValues?.get(1) ?: "BrowseDirectChildren"
        val startIndex = Regex("<StartingIndex>(\\d+)</StartingIndex>", RegexOption.IGNORE_CASE).find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val requested = Regex("<RequestedCount>(\\d+)</RequestedCount>", RegexOption.IGNORE_CASE).find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 100
        val count = requested.coerceIn(1, 500)
        val ip = localIp(context)
        val didl: String
        val total: Int
        val returned: Int
        if (browseFlag.equals("BrowseMetadata", true)) {
            val metadata = when (objectId) {
                "0" -> "<container id=\"0\" parentID=\"-1\" restricted=\"1\"><dc:title>RoKast Android</dc:title><upnp:class>object.container</upnp:class></container>"
                "1" -> "<container id=\"1\" parentID=\"0\" restricted=\"1\"><dc:title>Vídeos e mídias</dc:title><upnp:class>object.container.storageFolder</upnp:class></container>"
                else -> MediaQueue.find(objectId)?.let { item ->
                    val mime = item.mime.substringBefore(';')
                    val klass = if (mime.startsWith("audio/")) "object.item.audioItem.musicTrack" else if (mime.startsWith("image/")) "object.item.imageItem.photo" else "object.item.videoItem"
                    "<item id=\"${xml(item.id)}\" parentID=\"1\" restricted=\"1\"><dc:title>${xml(item.title)}</dc:title><upnp:class>$klass</upnp:class><res protocolInfo=\"http-get:*:$mime:*\">http://$ip:8765/media/${item.id}</res></item>"
                }.orEmpty()
            }
            didl = metadata
            total = if (metadata.isBlank()) 0 else 1
            returned = total
        } else if (objectId == "0") {
            didl = "<container id=\"1\" parentID=\"0\" restricted=\"1\"><dc:title>Vídeos e mídias</dc:title><upnp:class>object.container.storageFolder</upnp:class></container>"
            total = 1
            returned = 1
        } else if (objectId == "1") {
            val list = MediaQueue.items.drop(startIndex).take(count)
            total = MediaQueue.items.size
            returned = list.size
            didl = list.joinToString("") { item ->
                val mime = item.mime.substringBefore(';')
                val protocol = "http-get:*:$mime:*"
                "<item id=\"${xml(item.id)}\" parentID=\"1\" restricted=\"1\"><dc:title>${xml(item.title)}</dc:title><upnp:class>${if (mime.startsWith("audio/")) "object.item.audioItem.musicTrack" else if (mime.startsWith("image/")) "object.item.imageItem.photo" else "object.item.videoItem"}</upnp:class><res protocolInfo=\"$protocol\">http://$ip:8765/media/${item.id}</res></item>"
            }
        } else {
            didl = ""; total = 0; returned = 0
        }
        val result = "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">$didl</DIDL-Lite>"
        val escaped = xml(result)
        val response = """<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:BrowseResponse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1"><Result>$escaped</Result><NumberReturned>$returned</NumberReturned><TotalMatches>$total</TotalMatches><UpdateID>${MediaQueue.updatedAt}</UpdateID></u:BrowseResponse></s:Body></s:Envelope>"""
        return xmlResponse(response).also { it.addHeader("EXT", ""); it.addHeader("Server", "Android/1.0 UPnP/1.1 RoKast/0.2") }
    }

    private fun connectionManager(session: IHTTPSession): Response {
        val body = postBody(session)
        val action = Regex("<(?:\\w+:)?(GetProtocolInfo|GetCurrentConnectionIDs)", RegexOption.IGNORE_CASE).find(body)?.groupValues?.get(1) ?: "GetProtocolInfo"
        val inner = if (action.equals("GetCurrentConnectionIDs", true)) "<ConnectionIDs></ConnectionIDs>" else "<Source>http-get:*:video/mp4:*</Source><Sink></Sink>"
        val response = """<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:${action}Response xmlns:u="urn:schemas-upnp-org:service:ConnectionManager:1">$inner</u:${action}Response></s:Body></s:Envelope>"""
        return xmlResponse(response)
    }

    private fun streamMedia(session: IHTTPSession, id: String): Response {
        val item = MediaQueue.find(id) ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Media not found")
        return try {
            val connection = URL(item.url).openConnection() as java.net.HttpURLConnection
            connection.connectTimeout = 12000
            connection.readTimeout = 30000
            connection.instanceFollowRedirects = true
            if (session.method == Method.HEAD) connection.requestMethod = "HEAD"
            session.headers["range"]?.let { connection.setRequestProperty("Range", it) }
            session.headers["user-agent"]?.let { connection.setRequestProperty("User-Agent", it) }
            connection.connect()
            val status = if (connection.responseCode == 206) Response.Status.PARTIAL_CONTENT else Response.Status.OK
            val length = connection.getHeaderFieldLong("Content-Length", -1L)
            val input = if (session.method == Method.HEAD) java.io.ByteArrayInputStream(ByteArray(0)) else connection.inputStream
            val response = if (session.method == Method.HEAD) newFixedLengthResponse(status, connection.contentType ?: item.mime, "")
                else if (length >= 0) newFixedLengthResponse(status, connection.contentType ?: item.mime, input, length)
                else newChunkedResponse(status, connection.contentType ?: item.mime, input)
            connection.getHeaderField("Content-Range")?.let { response.addHeader("Content-Range", it) }
            connection.getHeaderField("Accept-Ranges")?.let { response.addHeader("Accept-Ranges", it) }
            response.addHeader("transferMode.dlna.org", "Streaming")
            response.addHeader("contentFeatures.dlna.org", "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000")
            response
        } catch (e: Exception) {
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "text/plain", "Unable to proxy media: ${e.message}")
        }
    }

    private fun subscriptionResponse(): Response {
        return newFixedLengthResponse(Response.Status.OK, "text/plain", "").also {
            it.addHeader("SID", "uuid:${UUID.randomUUID()}")
            it.addHeader("TIMEOUT", "Second-1800")
        }
    }

    private fun postBody(session: IHTTPSession): String = try {
        val files = HashMap<String, String>()
        session.parseBody(files)
        files["postData"].orEmpty()
    } catch (_: Exception) { "" }

    private fun deviceDescription() = """<?xml version="1.0"?><root xmlns="urn:schemas-upnp-org:device-1-0"><specVersion><major>1</major><minor>1</minor></specVersion><device><deviceType>urn:schemas-upnp-org:device:MediaServer:1</deviceType><friendlyName>RoKast Android</friendlyName><manufacturer>RoKast Open Source</manufacturer><modelName>RoKast DLNA Media Server</modelName><UDN>$uuid</UDN><serviceList><service><serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType><serviceId>urn:upnp-org:serviceId:ContentDirectory</serviceId><controlURL>/upnp/control/contentdirectory</controlURL><eventSubURL>/upnp/event/contentdirectory</eventSubURL><SCPDURL>/upnp/scpd/contentdirectory.xml</SCPDURL></service><service><serviceType>urn:schemas-upnp-org:service:ConnectionManager:1</serviceType><serviceId>urn:upnp-org:serviceId:ConnectionManager</serviceId><controlURL>/upnp/control/connectionmanager</controlURL><eventSubURL>/upnp/event/connectionmanager</eventSubURL><SCPDURL>/upnp/scpd/connectionmanager.xml</SCPDURL></service></serviceList></device></root>"""

    private fun contentDirectoryScpd() = """<?xml version="1.0"?><scpd xmlns="urn:schemas-upnp-org:service-1-0"><specVersion><major>1</major><minor>0</minor></specVersion><actionList><action><name>Browse</name><argumentList><argument><name>ObjectID</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_ObjectID</relatedStateVariable></argument><argument><name>BrowseFlag</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_BrowseFlag</relatedStateVariable></argument><argument><name>Filter</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_Filter</relatedStateVariable></argument><argument><name>StartingIndex</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_Index</relatedStateVariable></argument><argument><name>RequestedCount</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_Count</relatedStateVariable></argument><argument><name>SortCriteria</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_SortCriteria</relatedStateVariable></argument><argument><name>Result</name><direction>out</direction><relatedStateVariable>A_ARG_TYPE_Result</relatedStateVariable></argument><argument><name>NumberReturned</name><direction>out</direction><relatedStateVariable>A_ARG_TYPE_Count</relatedStateVariable></argument><argument><name>TotalMatches</name><direction>out</direction><relatedStateVariable>A_ARG_TYPE_Count</relatedStateVariable></argument><argument><name>UpdateID</name><direction>out</direction><relatedStateVariable>A_ARG_TYPE_UpdateID</relatedStateVariable></argument></argumentList></action></actionList><serviceStateTable><stateVariable sendEvents="no"><name>A_ARG_TYPE_ObjectID</name><dataType>string</dataType></stateVariable><stateVariable sendEvents="no"><name>A_ARG_TYPE_BrowseFlag</name><dataType>string</dataType></stateVariable><stateVariable sendEvents="no"><name>A_ARG_TYPE_Filter</name><dataType>string</dataType></stateVariable><stateVariable sendEvents="no"><name>A_ARG_TYPE_Index</name><dataType>ui4</dataType></stateVariable><stateVariable sendEvents="no"><name>A_ARG_TYPE_Count</name><dataType>ui4</dataType></stateVariable><stateVariable sendEvents="no"><name>A_ARG_TYPE_SortCriteria</name><dataType>string</dataType></stateVariable><stateVariable sendEvents="no"><name>A_ARG_TYPE_Result</name><dataType>string</dataType></stateVariable><stateVariable sendEvents="no"><name>A_ARG_TYPE_UpdateID</name><dataType>ui4</dataType></stateVariable></serviceStateTable></scpd>"""

    private fun connectionManagerScpd() = """<?xml version="1.0"?><scpd xmlns="urn:schemas-upnp-org:service-1-0"><specVersion><major>1</major><minor>0</minor></specVersion><actionList><action><name>GetProtocolInfo</name></action><action><name>GetCurrentConnectionIDs</name></action></actionList><serviceStateTable/></scpd>"""

    private fun xmlResponse(value: String) = newFixedLengthResponse(Response.Status.OK, "text/xml; charset=utf-8", value)
    private fun xmlOrJson(status: Response.IStatus, mime: String, value: String) = newFixedLengthResponse(status, mime, value)
    private fun xml(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")
}

fun localIp(context: Context): String {
    return try {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        Formatter.formatIpAddress(wifi.connectionInfo.ipAddress).takeIf { it != "0.0.0.0" } ?: "Verifique o Wi-Fi"
    } catch (_: Exception) { "Verifique o Wi-Fi" }
}
