package io.mszymanski.orknux.mobile.shell

import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.TextButton
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch
import io.mszymanski.orknux.mobile.design.Banner
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import io.mszymanski.orknux.mobile.agent.AgentsPerspective
import io.mszymanski.orknux.mobile.chat.ChatPerspective
import io.mszymanski.orknux.mobile.core.AppSession
import io.mszymanski.orknux.mobile.core.LocalNetwork
import io.mszymanski.orknux.mobile.docs.DocumentsPerspective
import io.mszymanski.orknux.mobile.sheet.SheetsPerspective
import io.mszymanski.orknux.mobile.issue.IssuesPerspective
import io.mszymanski.orknux.mobile.task.TasksPerspective
import io.mszymanski.orknux.mobile.notify.Notifications
import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.feed.FeedsPerspective
import io.mszymanski.orknux.mobile.design.OrknuxTheme
import io.mszymanski.orknux.mobile.design.Sky
import io.mszymanski.orknux.mobile.signin.SignInScreen

/** How many perspectives, from the first, are in the bottom bar until somebody pins or unpins one. */
private const val PINNED_BY_DEFAULT = 5

/** Every perspective this app has, in the order the top-left menu lists them. The next one goes here. */
val Perspectives: List<Perspective> = listOf(
    ChatPerspective, FeedsPerspective, AgentsPerspective, DocumentsPerspective, SheetsPerspective, IssuesPerspective, TasksPerspective,
    io.mszymanski.orknux.mobile.integration.IntegrationsPerspective,
)

@Composable
fun OrknuxRoot(session: AppSession) {
    OrknuxTheme {
        val client by session.client.collectAsState()
        val notice by session.notice.collectAsState()
        val signedIn = client
        if (signedIn == null) {
            SignInScreen(session, notice)
        } else {
            // Keyed by the address and not the client: a client is new on every launch, and this key is part of what
            // the saved screen is found by, so keying by it sent everybody back to the chat list on return.
            androidx.compose.runtime.key(signedIn.base) { Shell(session, signedIn) }
        }
    }
}

@Composable
private fun Shell(session: AppSession, client: OrknuxClient) {
    val navController = rememberNavController()
    var userName by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(client) { userName = runCatching { session.user(client).name }.getOrNull() }

    // Signed in before the app asked for the local network - an update onto Android 17 - is asked now; the screens
    // read again when the question closes, as they do on every return.
    val context = LocalContext.current
    var localRefused by remember { mutableStateOf(false) }
    // Then, once, whether it may notify: two questions at once and Android shows only the first.
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val thenNotify = {
        if (Notifications.mustAsk(context, session)) {
            session.askedToNotify = true
            askNotify.launch(Notifications.PERMISSION)
        }
    }
    val askLocal = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        localRefused = !it
        thenNotify()
    }
    LaunchedEffect(client.base) { if (LocalNetwork.mustAsk(context, client.base)) askLocal.launch(LocalNetwork.PERMISSION) else thenNotify() }
    // Given in Settings after all: the banner goes when the app is back.
    LifecycleResumeEffect(Unit) {
        if (LocalNetwork.granted(context)) localRefused = false
        onPauseOrDispose { }
    }
    // What an administrator switched off, asked again on every return: those perspectives are not offered.
    var off by remember { mutableStateOf(emptySet<String>()) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(client) {
        val asking = scope.launch { off = switchedOff(client) }
        onPauseOrDispose { asking.cancel() }
    }
    val offered = Perspectives.filterNot { it.switchedOff(off) }

    // To another perspective, keeping where each one was: from the menu and from the bar alike.
    val switchTo: (Perspective) -> Unit = remember(navController) {
        { perspective ->
            navController.navigate(perspective.route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    // A notification pressed: its issue or task, over wherever the app was.
    val opening by Opening.route.collectAsState()
    LaunchedEffect(opening) {
        opening?.let { route ->
            Opening.done()
            // Not single-top: every task shares one destination, and that would keep the task already open.
            runCatching { navController.navigate(route) }
        }
    }

    // A link to an issue, a task or a channel of this server, in a message or a comment: drawn here, not in the browser.
    val inApp: (String) -> Boolean = remember(navController, client.base) {
        { uri -> Opening.routeOf(client.base, uri)?.let { route -> runCatching { navController.navigate(route) }.isSuccess } == true }
    }

    Box(Modifier.fillMaxSize()) {
        Sky(Modifier.fillMaxSize(), strength = 0.45f, washAt = 0f)
        Column(Modifier.fillMaxSize()) {
            if (localRefused) {
                Column(Modifier.statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
                    Banner(LocalNetwork.REFUSED)
                    TextButton({ LocalNetwork.openSettings(context) }) { Text("Open Settings", color = Ork.accent) }
                }
            }
            val chosen by session.pinned.collectAsState()
            val pinned = chosen ?: Perspectives.take(PINNED_BY_DEFAULT).map { it.route }.toSet()
            val entry by navController.currentBackStackEntryAsState()
            val destination = entry?.destination
            // On a perspective's first screen only: a conversation or a settings page takes the whole height.
            val home = destination != null && destination.parent?.startDestinationRoute == destination.route &&
                Perspectives.any { it.route == destination.parent?.route }
            val bar = offered.filter { it.route in pinned }
            // Switched off while open: on to the first one still offered.
            val here = destination?.hierarchy?.firstNotNullOfOrNull { node -> Perspectives.firstOrNull { it.route == node.route } }
            LaunchedEffect(here, offered) {
                if (here != null && here !in offered) offered.firstOrNull()?.let(switchTo)
            }
            val barShown = home && bar.isNotEmpty()
            CompositionLocalProvider(
                LocalPins provides Pins(pinned) { route, on -> session.pin(if (on) pinned + route else pinned - route) },
                LocalOffered provides offered,
                LocalInApp provides inApp,
            ) {
            // Above the bottom bar, the bar stands between a screen and Android's navigation bar: nothing there pads for it.
            NavHost(
                navController, startDestination = Perspectives.first().route,
                Modifier.weight(1f).then(if (barShown) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier),
            ) {
                val context = PerspectiveContext(session, client, { userName }, navController, switchTo)
                Perspectives.forEach { perspective -> perspective.graph(this, context) }
                composable(OPTIONS_ROUTE) {
                    val preferences = androidx.lifecycle.viewmodel.compose.viewModel<io.mszymanski.orknux.mobile.prefs.PreferencesViewModel>(
                        factory = viewModelFactory { initializer { io.mszymanski.orknux.mobile.prefs.PreferencesViewModel(io.mszymanski.orknux.mobile.prefs.PreferencesApi(client)) } },
                    )
                    OptionsScreen(session, preferences, onBack = { navController.popBackStack() })
                }
            }
            }
            if (barShown) {
                HorizontalDivider(color = Ork.border)
                NavigationBar(containerColor = Ork.surface, modifier = Modifier.navigationBarsPadding()) {
                    bar.forEach { perspective ->
                        NavigationBarItem(
                            selected = destination?.hierarchy?.any { it.route == perspective.route } == true,
                            onClick = { switchTo(perspective) },
                            icon = { Icon(perspective.icon, null, Modifier.size(20.dp)) },
                            label = { Text(perspective.barLabel, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Ork.textPrimary,
                                selectedTextColor = Ork.textPrimary,
                                indicatorColor = Ork.surfaceHover,
                                unselectedIconColor = Ork.textSecondary,
                                unselectedTextColor = Ork.textSecondary,
                            ),
                        )
                    }
                }
            }
        }
    }
}
