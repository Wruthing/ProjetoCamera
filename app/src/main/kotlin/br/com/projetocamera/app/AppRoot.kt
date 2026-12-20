package br.com.projetocamera.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import br.com.projetocamera.probe.CapabilityStore
import br.com.projetocamera.probe.ProbeRunner
import br.com.projetocamera.probe.ProbeScreen
import br.com.projetocamera.studio.StudioScreen
import br.com.projetocamera.ui.AppIcons
import br.com.projetocamera.ui.Incoming
import br.com.projetocamera.ui.IncomingKind
import br.com.projetocamera.ui.ProjetoCameraTheme
import br.com.projetocamera.ui.ThemeMode
import kotlinx.coroutines.launch

private data class Tab(val route: Any, val label: Int, val icon: ImageVector)

private val TABS = listOf(
    Tab(StudioRoute, R.string.nav_studio, AppIcons.Movie),
    Tab(PhotoRoute, R.string.nav_photo, AppIcons.Camera),
    Tab(CameraRoute, R.string.nav_camera, AppIcons.Videocam),
    Tab(GalleryRoute, R.string.nav_gallery, AppIcons.Gallery),
    Tab(MoreRoute, R.string.nav_more, AppIcons.More),
)

val NEEDED_PERMISSIONS = arrayOf(
    Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS,
    Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES,
)

@Composable
fun AppRoot(activity: MainActivity) {
    val app = activity.application as App
    val appPrefs by app.prefs.state.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val dest = entry?.destination
    val immersive = dest?.hasRoute(PhotoRoute::class) == true || dest?.hasRoute(CameraRoute::class) == true
    val darkOnly = immersive || dest?.hasRoute(StudioRoute::class) == true
    val incoming by Incoming.state.collectAsStateWithLifecycle()
    val unknown by activity.unknownIncoming.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    val ctx = LocalContext.current
    val res = LocalResources.current

    // received files: go to the screen that handles them
    LaunchedEffect(incoming.keys) {
        when {
            IncomingKind.VIDEO in incoming -> nav.navigateTab(StudioRoute)
            IncomingKind.PHOTO in incoming -> nav.navigateTab(PhotoRoute)
            IncomingKind.LUT in incoming -> nav.navigateTab(StudioRoute)
        }
    }
    LaunchedEffect(unknown) {
        unknown?.let { snack.showSnackbar(res.getString(R.string.incoming_unknown, it)); activity.unknownIncoming.value = null }
    }

    var crash by remember { mutableStateOf(CrashReporter.pending(ctx)) }
    var firstRun by remember { mutableStateOf(CapabilityStore.load(ctx) == null && !appPrefs.probeOffered) }

    ProjetoCameraTheme(mode = if (darkOnly) ThemeMode.DARK else ThemeMode.SYSTEM, dynamic = appPrefs.dynamicColor && !darkOnly) {
        if (firstRun) {
            FirstRunProbe(onDone = { firstRun = false; app.prefs.update { it.copy(probeOffered = true) } })
            return@ProjetoCameraTheme
        }
        if (!appPrefs.tutorialDone) {
            Surface(Modifier.fillMaxSize()) { TutorialScreen(onDone = { app.prefs.update { it.copy(tutorialDone = true) } }) }
            return@ProjetoCameraTheme
        }
        val wide = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() } >= 600.dp
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Row(Modifier.fillMaxSize()) {
                if (wide && !immersive) {
                    NavigationRail {
                        TABS.forEach { t ->
                            NavigationRailItem(
                                selected = dest?.hasRoute(t.route::class) == true,
                                onClick = { nav.navigateTab(t.route) },
                                icon = { Icon(t.icon, null) },
                                label = { Text(stringResource(t.label)) },
                            )
                        }
                    }
                }
                Scaffold(
                    modifier = Modifier.weight(1f),
                    contentWindowInsets = WindowInsets(0),
                    snackbarHost = { SnackbarHost(snack) },
                    bottomBar = {
                        if (!wide && !immersive) {
                            NavigationBar {
                                TABS.forEach { t ->
                                    NavigationBarItem(
                                        selected = dest?.hasRoute(t.route::class) == true,
                                        onClick = { nav.navigateTab(t.route) },
                                        icon = { Icon(t.icon, null) },
                                        label = { Text(stringResource(t.label), maxLines = 1) },
                                    )
                                }
                            }
                        }
                    },
                ) { pad ->
                    Box(Modifier.padding(pad)) { AppNavHost(nav, app) }
                }
            }
        }
        val shareTitle = stringResource(R.string.crash_share)
        crash?.let { f ->
            AlertDialog(
                onDismissRequest = { },
                title = { Text(stringResource(R.string.crash_title)) },
                text = { Text(stringResource(R.string.crash_body)) },
                confirmButton = {
                    TextButton(onClick = { CrashReporter.share(ctx, f, shareTitle); f.delete(); crash = null }) {
                        Text(stringResource(R.string.crash_share))
                    }
                },
                dismissButton = { TextButton(onClick = { f.delete(); crash = null }) { Text(stringResource(R.string.crash_discard)) } },
            )
        }
    }
}

fun NavHostController.navigateTab(route: Any) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun AppNavHost(nav: NavHostController, app: App) {
    NavHost(nav, startDestination = HomeRoute) {
        composable<HomeRoute> {
            HomeScreen(
                onOpen = { nav.navigateTab(it) },
                onProbe = { nav.navigate(ProbeRoute) },
            )
        }
        composable<StudioRoute> {
            val uris = remember { Incoming.take(IncomingKind.VIDEO) }
            StudioScreen(initialUris = uris, onOpenGallery = { nav.navigateTab(GalleryRoute) }, onManageLuts = { nav.navigate(LutLibraryRoute) })
        }
        composable<PhotoRoute> { br.com.projetocamera.photo.PhotoScreen(onExit = { nav.popBackStack() }, onOpenGallery = { nav.navigateTab(GalleryRoute) }) }
        composable<CameraRoute> { br.com.projetocamera.camera.CameraScreen(onExit = { nav.popBackStack() }, onOpenStudio = { nav.navigateTab(StudioRoute) }) }
        composable<GalleryRoute> {
            br.com.projetocamera.gallery.GalleryScreen(onOpenStudio = { nav.navigateTab(StudioRoute) }, onOpenPhoto = { nav.navigateTab(PhotoRoute) })
        }
        composable<MoreRoute> {
            MoreScreen(app, onProbe = { nav.navigate(ProbeRoute) }, onDiagnostics = { nav.navigate(DiagnosticsRoute) }, onLuts = { nav.navigate(LutLibraryRoute) },
                onStorage = { nav.navigate(StorageRoute) }, onAbout = { nav.navigate(AboutRoute) })
        }
        composable<ProbeRoute> { ProbeScreen() }
        composable<DiagnosticsRoute> { DiagnosticsScreen(onBack = { nav.popBackStack() }) }
        composable<StorageRoute> { StorageScreen(onBack = { nav.popBackStack() }) }
        composable<AboutRoute> { AboutScreen(onBack = { nav.popBackStack() }) }
        composable<LutLibraryRoute> { br.com.projetocamera.ui.luts.LutLibraryScreen(onBack = { nav.popBackStack() }) }
    }
}

/** First start: tests the device (quick probe) with a friendly screen, as the original prompt asks. */
@Composable
private fun FirstRunProbe(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf("") }
    fun start() {
        running = true
        scope.launch {
            runCatching { ProbeRunner.run(ctx, ProbeRunner.Mode.RAPIDA) { step = it } }
            running = false
            onDone()
        }
    }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.CAMERA] == true) start() else onDone()
    }
    val hasCamera = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    LaunchedEffect(Unit) { if (hasCamera) start() }
    FirstRunContent(running = running, step = step, hasCamera = hasCamera, onGrant = { perms.launch(NEEDED_PERMISSIONS) }, onSkip = onDone)
}
