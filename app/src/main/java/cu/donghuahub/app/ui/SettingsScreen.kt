package cu.donghuahub.app.ui

import android.Manifest
import android.app.AlarmManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import cu.donghuahub.app.Notifier
import cu.donghuahub.app.source.SourceInfo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: SettingsViewModel = hiltViewModel()) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val sources by vm.sources.collectAsState()
    val msg by vm.message.collectAsState()
    val snack = remember { SnackbarHostState() }
    var editing by remember { mutableStateOf<SourceInfo?>(null) }
    var blockedDialog by remember { mutableStateOf(false) }

    LaunchedEffect(msg) { msg?.let { snack.showSnackbar(it); vm.consumeMessage() } }

    // Estado de permisos: se vuelve a leer cada vez que la pantalla regresa al primer plano.
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose {} }
    val notifOk = remember(tick) { Notifier.canNotify(ctx) }
    val exactOk = remember(tick) {
        Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    }
    val batteryOk = remember(tick) {
        ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
    }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) vm.export(u)
    }
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u ->
        if (u != null) vm.setDownloadTree(u)
    }
    var addSource by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newUrl by remember { mutableStateOf("https://") }
    var newJson by remember { mutableStateOf<String?>(null) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) vm.import(u)
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Ajustes") }) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {

            // ---- Apariencia ----
            SectionCard("Apariencia", Icons.Filled.Palette) {
                val modes = listOf(ThemeMode.SYSTEM to "Sistema", ThemeMode.LIGHT to "Claro", ThemeMode.DARK to "Oscuro")
                val icons = listOf(Icons.Filled.PhoneAndroid, Icons.Filled.LightMode, Icons.Filled.DarkMode)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { i, (m, label) ->
                        SegmentedButton(
                            selected = s.theme == m,
                            onClick = { vm.setTheme(m) },
                            shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                            icon = { Icon(icons[i], null, Modifier.size(18.dp)) },
                        ) { Text(label) }
                    }
                }
                if (Build.VERSION.SDK_INT >= 31) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Colores del sistema (Material You)")
                            Text("Usa los colores de tu fondo de pantalla", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(s.dynamicColor, vm::setDynamicColor)
                    }
                }
            }

            // ---- Asistente de permisos ----
            SectionCard("Asistente de permisos", Icons.Filled.Security) {
                Text(
                    "Para que las alertas lleguen a la hora exacta y las descargas automáticas funcionen con la pantalla apagada:",
                    style = MaterialTheme.typography.bodySmall,
                )
                PermRow("Notificaciones", notifOk) {
                    if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                PermRow("Alarmas exactas", exactOk) {
                    if (Build.VERSION.SDK_INT >= 31) {
                        ctx.startActivity(
                            Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}")),
                        )
                    }
                }
                PermRow("Sin optimización de batería", batteryOk) {
                    runCatching {
                        ctx.startActivity(
                            Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")),
                        )
                    }.onFailure {
                        ctx.startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                }
            }

            // ---- Descargas ----
            SectionCard("Descargas", Icons.Filled.Download) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Descargar solo con WiFi")
                        Text("También limita las revisiones automáticas", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(s.wifiOnly, vm::setWifiOnly)
                }
                Text("Calidad preferida", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1080, 720, 480).forEach { q ->
                        FilterChip(s.quality == q, { vm.setQuality(q) }, label = { Text("${q}p") })
                    }
                }
                Text("Descargas simultáneas", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..4).forEach { n -> FilterChip(s.maxParallel == n, { vm.setParallel(n) }, label = { Text("$n") }) }
                }
                Text("Carpeta de descarga", style = MaterialTheme.typography.labelLarge)
                val folderLabel = if (s.downloadTree.isBlank()) "Download/DonghuaHub (predeterminada)"
                else Uri.parse(s.downloadTree).lastPathSegment?.substringAfter(':')?.ifBlank { null } ?: "Carpeta elegida"
                Text(folderLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { folderLauncher.launch(null) }) { Text("Elegir carpeta") }
                    if (s.downloadTree.isNotBlank()) OutlinedButton(onClick = { vm.setDownloadTree(null) }) { Text("Restablecer") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Una carpeta por serie")
                        Text(
                            "Ej.: …/Renegade Immortal/ con todos sus capítulos",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Switch(s.seriesFolders, vm::setSeriesFolders)
                }
            }

            // ---- Revisión ----
            SectionCard("Alertas", Icons.Filled.Notifications) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Avisar de nuevos capítulos de las series que sigues")
                        Text(
                            "La app mira qué días salieron los 3 últimos capítulos de cada serie y la revisa esos días a las 9:00 p. m. " +
                                "Si aún no aparece, reintenta cada 30 min durante 2 horas. La notificación te lleva al capítulo.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Switch(s.notifyNew, vm::setNotifyNew)
                }
            }

            // ---- Fuentes ----
            SectionCard("Fuentes", Icons.Filled.Language) {
                sources.forEach { src ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(src.name)
                            TextButton(onClick = { editing = src }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                                Text("Editar selectores")
                            }
                        }
                        if (src.custom) TextButton(onClick = { vm.removeSource(src.id) }) { Text("Quitar") }
                        Switch(src.enabled, { vm.setSourceEnabled(src.id, it) })
                    }
                    HorizontalDivider()
                }
                OutlinedButton(onClick = { addSource = true }) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                    Text("Añadir fuente", Modifier.padding(start = 6.dp))
                }
            }

            // ---- Bloqueo ----
            SectionCard("Bloqueo de anuncios", Icons.Filled.Shield) {
                Text(
                    "El navegador oculto que busca el video bloquea anuncios, pop-ups y redirecciones. Puedes añadir dominios extra.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = { blockedDialog = true }) { Text("Dominios bloqueados extra") }
            }

            // ---- Siguiendo ----
            SectionCard("Lista \"Siguiendo\"", Icons.Filled.Favorite) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { exportLauncher.launch("donghuahub-siguiendo.json") }) { Text("Exportar") }
                    OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/*", "*/*")) }) { Text("Importar") }
                }
            }
        }
    }

    if (addSource) {
        AlertDialog(
            onDismissRequest = { addSource = false },
            icon = { Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Añadir fuente") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Advertencia: no se garantiza que la app funcione correctamente ni que muestre resultados con una fuente añadida. " +
                            "Cada sitio web tiene una estructura distinta; después de añadirla puede que debas ajustar sus selectores.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    )
                    OutlinedTextField(newName, { newName = it }, label = { Text("Nombre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(newUrl, { newUrl = it }, label = { Text("Dirección del sitio") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(
                    enabled = newName.isNotBlank() && newUrl.startsWith("http"),
                    onClick = { newJson = vm.templateFor(newName, newUrl); addSource = false },
                ) { Text("Continuar") }
            },
            dismissButton = { TextButton(onClick = { addSource = false }) { Text("Cancelar") } },
        )
    }

    newJson?.let { initial ->
        var text by remember(initial) { mutableStateOf(initial) }
        AlertDialog(
            onDismissRequest = { newJson = null },
            title = { Text("Selectores de la nueva fuente") },
            text = {
                OutlinedTextField(
                    text, { text = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 420.dp),
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                )
            },
            confirmButton = { TextButton(onClick = { vm.addSource(text); newJson = null; newName = ""; newUrl = "https://" }) { Text("Guardar") } },
            dismissButton = { TextButton(onClick = { newJson = null }) { Text("Cancelar") } },
        )
    }

    editing?.let { src ->
        var text by remember(src.id) { mutableStateOf(src.configJson) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Selectores: ${src.name}") },
            text = {
                OutlinedTextField(
                    text, { text = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 420.dp),
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                )
            },
            confirmButton = { TextButton(onClick = { vm.saveSourceConfig(src.id, text); editing = null }) { Text("Guardar") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { vm.resetSource(src.id); editing = null }) { Text("Restaurar") }
                    TextButton(onClick = { editing = null }) { Text("Cancelar") }
                }
            },
        )
    }

    if (blockedDialog) {
        var text by remember { mutableStateOf(s.extraBlocked) }
        AlertDialog(
            onDismissRequest = { blockedDialog = false },
            title = { Text("Dominios bloqueados") },
            text = {
                OutlinedTextField(
                    text, { text = it }, label = { Text("Uno por línea") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp),
                )
            },
            confirmButton = { TextButton(onClick = { vm.setBlocked(text); blockedDialog = false }) { Text("Guardar") } },
            dismissButton = { TextButton(onClick = { blockedDialog = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun SectionCard(title: String, icon: ImageVector? = null, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (icon != null) Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            content()
        }
    }
}

@Composable
private fun PermRow(label: String, ok: Boolean, onFix: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (ok) Icons.Filled.CheckCircle else Icons.Filled.Warning, null,
            tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(end = 10.dp),
        )
        Text(label, Modifier.weight(1f))
        if (!ok) OutlinedButton(onClick = onFix) { Text("Conceder") }
    }
}
