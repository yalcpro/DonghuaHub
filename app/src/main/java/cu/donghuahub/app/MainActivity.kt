package cu.donghuahub.app

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import cu.donghuahub.app.data.Prefs
import cu.donghuahub.app.data.Settings
import cu.donghuahub.app.ui.CatalogScreen
import cu.donghuahub.app.ui.DetailScreen
import cu.donghuahub.app.ui.DonghuaTheme
import cu.donghuahub.app.ui.DownloadsScreen
import cu.donghuahub.app.ui.FollowingScreen
import cu.donghuahub.app.ui.HomeScreen
import cu.donghuahub.app.ui.PlayerScreen
import cu.donghuahub.app.ui.SearchScreen
import cu.donghuahub.app.ui.SettingsScreen
import cu.donghuahub.app.ui.SnifferScreen
import cu.donghuahub.app.ui.ThemeMode
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

private data class Tab(val route: String, val label: String, val icon: ImageVector, val iconOff: ImageVector)

private val TABS = listOf(
    Tab("home", "Inicio", Icons.Filled.Home, Icons.Outlined.Home),
    Tab("catalog", "Catálogo", Icons.Filled.VideoLibrary, Icons.Outlined.VideoLibrary),
    Tab("following", "Siguiendo", Icons.Filled.Favorite, Icons.Outlined.FavoriteBorder),
    Tab("downloads", "Descargas", Icons.Filled.Download, Icons.Outlined.Download),
    Tab("settings", "Ajustes", Icons.Filled.Settings, Icons.Outlined.Settings),
)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var prefs: Prefs

    // Serie a abrir cuando se toca una notificación.
    private val pendingNorm = mutableStateOf<String?>(null)
    private val pendingEp = mutableStateOf(-1)
    private val pendingSniff = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readIntent(intent)
        setContent {
            val s by prefs.settings.collectAsState(initial = Settings())
            val dark = when (s.theme) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                else -> isSystemInDarkTheme()
            }
            // Barras del sistema transparentes con iconos que contrastan con el tema elegido.
            LaunchedEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                    else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
                    navigationBarStyle = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                    else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
                )
            }
            DonghuaTheme(mode = s.theme, dynamic = s.dynamicColor) {
                Root(pendingNorm.value, pendingEp.value, pendingSniff.value) { pendingNorm.value = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    private fun readIntent(i: Intent?) {
        pendingEp.value = i?.getIntExtra(Notifier.EXTRA_EPISODE, -1) ?: -1
        pendingSniff.value = i?.getBooleanExtra(Notifier.EXTRA_SNIFF, false) ?: false
        pendingNorm.value = i?.getStringExtra(Notifier.EXTRA_NORM)
    }
}

@Composable
private fun Root(openNorm: String?, openEp: Int, openSniff: Boolean, consumed: () -> Unit) {
    val nav = rememberNavController()

    // Pide el permiso de notificaciones al entrar por primera vez (Android 13+).
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(openNorm) {
        if (openNorm != null) {
            nav.navigate("detail/$openNorm?ep=$openEp")
            if (openSniff && openEp >= 0) nav.navigate("sniffer/$openNorm/$openEp")
            consumed()
        }
    }

    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val showBar = route in TABS.map { it.route }

    val openDetail: (String) -> Unit = { nav.navigate("detail/$it") }
    val openSearch: () -> Unit = { nav.navigate("search") }
    val play: (String) -> Unit = { nav.navigate("player/${android.net.Uri.encode(it)}") }

    // Cada pantalla gestiona sus propios márgenes (TopAppBar + barra inferior).
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBar) NavigationBar {
                TABS.forEach { t ->
                    val sel = route == t.route
                    NavigationBarItem(
                        selected = sel,
                        onClick = { goTab(nav, t.route) },
                        icon = { Icon(if (sel) t.icon else t.iconOff, t.label) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { pad ->
        NavHost(nav, startDestination = "home", modifier = Modifier.padding(pad).consumeWindowInsets(pad)) {
            composable("home") { HomeScreen(onOpen = openDetail, onSearch = openSearch) }
            composable("catalog") { CatalogScreen(onOpen = openDetail, onSearch = openSearch) }
            composable("following") { FollowingScreen(onOpen = openDetail, onSearch = openSearch) }
            composable("search") { SearchScreen(onOpen = openDetail, onBack = { nav.popBackStack() }) }
            composable("downloads") { DownloadsScreen(onPlay = play, onSearch = openSearch, onSniff = { n, i -> nav.navigate("sniffer/$n/$i") }) }
            composable("settings") { SettingsScreen() }
            composable(
                "detail/{norm}?ep={ep}",
                arguments = listOf(androidx.navigation.navArgument("ep") {
                    type = androidx.navigation.NavType.IntType
                    defaultValue = -1
                }),
            ) {
                DetailScreen(
                    onBack = { nav.popBackStack() }, onPlay = play,
                    onSniff = { n, i -> nav.navigate("sniffer/$n/$i") },
                )
            }
            composable("sniffer/{norm}/{number}") { SnifferScreen(onBack = { nav.popBackStack() }) }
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
