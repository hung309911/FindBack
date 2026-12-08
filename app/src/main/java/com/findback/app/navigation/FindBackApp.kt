package com.findback.app.navigation

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.*
import com.findback.app.NotificationOpen
import com.findback.app.core.ui.*
import com.findback.app.data.local.DeviceNotifications
import com.findback.app.data.remote.GoogleAuth
import com.findback.app.domain.model.ItemType
import com.findback.app.presentation.AppViewModel
import com.findback.app.presentation.admin.ModerationDetailScreen
import com.findback.app.presentation.admin.ModerationScreen
import com.findback.app.presentation.auth.LoginScreen
import com.findback.app.presentation.auth.OnboardingScreen
import com.findback.app.presentation.chat.ChatDetailScreen
import com.findback.app.presentation.chat.ChatListScreen
import com.findback.app.presentation.claim.ClaimScreen
import com.findback.app.presentation.claim.ClaimsScreen
import com.findback.app.presentation.createpost.CreateReportScreen
import com.findback.app.presentation.createpost.ReportViewModel
import com.findback.app.presentation.home.HomeContent
import com.findback.app.presentation.itemdetail.ItemDetailScreen
import com.findback.app.presentation.map.LocationPicker
import com.findback.app.presentation.map.MapScreen
import com.findback.app.presentation.matches.MatchDetailScreen
import com.findback.app.presentation.matches.MatchesScreen
import com.findback.app.presentation.notifications.NotificationScreen
import com.findback.app.presentation.profile.ProfileScreen
import com.findback.app.presentation.qrtag.ProtectedScreen
import com.findback.app.presentation.qrtag.QrDetailScreen
import com.findback.app.presentation.qrtag.ScanScreen
import com.findback.app.presentation.search.SearchScreen
import com.findback.app.presentation.settings.LegalScreen
import com.findback.app.presentation.settings.NotificationPermissionSetup
import com.findback.app.presentation.settings.SettingsScreen
import com.findback.app.presentation.verification.VerificationScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class Tab(
    val route: String,
    val title: String,
    val vi: String,
    val icon: ImageVector,
)

@Composable
fun FindBackApp(
    deepLinkToken: String? = null,
    vm: AppViewModel = hiltViewModel(),
    notificationOpen: NotificationOpen? = null,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val online by vm.online.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val area by vm.area.collectAsStateWithLifecycle()

    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    val form: ReportViewModel = viewModel()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    SideEffect {
        (context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !settings.dark
                isAppearanceLightNavigationBars = !settings.dark
            }
        }
    }

    var pendingToken by rememberSaveable { mutableStateOf(deepLinkToken) }
    var splashDone by remember { mutableStateOf(false) }

    val tabs = listOf(
        Tab("home", "Home", "Trang chủ", Icons.Rounded.Home),
        Tab("map", "Map", "Bản đồ", Icons.Rounded.LocationOn),
        Tab("add", "Add", "Thêm", Icons.Rounded.Add),
        Tab("chats", "Chat", "Trò chuyện", Icons.Rounded.ChatBubbleOutline),
        Tab("profile", "Profile", "Cá nhân", Icons.Rounded.PersonOutline),
    )

    fun go(route: String) {
        nav.navigate(route) { launchSingleTop = true }
    }

    fun home() {
        nav.navigate("home") {
            popUpTo("home") { inclusive = false }
            launchSingleTop = true
        }
    }

    fun back() {
        if (!nav.popBackStack()) go("home")
    }

    LaunchedEffect(Unit) {
        delay(850)
        splashDone = true
    }

    LaunchedEffect(state.ready, state.currentUserId, splashDone, current) {
        if (state.ready && splashDone) {
            if (state.currentUserId != null && current in listOf("splash", "onboarding", "login", "register")) {
                nav.navigate("home") { popUpTo(0) { inclusive = true } }
                pendingToken?.let {
                    go("scan/$it")
                    pendingToken = null
                }
            } else if (
                state.currentUserId == null &&
                current !in listOf("onboarding", "login", "register", "legal/{kind}")
            ) {
                nav.navigate(if (settings.onboardingDone) "login" else "onboarding") {
                    popUpTo(0) { inclusive = true }
                }
            }
        }
    }

    var consumedNotice by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(notificationOpen, state.ready, state.currentUserId, state.isAdmin, splashDone, current) {
        val notice = notificationOpen
        if (
            notice != null &&
            consumedNotice != notice.nonce &&
            state.ready &&
            state.currentUserId != null &&
            splashDone &&
            current !in listOf("splash", "onboarding", "login", "register")
        ) {
            consumedNotice = notice.nonce
            if (notice.userId == state.currentUserId) {
                val route = DeviceNotifications.safeRoute(notice.route)
                if (route != null) {
                    home()
                    go(if (route.startsWith("admin") && !state.isAdmin) "notifications" else route)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        vm.routes.collect { route ->
            if (route.startsWith("published/")) {
                nav.navigate("item/${route.substringAfter('/')}") {
                    popUpTo("home")
                    launchSingleTop = true
                }
            } else {
                go(route)
            }
        }
    }

    LaunchedEffect(error, settings.language) {
        error?.let {
            snackbar.showSnackbar(localizeUi(it, settings.language), actionLabel = "OK")
            vm.clearError()
        }
    }

    FindBackTheme(settings.dark, settings.language) {
        if (
            state.ready &&
            state.currentUserId != null &&
            splashDone &&
            !busy &&
            state.syncError == null &&
            current !in listOf("splash", "onboarding", "login", "register")
        ) {
            NotificationPermissionSetup(state, vm)
        }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (state.currentUserId != null && current in listOf("home", "map", "chats", "profile")) {
                    NavigationBar(
                        modifier = Modifier.shadow(
                            8.dp,
                            ambientColor = Brand.copy(alpha = 0.1f),
                            spotColor = Brand.copy(alpha = 0.1f),
                        ),
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                    ) {
                        tabs.forEach { tab ->
                            NavigationBarItem(
                                selected = current == tab.route,
                                onClick = {
                                    if (tab.route == "add") {
                                        form.reset()
                                        go("create/LOST")
                                    } else {
                                        nav.navigate(tab.route) {
                                            popUpTo("home") { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                },
                                icon = {
                                    if (tab.route == "add") {
                                        Box(
                                            Modifier
                                                .size(46.dp)
                                                .shadow(5.dp, CircleShape, ambientColor = Brand, spotColor = Brand)
                                                .background(Brush.verticalGradient(listOf(Brand, Teal)), CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                tab.icon,
                                                tab.title,
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(28.dp),
                                            )
                                        }
                                    } else {
                                        BadgedBox(
                                            badge = {
                                                if (tab.route == "chats") {
                                                    val unread = state.myChats.sumOf {
                                                        it.unreadCounts[state.currentUserId] ?: 0
                                                    }
                                                    if (unread > 0) {
                                                        Badge { Text(if (unread > 99) "99+" else "$unread") }
                                                    }
                                                }
                                            },
                                        ) {
                                            Icon(tab.icon, tab.title)
                                        }
                                    }
                                },
                                label = {
                                    Text(tr(tab.title, tab.vi), style = MaterialTheme.typography.labelSmall)
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    indicatorColor = Color.Transparent,
                                ),
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                if (!online && state.currentUserId != null) {
                    Surface(color = MaterialTheme.colorScheme.errorContainer) {
                        Text(
                            tr(
                                "You’re offline. Some information may be outdated.",
                                "Bạn đang ngoại tuyến. Một số thông tin có thể chưa được cập nhật.",
                            ),
                            Modifier.fillMaxWidth().padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (state.syncError != null) {
                    Surface(color = MaterialTheme.colorScheme.errorContainer) {
                        Text(
                            state.syncError.orEmpty(),
                            Modifier.fillMaxWidth().padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (busy && state.ready) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }

                NavHost(nav, startDestination = "splash", modifier = Modifier.weight(1f)) {
                    composable("splash") {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(18.dp),
                            ) {
                                BrandLogo(large = true)
                                WelcomeArtwork(Modifier.fillMaxWidth(0.84f).height(190.dp))
                                Text(
                                    tr("Lost something? Find it back.", "Tìm lại đồ, kết nối cộng đồng."),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                CircularProgressIndicator(Modifier.size(24.dp))
                            }
                        }
                    }
                    composable("onboarding") {
                        OnboardingScreen(
                            onStart = {
                                vm.updateSettings(settings.copy(onboardingDone = true))
                                go("register")
                            },
                            onLogin = {
                                vm.updateSettings(settings.copy(onboardingDone = true))
                                go("login")
                            },
                        )
                    }
                    listOf("login", "register").forEach { route ->
                        composable(route) {
                            LoginScreen(
                                vm = vm,
                                register = route == "register",
                                onRegister = { go("register") },
                                onLogin = { go("login") },
                                onGoogle = {
                                    scope.launch {
                                        try {
                                            val token = GoogleAuth.signIn(context)
                                            vm.action { vm.repository.googleLogin(token) }
                                        } catch (e: Exception) {
                                            vm.message(e.message ?: "Google sign-in was not completed.")
                                        }
                                    }
                                },
                                onLegal = { go("legal/$it") },
                            )
                        }
                    }
                    composable("home") {
                        HomeContent(
                            state = state,
                            isDemo = vm.repository.isDemo,
                            onNavigate = { route ->
                                if (route.startsWith("create/")) {
                                    form.reset(ItemType.valueOf(route.substringAfter('/')))
                                    area?.let { a ->
                                        form.update(
                                            form.draft.value.copy(latitude = a.first, longitude = a.second),
                                        )
                                    }
                                }
                                go(route)
                            },
                            onFavorite = { vm.action { vm.repository.toggleFavorite(it) } },
                            area = area,
                            onSelectArea = vm::selectArea,
                            onMessage = vm::message,
                        )
                    }
                    composable("create/{type}") { CreateReportScreen(vm, form, ::back) { go("location") } }
                    composable("location") { LocationPicker(vm, form, ::back) }
                    composable("map") { MapScreen(state, vm, ::go) }
                    listOf("search", "saved", "myreports").forEach { mode ->
                        composable(mode) { SearchScreen(vm, state, ::back, ::go, mode) }
                    }
                    composable("item/{id}") {
                        ItemDetailScreen(it.arguments?.getString("id").orEmpty(), state, vm, ::back, ::go)
                    }
                    composable("matches") { MatchesScreen(state, vm, ::back, ::go) }
                    composable("match/{id}") {
                        MatchDetailScreen(it.arguments?.getString("id").orEmpty(), state, ::back, ::go)
                    }
                    composable("claim/{id}") {
                        ClaimScreen(it.arguments?.getString("id").orEmpty(), state, vm, ::back)
                    }
                    composable("claims") { ClaimsScreen(state, ::back, ::go) }
                    composable("verification/{id}") {
                        VerificationScreen(it.arguments?.getString("id").orEmpty(), state, vm, ::back, ::home)
                    }
                    composable("chats") { ChatListScreen(state, ::go) }
                    composable("chat/{id}") {
                        ChatDetailScreen(it.arguments?.getString("id").orEmpty(), state, vm, ::back, ::go)
                    }
                    composable("profile") { ProfileScreen(state, ::go) }
                    composable("protected") { ProtectedScreen(state, vm, ::back, ::go) }
                    composable("qr/{id}") {
                        QrDetailScreen(it.arguments?.getString("id").orEmpty(), state, vm, ::back, ::go)
                    }
                    composable("scan/{token}") {
                        ScanScreen(it.arguments?.getString("token").orEmpty(), state, vm, ::back)
                    }
                    composable("admin") { ModerationScreen(state, vm, ::back, ::go) }
                    composable("admin/report/{id}") {
                        ModerationDetailScreen(it.arguments?.getString("id").orEmpty(), state, vm, ::back)
                    }
                    composable("notifications") { NotificationScreen(state, vm, ::back, ::go) }
                    composable("settings") { SettingsScreen(state, vm, ::back, ::go) }
                    composable("legal/{kind}") {
                        LegalScreen(it.arguments?.getString("kind").orEmpty(), ::back)
                    }
                }
            }
        }
    }
}
