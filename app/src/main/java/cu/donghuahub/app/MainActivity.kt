package cu.donghuahub.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import cu.donghuahub.app.ui.CatalogScreen
import cu.donghuahub.app.ui.DetailScreen
import cu.donghuahub.app.ui.DonghuaTheme
import cu.donghuahub.app.ui.DownloadsScreen
import cu.donghuahub.app.ui.HomeScreen
import cu.donghuahub.app.ui.PlayerScreen
import cu.donghuahub.app.ui.SearchScreen
import cu.donghuahub.app.ui.SettingsScreen
import dagger.hilt.android.AndroidEntryPoint

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab("home", "Inicio", Icons.Filled.Home),
    Tab("catalog", "Catálogo", Icons.Filled.VideoLibrary),
    Tab("search", "Buscar", Icons.Filled.Search),
    Tab("downloads", "Descargas", Icons.Filled.Download),
    Tab("settings", "Ajustes", Icons.Filled.Settings),
)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    // Serie a abrir cuando se toca una notificación.
    private val pendingNorm = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingNorm.value = intent?.getStringExtra(Notifier.EXTRA_NORM)
        setContent {
            DonghuaTheme { Root(pendingNorm.value) { pendingNorm.value = null } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingNorm.value = intent.getStringExtra(Notifier.EXTRA_NORM)
    }
}

@Composable
private fun Root(openNorm: String?, consumed: () -> Unit) {
    val nav = rememberNavController()

    // Pide el permiso de notificaciones al entrar por primera vez (Android 13+).
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(openNorm) {
        if (openNorm != null) {
            nav.navigate("detail/$openNorm")
            consumed()
        }
    }

    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val showBar = route in TABS.map { it.route }

    Scaffold(
        bottomBar = {
            if (showBar) NavigationBar {
                TABS.forEach { t ->
                    NavigationBarItem(
                        selected = route == t.route,
                        onClick = { goTab(nav, t.route) },
                        icon = { Icon(t.icon, t.label) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { pad ->
        NavHost(nav, startDestination = "home", modifier = Modifier.padding(pad)) {
            composable("home") { HomeScreen(onOpen = { nav.navigate("detail/$it") }) }
            composable("catalog") { CatalogScreen(onOpen = { nav.navigate("detail/$it") }) }
            composable("search") { SearchScreen(onOpen = { nav.navigate("detail/$it") }) }
            composable("downloads") { DownloadsScreen(onPlay = { nav.navigate("player/${android.net.Uri.encode(it)}") }) }
            composable("settings") { SettingsScreen() }
            composable("detail/{norm}") {
                DetailScreen(onBack = { nav.popBackStack() }, onPlay = { nav.navigate("player/${android.net.Uri.encode(it)}") })
            }
            composable("player/{id}") { PlayerScreen(onBack = { nav.popBackStack() }) }
        }
    }
}

private fun goTab(nav: NavHostController, route: String) {
    nav.navigate(route) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
