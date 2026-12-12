package com.rokast.app

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import fi.iki.elonen.NanoHTTPD
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.BufferedReader
import java.io.InputStreamReader

private val Bg = Color(0xFF101116)
private val Panel = Color(0xFF1B1D26)
private val Accent = Color(0xFF9B78FF)
private val Muted = Color(0xFF9A9BA8)

class MainActivity : ComponentActivity() {
    private var server: RoKastServer? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { server = RoKastServer(applicationContext).also { it.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false) } } catch (_: Exception) {}
        setContent { RoKastApp() }
    }
    override fun onDestroy() { server?.stop(); super.onDestroy() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoKastApp() {
    val context = LocalContext.current
    var tab by remember { mutableStateOf("Início") }
    var address by remember { mutableStateOf("https://") }
    var refresh by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("Pronto para conectar") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val lines = BufferedReader(InputStreamReader(stream)).readLines()
                    var title = "Canal IPTV"
                    var count = 0
                    lines.forEach { line ->
                        when {
                            line.startsWith("#EXTINF", true) -> title = line.substringAfter(",", "Canal IPTV").trim()
                            line.startsWith("http", true) -> { MediaQueue.add(MediaItem(title = title.ifBlank { "Canal IPTV" }, url = line.trim())); count++; title = "Canal IPTV" }
                        }
                    }
                    message = "$count canais importados"
                    refresh++
                }
            } catch (e: Exception) { message = "Falha ao importar: ${e.message}" }
        }
    }
    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = Panel)) {
        Scaffold(containerColor = Bg, bottomBar = {
            NavigationBar(containerColor = Panel) {
                listOf("Início" to Icons.Default.Home, "Navegador" to Icons.Default.Language, "IPTV" to Icons.Default.Tv, "Transmitir" to Icons.Default.Cast).forEach { (label, icon) ->
                    NavigationBarItem(selected = tab == label, onClick = { tab = label }, icon = { Icon(icon, null) }, label = { Text(label, fontSize = 10.sp) }, colors = NavigationBarItemDefaults.colors(selectedIconColor = Accent, indicatorColor = Accent.copy(alpha = .15f), selectedTextColor = Color.White, unselectedTextColor = Muted))
                }
            }
        }) { padding ->
            Column(Modifier.fillMaxSize().background(Bg).padding(padding).padding(horizontal = 18.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).background(Accent, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) { Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(30.dp)) }
                    Spacer(Modifier.width(11.dp)); Column { Text("RoKast", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = Color.White); Text("STREAM ANYWHERE", fontSize = 9.sp, color = Muted, letterSpacing = 2.sp) }
                    Spacer(Modifier.weight(1f)); Icon(Icons.Default.Wifi, null, tint = Accent)
                }
                key(refresh) { when (tab) {
                    "Início" -> HomeScreen(message, MediaQueue.items.size, onGo = { tab = it }, onRefresh = { refresh++ })
                    "Navegador" -> BrowserScreen(address, { address = it }, { url, title -> MediaQueue.add(MediaItem(title = title, url = url)); message = "Adicionado à fila: $title"; refresh++ })
                    "IPTV" -> IptvScreen(MediaQueue.items.toList(), message, { picker.launch(arrayOf("audio/x-mpegurl", "application/vnd.apple.mpegurl", "text/plain", "*/*")) }, { url -> MediaQueue.add(MediaItem(title = url.substringAfterLast('/').ifBlank { "Canal IPTV" }, url = url)); refresh++ })
                    else -> CastScreen(localIp(context), MediaQueue.items.toList(), message, { url -> MediaQueue.add(MediaItem(title = url.substringAfterLast('/').ifBlank { "Vídeo" }, url = url)); message = "Adicionado ao servidor DLNA"; refresh++ }, { MediaQueue.clear(); message = "Fila limpa"; refresh++ })
                } }
            }
        }
    }
}

@Composable
fun SectionTitle(title: String, subtitle: String) { Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold); Text(subtitle, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp)) }
@Composable
fun Tile(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, desc: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).background(Panel, RoundedCornerShape(16.dp)).clickable { onClick() }.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).background(Accent.copy(alpha = .16f), RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Accent) }
        Column(Modifier.weight(1f).padding(start = 12.dp)) { Text(title, color = Color.White, fontWeight = FontWeight.SemiBold); Text(desc, color = Muted, fontSize = 12.sp) }
        Icon(Icons.Default.ChevronRight, null, tint = Muted)
    }
}
@Composable
fun HomeScreen(message: String, count: Int, onGo: (String) -> Unit, onRefresh: () -> Unit) {
    SectionTitle("Tudo conectado.", "Sua central de mídia para transmitir à Roku.")
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(20.dp)).padding(18.dp)) {
        Text("PRONTO PARA TRANSMITIR", color = Accent, fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
        Text("Leve seus vídeos para a TV.", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
        Text("Abra um site, importe uma lista IPTV ou cole um link de mídia.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        Button(onClick = { onGo("Transmitir") }, modifier = Modifier.padding(top = 16.dp), colors = ButtonDefaults.buttonColors(containerColor = Accent)) { Icon(Icons.Default.Cast, null); Spacer(Modifier.width(8.dp)); Text("Conectar à Roku") }
    }
    Spacer(Modifier.height(18.dp)); Text("SEUS RECURSOS", color = Muted, fontSize = 11.sp, letterSpacing = 1.4.sp)
    Tile(Icons.Default.Language, "Navegador inteligente", "Encontre vídeos enquanto navega") { onGo("Navegador") }
    Tile(Icons.Default.LiveTv, "IPTV e listas M3U", "$count itens na fila de reprodução") { onGo("IPTV") }
    Tile(Icons.Default.Cast, "Transmitir para Roku", "Controle a reprodução pela rede local") { onGo("Transmitir") }
    Text(message, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 12.dp))
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(address: String, onAddress: (String) -> Unit, onMedia: (String, String) -> Unit) {
    var current by remember { mutableStateOf("about:blank") }
    var detected by remember { mutableStateOf(listOf<String>()) }
    SectionTitle("Navegador", "Navegue e adicione mídias detectadas à fila.")
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(address, onAddress, modifier = Modifier.weight(1f), singleLine = true, placeholder = { Text("https://site.com") }, colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = Accent, unfocusedBorderColor = Muted))
        IconButton(onClick = { current = if (address.startsWith("http")) address else "https://$address" }) { Icon(Icons.Default.ArrowForward, "Abrir", tint = Accent) }
    }
    Spacer(Modifier.height(8.dp))
    AndroidView(factory = { ctx -> WebView(ctx).apply {
        settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.mediaPlaybackRequiresUserGesture = false
        addJavascriptInterface(object { @JavascriptInterface fun found(url: String, title: String) { if (url.startsWith("http") && detected.none { it == url }) { detected = (detected + url).takeLast(30) } } }, "RoKast")
        webChromeClient = WebChromeClient(); webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                val script = "(function(){function send(u){if(u&&/^https?:/.test(u)){RoKast.found(u,document.title||'Mídia detectada')}}function scan(){document.querySelectorAll('video,audio,source').forEach(function(v){send(v.currentSrc||v.src)});performance.getEntriesByType('resource').forEach(function(r){if(/\\.(m3u8|mp4|m4v|webm|mpd)(?:$|[?#])/i.test(r.name))send(r.name)});document.querySelectorAll('a[href]').forEach(function(a){if(/\\.(m3u8|mp4|m4v|webm|mpd)(?:$|[?#])/i.test(a.href))send(a.href)})}scan();setInterval(scan,2500)})();"
                view.evaluateJavascript(script, null)
            }
        }
    } }, update = { if (current != "about:blank" && it.url != current) it.loadUrl(current) }, modifier = Modifier.fillMaxWidth().height(400.dp))
    if (detected.isNotEmpty()) {
        Text("MÍDIAS DETECTADAS", color = Accent, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
        detected.takeLast(2).forEach { url -> Text(url.take(65), color = Color.White, fontSize = 11.sp, modifier = Modifier.fillMaxWidth().clickable { onMedia(url, "Vídeo detectado") }.padding(5.dp)) }
    }
}

@Composable
fun IptvScreen(items: List<MediaItem>, message: String, onImport: () -> Unit, onAdd: (String) -> Unit) {
    var url by remember { mutableStateOf("") }
    SectionTitle("IPTV", "Importe uma lista M3U ou adicione um canal por URL.")
    Button(onClick = onImport, colors = ButtonDefaults.buttonColors(containerColor = Accent), modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.FileOpen, null); Spacer(Modifier.width(8.dp)); Text("Importar lista M3U") }
    OutlinedTextField(url, { url = it }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), placeholder = { Text("https://servidor/canal.m3u8") }, singleLine = true)
    TextButton(onClick = { if (url.startsWith("http")) { onAdd(url); url = "" } }, enabled = url.startsWith("http")) { Text("Adicionar URL", color = Accent) }
    Text(message, color = Muted, fontSize = 12.sp)
    LazyColumn { items(items) { item -> MediaRow(item) } }
}

@Composable
fun CastScreen(ip: String, items: List<MediaItem>, message: String, onAdd: (String) -> Unit, onClear: () -> Unit) {
    var url by remember { mutableStateOf("") }
    SectionTitle("Servidor DLNA", "Disponibilize suas mídias para o Roku Media Player.")
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(16.dp)).padding(16.dp)) {
        Text("SERVIDOR DE MÍDIA NA REDE", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
        Text("RoKast Android", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
        Text("Na Roku, abra o Roku Media Player → Vídeo → RoKast Android. O celular e a TV precisam estar na mesma rede Wi-Fi.", color = Muted, fontSize = 12.sp)
        Text("Servidor DLNA ativo • Porta 8765 • Descoberta automática UPnP", color = Accent, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
    }
    Text("ADICIONAR MÍDIA", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
    OutlinedTextField(url, { url = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Cole um link MP4, M3U8 ou mídia") }, singleLine = true)
    Button(onClick = { if (url.startsWith("http")) { onAdd(url); url = "" } }, enabled = url.startsWith("http"), modifier = Modifier.fillMaxWidth().padding(top = 8.dp), colors = ButtonDefaults.buttonColors(containerColor = Accent)) { Icon(Icons.Default.Send, null); Spacer(Modifier.width(8.dp)); Text("Adicionar à fila") }
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) { Text("FILA (${items.size})", color = Muted, fontSize = 11.sp, modifier = Modifier.weight(1f)); TextButton(onClick = onClear) { Text("Limpar", color = Accent) } }
    LazyColumn { items(items) { MediaRow(it) } }
    Text(message, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 8.dp))
}

@Composable
fun MediaRow(item: MediaItem) { Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).background(Panel, RoundedCornerShape(12.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.PlayCircle, null, tint = Accent); Column(Modifier.padding(start = 10.dp)) { Text(item.title, color = Color.White, maxLines = 1); Text(item.url, color = Muted, fontSize = 10.sp, maxLines = 1) } } }
