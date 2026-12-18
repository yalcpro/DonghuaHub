package cu.donghuahub.app.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import cu.donghuahub.app.data.Dl
import cu.donghuahub.app.data.DownloadEntity
import kotlinx.coroutines.delay

// ======================= DESCARGAS =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    onPlay: (String) -> Unit,
    onSearch: () -> Unit,
    onSniff: (String, Int) -> Unit,
    vm: DownloadsViewModel = hiltViewModel(),
) {
    val items by vm.items.collectAsState()
    val used by vm.usedBytes.collectAsState()
    Scaffold(topBar = { TopAppBar(title = { Text("Descargas") }, actions = { SearchAction(onSearch) }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Text(
                "Espacio usado: ${formatBytes(used)}",
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (items.isEmpty()) {
                EmptyState("No hay descargas.\nElige una serie y toca el icono de descarga en un capítulo.")
            } else {
                LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(items, key = { it.id }) { d -> DownloadCard(d, vm, onPlay, onSniff) }
                }
            }
        }
    }
}

@Composable
private fun DownloadCard(d: DownloadEntity, vm: DownloadsViewModel, onPlay: (String) -> Unit, onSniff: (String, Int) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = d.cover, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(width = 50.dp, height = 70.dp).clip(RoundedCornerShape(8.dp)),
            )
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text("${d.serieTitle} – Ep ${d.number}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                when (d.status) {
                    Dl.DOWNLOADING -> {
                        LinearProgressIndicator(progress = { d.progress }, Modifier.fillMaxWidth().padding(vertical = 4.dp))
                        Text(
                            "${(d.progress * 100).toInt()}% · ${formatBytes(d.bytesDone)}" +
                                (if (d.bytesTotal > 0) " / ${formatBytes(d.bytesTotal)}" else "") + " · ${formatSpeed(d.speed)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Dl.RESOLVING -> Text("Buscando el video…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    Dl.MERGING -> Text("Preparando el archivo…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    Dl.QUEUED -> Text("En cola", style = MaterialTheme.typography.bodySmall)
                    Dl.WAITING_WIFI -> Text("Esperando WiFi", style = MaterialTheme.typography.bodySmall)
                    Dl.PAUSED -> Text("En pausa", style = MaterialTheme.typography.bodySmall)
                    Dl.FAILED -> Text(d.error ?: "Falló", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 3)
                    Dl.DONE -> Text("Completo · ${formatBytes(d.bytesTotal)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            when (d.status) {
                Dl.DONE -> {
                    IconButton(onClick = { onPlay(d.id) }) { Icon(Icons.Filled.PlayArrow, "Reproducir") }
                    IconButton(onClick = { vm.deleteFile(d.id) }) { Icon(Icons.Filled.Delete, "Borrar archivo") }
                }
                Dl.FAILED -> {
                    IconButton(onClick = { onSniff(d.norm, d.number) }) { Icon(Icons.Filled.Radar, "Detectar manualmente", tint = MaterialTheme.colorScheme.primary) }
                    IconButton(onClick = { vm.retry(d.id) }) { Icon(Icons.Filled.Refresh, "Reintentar") }
                    IconButton(onClick = { vm.cancel(d.id) }) { Icon(Icons.Filled.Close, "Quitar") }
                }
                Dl.PAUSED -> {
                    IconButton(onClick = { vm.resume(d.id) }) { Icon(Icons.Filled.PlayArrow, "Reanudar") }
                    IconButton(onClick = { vm.cancel(d.id) }) { Icon(Icons.Filled.Close, "Cancelar") }
                }
                else -> {
                    IconButton(onClick = { vm.pause(d.id) }) { Icon(Icons.Filled.Pause, "Pausar") }
                    IconButton(onClick = { vm.cancel(d.id) }) { Icon(Icons.Filled.Close, "Cancelar") }
                }
            }
        }
    }
}

// ======================= REPRODUCTOR =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(onBack: () -> Unit, vm: PlayerViewModel = hiltViewModel()) {
    val ctx = LocalContext.current
    val cur by vm.current.collectAsState()
    var speedMenu by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(1f) }

    val player = remember { ExoPlayer.Builder(ctx).build() }

    // Carga el capítulo actual y retoma donde se quedó.
    LaunchedEffect(cur?.id) {
        val c = cur ?: return@LaunchedEffect
        val uri = c.outputUri ?: return@LaunchedEffect
        player.setMediaItem(MediaItem.fromUri(Uri.parse(uri)))
        player.prepare()
        if (c.positionMs > 0) player.seekTo(c.positionMs)
        player.playWhenReady = true
    }

    LaunchedEffect(speed) { player.playbackParameters = PlaybackParameters(speed) }

    // Guarda la posición cada 5 s.
    LaunchedEffect(Unit) {
        while (true) {
            delay(5000)
            if (player.isPlaying) vm.savePosition(player.currentPosition)
        }
    }

    // Al terminar: marca como visto y salta al siguiente capítulo descargado.
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    vm.savePosition(0)
                    if (!vm.next()) vm.markWatched()
                }
            }
        }
        player.addListener(l)
        onDispose {
            vm.savePosition(player.currentPosition)
            player.removeListener(l)
            player.release()
        }
    }

    // Permite girar a horizontal mientras se reproduce.
    DisposableEffect(Unit) {
        val act = ctx as? Activity
        val old = act?.requestedOrientation
        act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        onDispose { if (act != null && old != null) act.requestedOrientation = old }
    }

    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                title = { Text(cur?.let { "${it.serieTitle} – Ep ${it.number}" } ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } },
                actions = {
                    Box {
                        IconButton(onClick = { speedMenu = true }) { Icon(Icons.Filled.Speed, "Velocidad") }
                        DropdownMenu(speedMenu, { speedMenu = false }) {
                            listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                                DropdownMenuItem(
                                    text = { Text("${s}x" + if (s == speed) "  ✓" else "") },
                                    onClick = { speed = s; speedMenu = false },
                                )
                            }
                        }
                    }
                    if (vm.hasNext()) TextButton(onClick = { vm.next() }) { Text("Siguiente") }
                },
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (cur == null) {
                EmptyState("No se encontró el archivo.")
            } else {
                AndroidView(
                    factory = { PlayerView(it).apply { this.player = player; useController = true } },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
