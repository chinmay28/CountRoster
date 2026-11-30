package io.github.chinmay28.countroster.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.chinmay28.countroster.countRoster
import io.github.chinmay28.countroster.core.mode.AppMode
import io.github.chinmay28.countroster.core.mode.ModeSwitch
import io.github.chinmay28.countroster.phone.PhoneData

/**
 * The native app's shell — the web client's AppLayout: brand + version, the
 * hidden-mode eye, the mode badge with its one-tap switch, the developer
 * mark; the tab bar (Home · Groups · Data) and the "new tracker" button.
 * Transactions has no tab here: it isn't in the phone app yet (see Data).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneApp(data: PhoneData, quickTracker: String?, onQuickHandled: () -> Unit, switchToServer: () -> Unit) {
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val env = remember { PhoneEnv(data, scope, snackbar, navFor(nav, switchToServer)) }
    val t = LocalTokens.current
    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    var devFlash by remember { mutableStateOf(false) }

    LaunchedEffect(quickTracker) {
        if (quickTracker != null) {
            nav.navigate("quick/$quickTracker")
            onQuickHandled()
        }
    }

    CompositionLocalProvider(LocalEnv provides env) {
        // The quick-log screen renders outside the shell, as on the web: no
        // header, no tab bar. (One NavHost throughout, so its back stack
        // survives the chrome coming and going.)
        val chrome = route != "quick/{id}"
        Scaffold(
            containerColor = t.bg,
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                if (chrome) Column {
                    TopAppBar(
                        title = { Brand(env) },
                        actions = { HeaderEnd(env) { devFlash = true } },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = t.bg),
                    )
                    HorizontalDivider(color = t.border)
                }
            },
            bottomBar = {
                if (route in TAB_ROUTES) {
                    NavigationBar(containerColor = t.surface) {
                        for ((r, label, icon) in TABS) {
                            NavigationBarItem(
                                selected = route == r,
                                onClick = {
                                    nav.navigate(r) {
                                        popUpTo("home") { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(icon, contentDescription = null) },
                                label = { Text(label, fontSize = 11.sp) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = t.primary, selectedTextColor = t.primary,
                                    unselectedIconColor = t.muted, unselectedTextColor = t.muted,
                                    indicatorColor = t.primary.copy(alpha = 0.14f),
                                ),
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                if (route in TAB_ROUTES) {
                    FloatingActionButton(
                        onClick = { env.nav.newTracker() }, shape = CircleShape,
                        containerColor = t.primary, contentColor = t.primaryInk,
                        modifier = Modifier.semantics { contentDescription = "New tracker" },
                    ) { Icon(WebIcons.Plus, contentDescription = null, modifier = Modifier.size(26.dp)) }
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxSize()) { Routes(nav) }
        }
        DevFlash(devFlash) { devFlash = false }
    }
}

private val TABS = listOf(
    Triple("home", "Home", WebIcons.Home),
    Triple("groups", "Groups", WebIcons.Groups),
    Triple("data", "Data", WebIcons.Data),
)
private val TAB_ROUTES = TABS.map { it.first }.toSet()

@Composable
private fun Routes(nav: NavHostController) {
    NavHost(nav, startDestination = "home") {
        composable("home") { HomeScreen() }
        composable("groups") { GroupsScreen() }
        composable("data") { DataScreen() }
        composable("new") { TrackerFormScreen(null) }
        composable("tracker/{id}") { TrackerDetailScreen(it.arguments?.getString("id").orEmpty()) }
        composable("tracker/{id}/edit") { TrackerFormScreen(it.arguments?.getString("id")) }
        composable("quick/{id}") { QuickLogScreen(it.arguments?.getString("id").orEmpty()) }
    }
}

private fun navFor(nav: NavHostController, switchToServer: () -> Unit) = object : PhoneNav {
    override fun home() { nav.navigate("home") { popUpTo("home") { inclusive = true } } }
    override fun groups() { nav.navigate("groups") }
    override fun data() { nav.navigate("data") }
    override fun tracker(id: String) { nav.navigate("tracker/$id") }
    override fun edit(id: String) { nav.navigate("tracker/$id/edit") }
    override fun newTracker() { nav.navigate("new") }
    override fun quick(id: String) { nav.navigate("quick/$id") }
    override fun back() {
        if (!nav.popBackStack()) home()
    }
    override fun switchToServer() = switchToServer()
}

/** Name over version, as a lockup; also the hidden-mode tap target. */
@Composable
private fun Brand(env: PhoneEnv) {
    val t = LocalTokens.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { env.registerBrandTap() },
    ) {
        BrandLogo(26.dp)
        Spacer(Modifier.width(8.dp))
        Column {
            Text("CountRoster", style = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.Bold, color = t.text))
            Text(env.data.appVersion, style = TextStyle(fontFamily = Mono, fontSize = 10.sp, letterSpacing = 0.5.sp, color = t.muted))
        }
        if (env.hiddenEnabled) {
            Icon(
                WebIcons.Eye, contentDescription = "Hidden trackers visible",
                tint = t.muted, modifier = Modifier.padding(start = 6.dp).size(16.dp),
            )
        }
    }
}

/** The mode badge (always visible) with the switch in its menu, and the developer mark. */
@Composable
private fun HeaderEnd(env: PhoneEnv, onDevBadge: () -> Unit) {
    val t = LocalTokens.current
    val modes = LocalContext.current.countRoster.modes
    var menu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box {
            Text(
                "● " + ModeSwitch.badge(modes.load()),
                style = TextStyle(fontFamily = Mono, fontSize = 11.sp, color = t.primaryInk),
                modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(t.primary.copy(alpha = 0.85f))
                    .clickable { menu = true }.padding(horizontal = 10.dp, vertical = 4.dp)
                    .semantics { contentDescription = "On this phone. Tap to switch." },
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(ModeSwitch.switchLabel(modes.load(), AppMode.PHONE)) },
                    leadingIcon = { Icon(WebIcons.Switch, contentDescription = null) },
                    onClick = { menu = false; env.nav.switchToServer() },
                )
                DropdownMenuItem(text = { Text("Your data & about") }, onClick = { menu = false; env.nav.data() })
            }
        }
        IconButton(onClick = { menu = true }) { Icon(WebIcons.More, contentDescription = "More") }
        DevBadgeButton(onDevBadge)
        Spacer(Modifier.width(8.dp))
    }
}
