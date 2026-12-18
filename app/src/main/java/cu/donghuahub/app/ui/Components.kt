package cu.donghuahub.app.ui

import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.IconButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import cu.donghuahub.app.data.SerieGroup
import cu.donghuahub.app.data.SerieType
import cu.donghuahub.app.data.Status

fun formatBytes(b: Long): String = when {
    b >= 1L shl 30 -> "%.2f GB".format(b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "%.1f MB".format(b / (1L shl 20).toDouble())
    b >= 1L shl 10 -> "%d KB".format(b shr 10)
    else -> "$b B"
}

fun formatSpeed(bps: Long): String = if (bps <= 0) "—" else "${formatBytes(bps)}/s"

@Composable
fun SerieCard(
    title: String,
    cover: String?,
    status: String?,
    badge: String? = null,
    movie: Boolean = false,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.7f)) {
            AsyncImage(
                model = cover,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
            )
            Box(
                Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEE0F0B1A))))
                    .padding(8.dp),
            ) {
                Text(
                    title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge, color = Color.White,
                )
            }
            if (movie) Tag("PELÍCULA", MaterialTheme.colorScheme.tertiary, Modifier.align(Alignment.TopStart))
            else if (status == Status.EMISION) Tag("EN EMISIÓN", MaterialTheme.colorScheme.primary, Modifier.align(Alignment.TopStart))
            if (badge != null) Tag(badge, MaterialTheme.colorScheme.secondary, Modifier.align(Alignment.TopEnd))
        }
    }
}

@Composable
fun Tag(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(6.dp).clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.92f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = Color(0xFF14091F),
    )
}

@Composable
fun GroupCard(g: SerieGroup, onClick: () -> Unit) =
    SerieCard(
        g.title, g.cover, g.status,
        badge = if (g.entries.size > 1) "2 fuentes" else null,
        movie = g.type == SerieType.PELICULA, onClick = onClick,
    )

/** Botón de buscar para la esquina superior derecha de cada pantalla. */
@Composable
fun SearchAction(onClick: () -> Unit) =
    IconButton(onClick = onClick) { Icon(Icons.Filled.Search, "Buscar") }

/** Mensajes de error claros en pantalla (sin internet, fuente caída, selector roto…). */
@Composable
fun ErrorBanner(errors: List<String>, onRetry: (() -> Unit)? = null) {
    if (errors.isEmpty()) return
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.16f)),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.padding(4.dp))
            Column(Modifier.weight(1f)) {
                errors.distinct().take(3).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (onRetry != null) {
                    Text(
                        "Reintentar",
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 6.dp).clickable(onClick = onRetry),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

fun showTimePicker(ctx: Context, hour: Int, minute: Int, onPick: (Int, Int) -> Unit) {
    TimePickerDialog(ctx, { _, h, m -> onPick(h, m) }, hour, minute, true).show()
}

fun two(n: Int) = "%02d".format(n)

@Composable
fun VSpace(h: Int) = Spacer(Modifier.height(h.dp))
