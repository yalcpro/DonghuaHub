package cu.donghuahub.app.ui

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import cu.donghuahub.app.source.HiddenWebView
import cu.donghuahub.app.source.MediaSniff
import java.io.ByteArrayInputStream

/**
 * "Detectar manualmente": abre la página del capítulo (con anuncios, pop-ups y redirecciones
 * bloqueados). El usuario pulsa play como en 1DM; los enlaces .m3u8/.mp4 que pasan por la red
 * aparecen en una lista y al tocar uno se descarga.
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SnifferScreen(onBack: () -> Unit, vm: SnifferViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsState()
    val snack = remember { SnackbarHostState() }
    var sheet by remember { mutableStateOf(false) }
    var pageUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(ui.message) { ui.message?.let { snack.showSnackbar(it); vm.consumeMessage() } }

    val current = ui.sources.getOrNull(ui.selected)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Detectar video (Ep ${vm.number})", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } },
                actions = {
                    IconButton(onClick = { sheet = true }) {
                        BadgedBox(badge = { if (ui.detected > 0) Badge { Text("${ui.detected}") } }) {
                            Icon(Icons.Filled.Download, "Videos detectados")
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Text(
                "Elige el servidor, pulsa play y espera a que el contador suba. Luego toca el icono de descarga.",
                Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (ui.sources.size > 1) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ui.sources.forEachIndexed { i, (id, _) ->
                        FilterChip(ui.selected == i, { vm.select(i) }, label = { Text(if (id == "seriesdonghua") "Series Donghua" else "Mundo Donghua") })
                    }
                }
            }
            if (current == null) {
                EmptyState("No hay páginas de este capítulo. Abre la serie y actualiza la lista.")
            } else {
                val url = current.second
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            settings.setSupportMultipleWindows(false)
                            settings.javaScriptCanOpenWindowsAutomatically = false
                            settings.userAgentString = cu.donghuahub.app.source.USER_AGENT
                            val startHost = rootOf(android.net.Uri.parse(url).host)
                            webChromeClient = object : WebChromeClient() {
                                override fun onCreateWindow(v: WebView?, d: Boolean, g: Boolean, m: android.os.Message?) = false
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(view: WebView?, r: WebResourceRequest?): WebResourceResponse? {
                                    val u = r?.url ?: return null
                                    if (vm.adBlock.isBlocked(u.host)) {
                                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                    }
                                    val s = u.toString()
                                    if (MediaSniff.isMedia(s)) vm.onMedia(s, url)
                                    return null
                                }
                                override fun shouldOverrideUrlLoading(view: WebView?, r: WebResourceRequest?): Boolean {
                                    val u = r?.url ?: return true
                                    if (u.scheme != "http" && u.scheme != "https") return true
                                    return r.isForMainFrame && rootOf(u.host) != startHost
                                }
                                override fun onPageFinished(view: WebView?, u: String?) { pageUrl = url }
                            }
                            loadUrl(url)
                        }
                    },
                    update = { },
                    onRelease = { it.stopLoading(); it.destroy() },
                )
            }
        }
    }

    if (sheet) {
        ModalBottomSheet(onDismissRequest = { sheet = false }) {
            Column(Modifier.padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
                Row(Modifier.padding(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Videos detectados", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (ui.pending > 0) {
                        androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("  Analizando ${ui.pending}…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (ui.media.isEmpty()) {
                    Text(
                        if (ui.pending > 0) "Leyendo calidades y tamaños…" else "Aún no se detectó nada. Pulsa play en el reproductor.",
                        Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ui.media.forEach { m ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            vm.download(m.url, current?.second); sheet = false
                        }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                (m.p?.let { "${it}p" } ?: "Calidad ?") + "  ·  " + m.kind,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                listOfNotNull(
                                    if (m.width != null && m.height != null) "${m.width}x${m.height}" else null,
                                    m.sizeBytes?.let { "~" + fmtSize(it) },
                                    m.durationSec?.let { fmtDuration(it) },
                                ).ifEmpty { listOf("Sin más datos") }.joinToString("  ·  "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(Icons.Filled.Download, "Descargar", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

private fun fmtSize(b: Long): String = when {
    b >= 1L shl 30 -> "%.2f GB".format(b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "%.0f MB".format(b / (1L shl 20).toDouble())
    else -> "%.0f KB".format(b / 1024.0)
}

private fun fmtDuration(sec: Double): String {
    val t = sec.toLong()
    val h = t / 3600
    val m = (t % 3600) / 60
    val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

private fun rootOf(h: String?): String =
    (h ?: "").lowercase().removePrefix("www.").split('.').takeLast(2).joinToString(".")

