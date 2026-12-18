package cu.donghuahub.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import cu.donghuahub.app.data.Dl
import cu.donghuahub.app.data.EpisodeUi
import cu.donghuahub.app.data.FollowEntity
import cu.donghuahub.app.data.FollowMode
import cu.donghuahub.app.data.Status
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    onBack: () -> Unit,
    onPlay: (String) -> Unit,
    onSniff: (String, Int) -> Unit,
    vm: DetailViewModel = hiltViewModel(),
) {
    val ui by vm.ui.collectAsState()
    val entries by vm.entries.collectAsState()
    val details by vm.details.collectAsState()
    val episodes by vm.episodes.collectAsState()
    val follow by vm.follow.collectAsState()
    val asc by vm.ascending.collectAsState()
    val snack = remember { SnackbarHostState() }
    var showRange by remember { mutableStateOf(false) }
    var synopsisOpen by remember { mutableStateOf(false) }

    LaunchedEffect(ui.message) {
        ui.message?.let { snack.showSnackbar(it); vm.consumeMessage() }
    }

    val title = entries.firstOrNull()?.title ?: follow?.title ?: "Serie"
    val cover = entries.firstNotNullOfOrNull { it.cover } ?: details.firstNotNullOfOrNull { it.cover } ?: follow?.cover
    val status = details.firstOrNull { it.status != Status.UNKNOWN }?.status ?: entries.firstOrNull()?.status
    val synopsis = details.firstNotNullOfOrNull { it.synopsis }
    val genres = details.firstNotNullOfOrNull { it.genres?.takeIf { g -> g.isNotBlank() } }
    val sourceNames = entries.map { if (it.sourceId == "seriesdonghua") "Series Donghua" else "Mundo Donghua" }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } },
                actions = {
                    IconButton(onClick = vm::refresh) { Icon(Icons.Filled.Refresh, "Actualizar") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.padding(12.dp)) {
                    AsyncImage(
                        model = cover, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(width = 110.dp, height = 156.dp).clip(RoundedCornerShape(12.dp)),
                    )
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(title, style = MaterialTheme.typography.titleLarge)
                        Text(
                            when (status) { Status.EMISION -> "En emisión"; Status.FINALIZADO -> "Finalizado"; else -> "Estado desconocido" },
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (sourceNames.isNotEmpty()) Text(sourceNames.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                        genres?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            synopsis?.let { s ->
                item {
                    Text(
                        s, maxLines = if (synopsisOpen) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 12.dp).fillMaxWidth().then(
                            Modifier.padding(bottom = 8.dp),
                        ),
                    )
                    TextButton(onClick = { synopsisOpen = !synopsisOpen }, modifier = Modifier.padding(horizontal = 4.dp)) {
                        Text(if (synopsisOpen) "Ver menos" else "Ver más")
                    }
                }
            }
            item { FollowCard(follow, onToggle = vm::toggleFollow, onSave = vm::saveFollow) }
            item { ErrorBanner(ui.errors, onRetry = vm::refresh) }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Capítulos (${episodes.size})", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { showRange = true }, enabled = episodes.isNotEmpty()) {
                        Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
                        Text("Descargar rango", Modifier.padding(start = 6.dp))
                    }
                }
            }
            item {
                Box(Modifier.padding(horizontal = 12.dp)) {
                    var sortMenu by remember { mutableStateOf(false) }
                    FilledTonalButton(onClick = { sortMenu = true }) {
                        Icon(Icons.Filled.SwapVert, null, Modifier.size(18.dp))
                        Text(if (asc) "Más antiguos primero" else "Más recientes primero", Modifier.padding(horizontal = 6.dp))
                        Icon(Icons.Filled.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Más recientes primero") },
                            leadingIcon = { if (!asc) Icon(Icons.Filled.Check, null) },
                            onClick = { vm.setAscending(false); sortMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text("Más antiguos primero") },
                            leadingIcon = { if (asc) Icon(Icons.Filled.Check, null) },
                            onClick = { vm.setAscending(true); sortMenu = false },
                        )
                    }
                }
            }
            if (ui.loading && episodes.isEmpty()) {
                item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            } else if (episodes.isEmpty()) {
                item {
                    Text(
                        if (entries.isEmpty()) "Esta serie no está en la lista. Búscala desde \"Buscar\"."
                        else "No se encontraron capítulos. Si el problema persiste, revisa los selectores en Ajustes > Fuentes.",
                        Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(episodes, key = { it.number }) { ep ->
                EpisodeRow(
                    ep,
                    onDownload = { vm.download(ep.number) },
                    onPlay = { ep.download?.let { onPlay(it.id) } },
                    onToggleWatched = { vm.setWatched(ep.number, !ep.watched) },
                    onSniff = { onSniff(vm.norm, ep.number) },
                )
            }
        }
    }

    if (showRange && episodes.isNotEmpty()) {
        RangeDialog(
            min = episodes.minOf { it.number }, max = episodes.maxOf { it.number },
            onDismiss = { showRange = false },
            onConfirm = { a, b -> showRange = false; vm.downloadRange(a, b) },
        )
    }
}

@Composable
private fun EpisodeRow(
    ep: EpisodeUi,
    onDownload: () -> Unit,
    onPlay: () -> Unit,
    onToggleWatched: () -> Unit,
    onSniff: () -> Unit,
) {
    val d = ep.download
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Episodio ${ep.number}",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (ep.watched) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
                val sub = buildString {
                    if (ep.dateMillis > 0) append(SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(ep.dateMillis)))
                    if (ep.urls.size > 1) append(if (isEmpty()) "2 fuentes" else " · 2 fuentes")
                    if (ep.watched) append(if (isEmpty()) "Visto" else " · Visto")
                }
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (d != null) {
                    when (d.status) {
                        Dl.RESOLVING -> Text("Buscando el video…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        Dl.MERGING -> Text("Preparando el archivo…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        Dl.QUEUED -> Text("En cola", style = MaterialTheme.typography.bodySmall)
                        Dl.WAITING_WIFI -> Text("Esperando WiFi", style = MaterialTheme.typography.bodySmall)
                        Dl.PAUSED -> Text("En pausa", style = MaterialTheme.typography.bodySmall)
                        Dl.FAILED -> Text(d.error ?: "Falló", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 2)
                        else -> Unit
                    }
                }
            }
            when {
                ep.limited -> Icon(Icons.Filled.Lock, "Exclusivo (Patreon)", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp))
                d?.status == Dl.DONE -> {
                    IconButton(onClick = onToggleWatched) {
                        Icon(Icons.Filled.CheckCircle, "Descargado", tint = if (ep.watched) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = onPlay) { Icon(Icons.Filled.PlayArrow, "Reproducir") }
                }
                d != null && d.status == Dl.FAILED -> {
                    IconButton(onClick = onSniff) { Icon(Icons.Filled.Radar, "Detectar manualmente", tint = MaterialTheme.colorScheme.primary) }
                    IconButton(onClick = onDownload) { Icon(Icons.Filled.Refresh, "Reintentar", tint = MaterialTheme.colorScheme.error) }
                }
                d != null -> CircularProgressIndicator(Modifier.padding(12.dp).size(22.dp), strokeWidth = 2.dp)
                else -> {
                    IconButton(onClick = onToggleWatched) {
                        Icon(
                            Icons.Filled.CheckCircle, "Marcar visto",
                            tint = if (ep.watched) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        )
                    }
                    IconButton(onClick = onDownload) { Icon(Icons.Filled.Download, "Descargar") }
                }
            }
        }
        if (d != null && d.status == Dl.DOWNLOADING) {
            LinearProgressIndicator(
                progress = { d.progress }, modifier = Modifier.fillMaxWidth(),
            )
            Text("${(d.progress * 100).toInt()}% · ${formatSpeed(d.speed)}", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun RangeDialog(min: Int, max: Int, onDismiss: () -> Unit, onConfirm: (Int, Int) -> Unit) {
    var from by remember { mutableStateOf(min.toString()) }
    var to by remember { mutableStateOf(max.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Descargar rango") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Disponibles: $min a $max. Los episodios ya descargados o en cola se omiten.", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(from, { from = it.filter(Char::isDigit) }, label = { Text("Desde") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    OutlinedTextField(to, { to = it.filter(Char::isDigit) }, label = { Text("Hasta") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = from.toIntOrNull() != null && to.toIntOrNull() != null,
                onClick = { onConfirm(from.toInt(), to.toInt()) },
            ) { Text("Descargar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

private val DAY_LABELS = listOf("L", "M", "X", "J", "V", "S", "D")

@Composable
private fun FollowCard(f: FollowEntity?, onToggle: (Boolean) -> Unit, onSave: (FollowEntity) -> Unit) {
    val ctx = LocalContext.current
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Siguiendo", style = MaterialTheme.typography.titleSmall)
                    Text("Aviso cuando salga un capítulo nuevo", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = f != null, onCheckedChange = onToggle)
            }
            if (f != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(f.mode == FollowMode.ALERT, { onSave(f.copy(mode = FollowMode.ALERT)) }, label = { Text("Solo alerta") })
                    FilterChip(f.mode == FollowMode.AUTO, { onSave(f.copy(mode = FollowMode.AUTO)) }, label = { Text("Alerta + descarga") })
                }
                Text("Revisar en estos días (vacío = revisión periódica cada pocas horas)", style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    DAY_LABELS.forEachIndexed { i, l ->
                        val on = f.daysMask and (1 shl i) != 0
                        Box(
                            Modifier.size(38.dp).clip(CircleShape)
                                .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { onSave(f.copy(daysMask = f.daysMask xor (1 shl i))) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                l, style = MaterialTheme.typography.labelLarge,
                                color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { showTimePicker(ctx, f.hour, f.minute) { h, m -> onSave(f.copy(hour = h, minute = m)) } }) {
                        Text("Hora: ${two(f.hour)}:${two(f.minute)}")
                    }
                    Text("Solo con WiFi", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Si no aparece, reintentar cada", style = MaterialTheme.typography.bodySmall)
                    StepperChip("${f.retryEveryMin} min", { onSave(f.copy(retryEveryMin = (f.retryEveryMin - 10).coerceAtLeast(10))) }, { onSave(f.copy(retryEveryMin = (f.retryEveryMin + 10).coerceAtMost(180))) })
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("durante", style = MaterialTheme.typography.bodySmall)
                    StepperChip("${f.retryHours} h", { onSave(f.copy(retryHours = (f.retryHours - 1).coerceAtLeast(0))) }, { onSave(f.copy(retryHours = (f.retryHours + 1).coerceAtMost(24))) })
                }
            }
        }
    }
}

@Composable
private fun StepperChip(label: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(onClick = onMinus) { Icon(Icons.Filled.Remove, "Menos") }
        Text(label, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelLarge)
        FilledTonalIconButton(onClick = onPlus) { Icon(Icons.Filled.Add, "Más") }
    }
}
