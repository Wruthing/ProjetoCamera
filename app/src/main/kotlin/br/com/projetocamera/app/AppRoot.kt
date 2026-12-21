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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.res.pluralStringResource
import br.com.projetocamera.ui.QueueFile
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import br.com.projetocamera.probe.ProbeScreen
import br.com.projetocamera.studio.StudioScreen
import br.com.projetocamera.ui.AppIcons
import br.com.projetocamera.ui.Incoming
import br.com.projetocamera.ui.IncomingKind
import br.com.projetocamera.ui.ProjetoCameraTheme
import br.com.projetocamera.ui.ThemeMode
import kotlinx.coroutines.launch

private data class Tab(val route: Any, val label: Int, val icon: ImageVector, val tag: String)

private val TABS = listOf(
    Tab(StudioRoute, R.string.nav_studio, AppIcons.Movie, "aba_estudio"),
    Tab(PhotoRoute, R.string.nav_photo, AppIcons.Aperture, "aba_fotos"),
    Tab(GalleryRoute, R.string.nav_gallery, AppIcons.Gallery, "aba_galeria"),
    Tab(MoreRoute, R.string.nav_more, AppIcons.More, "aba_mais"),
)

/** Asked once, after the tutorial: notifications (export progress) and media (older app files). */
val FIRST_PERMISSIONS = arrayOf(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES)

@Composable
fun AppRoot(activity: MainActivity) {
    val app = activity.application as App
    val appPrefs by app.prefs.state.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val dest = entry?.destination
    val darkOnly = dest?.hasRoute(StudioRoute::class) == true || dest?.hasRoute(PhotoRoute::class) == true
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
    val openTab by Incoming.openTab.collectAsStateWithLifecycle()
    LaunchedEffect(openTab) { if (openTab == Incoming.TAB_GALLERY) { nav.navigateTab(GalleryRoute); Incoming.openTab.value = null } }
    LaunchedEffect(unknown) {
        unknown?.let { snack.showSnackbar(res.getString(R.string.incoming_unknown, it)); activity.unknownIncoming.value = null }
    }

    var crash by remember { mutableStateOf<java.io.File?>(null) }
    LaunchedEffect(Unit) { crash = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { CrashReporter.pending(ctx) } }
    // P1.7: exports left by a process that died (Running ones come back as Waiting)
    val scope = rememberCoroutineScope()
    var toResume by rememberSaveable { mutableIntStateOf(
        if (br.com.projetocamera.studio.ExportQueue.jobs.value.isEmpty() && br.com.projetocamera.photo.PhotoQueue.jobs.value.isEmpty()) QueueFile.pendingCount() else 0,
    ) }

    val reduceMotion = remember { br.com.projetocamera.ui.Feel.reduceMotion(ctx) }
    androidx.compose.runtime.CompositionLocalProvider(
        br.com.projetocamera.ui.LocalReduceMotion provides reduceMotion,
        br.com.projetocamera.ui.LocalHapticLevel provides appPrefs.haptics,
    ) {
    ProjetoCameraTheme(mode = if (darkOnly) ThemeMode.DARK else ThemeMode.SYSTEM, dynamic = appPrefs.dynamicColor && !darkOnly,
        accent = appPrefs.accent, choice = appPrefs.theme) {
        if (!appPrefs.tutorialDone) {
            val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
            Surface(Modifier.fillMaxSize()) {
                TutorialScreen(onDone = {
                    app.prefs.update { it.copy(tutorialDone = true) }
                    val missing = FIRST_PERMISSIONS.filter { p -> ContextCompat.checkSelfPermission(ctx, p) != PackageManager.PERMISSION_GRANTED }
                    if (missing.isNotEmpty()) perms.launch(missing.toTypedArray())
                })
            }
            return@ProjetoCameraTheme
        }
        val wide = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() } >= 600.dp
        // test tags become resource ids so the Baseline Profile / Macrobenchmark journeys (UiAutomator) find tabs and lists
        Surface(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }, color = MaterialTheme.colorScheme.background) {
            Row(Modifier.fillMaxSize()) {
                if (wide) {
                    NavigationRail {
                        TABS.forEach { t ->
                            NavigationRailItem(
                                modifier = Modifier.testTag(t.tag),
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
                        if (!wide) {
                            NavigationBar {
                                TABS.forEach { t ->
                                    NavigationBarItem(
                                        modifier = Modifier.testTag(t.tag),
                                        selected = dest?.hasRoute(t.route::class) == true,
                                        onClick = { nav.navigateTab(t.route) },
                                        icon = { Icon(t.icon, null) },
                                        label = { FitText(stringResource(t.label), navLabelStyle()) },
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
        if (toResume > 0 && crash == null) {
            AlertDialog(
                onDismissRequest = { },
                title = { Text(pluralStringResource(R.plurals.resume_title, toResume, toResume)) },
                text = { Text(stringResource(R.string.resume_body)) },
                confirmButton = {
                    TextButton(onClick = {
                        toResume = 0
                        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            br.com.projetocamera.studio.ExportQueue.resume(ctx)
                            br.com.projetocamera.photo.PhotoQueue.resume(ctx)
                        }
                    }) { Text(stringResource(R.string.resume_yes)) }
                },
                dismissButton = { TextButton(onClick = { toResume = 0; QueueFile.clear() }) { Text(stringResource(R.string.resume_no)) } },
            )
        }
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
                onProbe = { nav.navigate(DiagnosticsRoute) },
            )
        }
        composable<StudioRoute> {
            val uris = remember { Incoming.take(IncomingKind.VIDEO) }
            StudioScreen(initialUris = uris, onOpenGallery = { nav.navigateTab(GalleryRoute) }, onManageLuts = { nav.navigate(LutLibraryRoute) })
        }
        composable<PhotoRoute> { br.com.projetocamera.photo.PhotoScreen(onOpenGallery = { nav.navigateTab(GalleryRoute) }) }
        composable<GalleryRoute> {
            br.com.projetocamera.gallery.GalleryScreen(onOpenStudio = { nav.navigateTab(StudioRoute) }, onOpenPhoto = { nav.navigateTab(PhotoRoute) },
                gridMin = listOf(88, 112, 148)[app.prefs.state.collectAsStateWithLifecycle().value.gridSize.coerceIn(0, 2)].dp)
        }
        composable<MoreRoute> {
            MoreScreen(app, onDiagnostics = { nav.navigate(DiagnosticsRoute) }, onLuts = { nav.navigate(LutLibraryRoute) },
                onStorage = { nav.navigate(StorageRoute) }, onAbout = { nav.navigate(AboutRoute) })
        }
        composable<ProbeRoute> { ProbeScreen() }
        composable<DiagnosticsRoute> { DiagnosticsScreen(onBack = { nav.popBackStack() }, onProbeReport = { nav.navigate(ProbeRoute) }) }
        composable<StorageRoute> { StorageScreen(onBack = { nav.popBackStack() }) }
        composable<AboutRoute> { AboutScreen(onBack = { nav.popBackStack() }) }
        composable<LutLibraryRoute> { br.com.projetocamera.ui.luts.LutLibraryScreen(onBack = { nav.popBackStack() }) }
    }
}


/**
 * Tab labels follow the system font up to 1.3x: above that the fixed-height bar would cut them
 * (P4.1, FontScaleTest). The screens themselves use the full scale.
 */
@Composable
private fun navLabelStyle(): androidx.compose.ui.text.TextStyle {
    val base = MaterialTheme.typography.labelMedium
    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    if (scale <= 1.3f) return base
    val k = 1.3f / scale
    return base.copy(fontSize = base.fontSize * k, lineHeight = base.lineHeight * k)
}

/** One line that shrinks to fit instead of being cut (large system font, P4.1). */
@Composable
fun FitText(text: String, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier) {
    val color = androidx.compose.material3.LocalContentColor.current
    androidx.compose.foundation.text.BasicText(
        text, modifier, style = style.copy(color = color), maxLines = 1,
        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
    )
}
