package com.dayone.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.dayone.app.ui.components.hasPermission
import com.dayone.app.ui.screens.CaptureScreen
import com.dayone.app.ui.screens.CompareScreen
import com.dayone.app.ui.screens.CreateProjectScreen
import com.dayone.app.ui.screens.Legal
import com.dayone.app.ui.screens.LegalScreen
import com.dayone.app.ui.screens.LicencesScreen
import com.dayone.app.ui.screens.OnboardingScreen
import com.dayone.app.ui.screens.ProjectHomeScreen
import com.dayone.app.ui.screens.ProjectListScreen
import com.dayone.app.ui.screens.ProjectSettingsScreen
import com.dayone.app.ui.screens.SettingsScreen
import com.dayone.app.ui.screens.SettingsSection
import com.dayone.app.ui.screens.SettingsSectionScreen
import com.dayone.app.ui.screens.TimelineScreen
import com.dayone.app.ui.screens.VideoExportScreen
import com.dayone.app.ui.theme.DayOneTheme

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_OPEN_CAPTURE_PROJECT_ID = "open_capture_project_id"
    }

    private var pendingCaptureProjectId by mutableStateOf<Long?>(null)

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* banner in UI covers denial */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as DayOneApp
        // Terms have to be accepted before anything else opens, and a bumped TERMS_VERSION
        // re-prompts an existing install without touching its data.
        val needsOnboarding = app.settingsRepository.current.let {
            !it.onboardingComplete || it.acceptedTermsVersion < Legal.TERMS_VERSION
        }

        if (savedInstanceState == null) {
            // Required on Android 13+ or the daily reminders can't be shown at all. A first
            // run is asked by the intro instead, next to the reason for asking.
            if (!needsOnboarding && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !hasPermission(Manifest.permission.POST_NOTIFICATIONS)
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            // Only on a real launch: a recreated activity still carries the old intent, and
            // would jump back to the camera.
            pendingCaptureProjectId = intent.captureProjectId()
        }

        setContent {
            val settings by app.settingsRepository.settings.collectAsStateWithLifecycle()

            DayOneTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor,
                amoledDark = settings.amoledDark,
                accentArgb = settings.accentArgb
            ) {
                val navController = rememberNavController()

                AppNavHost(
                    navController = navController,
                    needsOnboarding = rememberSaveable { needsOnboarding }
                )

                // From a notification or a launcher shortcut. The project list always sits
                // underneath, so leaving the camera has somewhere to go back to. Held until
                // the intro is done if the terms still need accepting.
                val blocked = settings.acceptedTermsVersion < Legal.TERMS_VERSION || !settings.onboardingComplete
                LaunchedEffect(pendingCaptureProjectId, blocked) {
                    val projectId = pendingCaptureProjectId ?: return@LaunchedEffect
                    if (blocked) return@LaunchedEffect
                    val current = navController.currentBackStackEntry
                    val alreadyThere = current?.destination?.route == "capture/{projectId}" &&
                        current.arguments?.getLong("projectId") == projectId
                    // Already there means there may be a shot on screen waiting to be kept.
                    if (!alreadyThere && app.repository.getProject(projectId) != null) {
                        navController.navigate("capture/$projectId") { popUpTo("projects") }
                    }
                    // Last, because clearing it restarts this effect.
                    pendingCaptureProjectId = null
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        (application as DayOneApp).updates.onResume()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.captureProjectId()?.let { pendingCaptureProjectId = it }
    }

    private fun Intent.captureProjectId(): Long? =
        getLongExtra(EXTRA_OPEN_CAPTURE_PROJECT_ID, -1L).takeIf { it != -1L }
}

/**
 * Leaves [from], once. A second tap on the back arrow lands while the screen is still
 * sliding away; popping again for it would empty the stack and leave a blank window.
 */
private fun NavHostController.back(from: NavBackStackEntry) {
    if (currentBackStackEntry?.id == from.id && previousBackStackEntry != null) popBackStack()
}

/** Opens [route] from [from], ignoring the extra tap of a double tap. */
private fun NavHostController.open(
    from: NavBackStackEntry,
    route: String,
    builder: NavOptionsBuilder.() -> Unit = {}
) {
    if (currentBackStackEntry?.id == from.id) navigate(route, builder)
}

@Composable
fun AppNavHost(
    navController: NavHostController,
    needsOnboarding: Boolean
) {
    val slideIn = AnimatedContentTransitionScope.SlideDirection.Start
    val slideOut = AnimatedContentTransitionScope.SlideDirection.End

    NavHost(
        navController = navController,
        startDestination = if (needsOnboarding) "onboarding" else "projects",
        modifier = Modifier,
        enterTransition = { slideIntoContainer(slideIn, tween(260)) + fadeIn(tween(200)) },
        exitTransition = { fadeOut(tween(160)) },
        popEnterTransition = { fadeIn(tween(200)) },
        popExitTransition = { slideOutOfContainer(slideOut, tween(260)) + fadeOut(tween(200)) }
    ) {
        composable("onboarding") { entry ->
            OnboardingScreen(
                onFinished = {
                    // Replayed from Settings it goes back there; on a first run, onwards.
                    if (navController.previousBackStackEntry != null) navController.back(entry)
                    else navController.open(entry, "projects") {
                        popUpTo("onboarding") { inclusive = true }
                    }
                },
                onOpenTerms = { navController.open(entry, "terms") },
                onOpenPrivacy = { navController.open(entry, "privacy") }
            )
        }
        composable("terms") { entry -> LegalScreen(privacy = false, onBack = { navController.back(entry) }) }
        composable("privacy") { entry -> LegalScreen(privacy = true, onBack = { navController.back(entry) }) }
        composable("licences") { entry -> LicencesScreen(onBack = { navController.back(entry) }) }
        composable("projects") { entry ->
            ProjectListScreen(
                onOpenProject = { id -> navController.open(entry, "project/$id") },
                onCreateProject = { navController.open(entry, "createProject") },
                onOpenSettings = { navController.open(entry, "settings") },
                onQuickCapture = { id -> navController.open(entry, "capture/$id") }
            )
        }
        composable("settings") { entry ->
            SettingsScreen(
                onBack = { navController.back(entry) },
                onOpenSection = { section -> navController.open(entry, "settings/${section.route}") }
            )
        }
        composable(
            "settings/{section}",
            arguments = listOf(navArgument("section") { type = NavType.StringType })
        ) { entry ->
            SettingsSectionScreen(
                section = SettingsSection.fromRoute(entry.arguments?.getString("section")),
                onBack = { navController.back(entry) },
                onReplayIntro = { navController.open(entry, "onboarding") },
                onOpenTerms = { navController.open(entry, "terms") },
                onOpenPrivacy = { navController.open(entry, "privacy") },
                onOpenLicences = { navController.open(entry, "licences") }
            )
        }
        composable("createProject") { entry ->
            CreateProjectScreen(
                onDone = { navController.back(entry) },
                onCancel = { navController.back(entry) }
            )
        }
        composable(
            "project/{projectId}",
            arguments = listOf(navArgument("projectId") { type = NavType.LongType })
        ) { entry ->
            val projectId = entry.arguments?.getLong("projectId") ?: return@composable
            ProjectHomeScreen(
                projectId = projectId,
                onCapture = { navController.open(entry, "capture/$projectId") },
                onTimeline = { day ->
                    navController.open(entry, "timeline/$projectId" + (day?.let { "?day=$it" } ?: ""))
                },
                onVideoExport = { navController.open(entry, "video/$projectId") },
                onCompare = { navController.open(entry, "compare/$projectId") },
                onProjectSettings = { navController.open(entry, "projectSettings/$projectId") },
                onBack = { navController.back(entry) }
            )
        }
        composable(
            "projectSettings/{projectId}",
            arguments = listOf(navArgument("projectId") { type = NavType.LongType })
        ) { entry ->
            val projectId = entry.arguments?.getLong("projectId") ?: return@composable
            ProjectSettingsScreen(
                projectId = projectId,
                onBack = { navController.back(entry) },
                onDeleted = { navController.popBackStack("projects", inclusive = false) }
            )
        }
        composable(
            "capture/{projectId}",
            arguments = listOf(navArgument("projectId") { type = NavType.LongType })
        ) { entry ->
            val projectId = entry.arguments?.getLong("projectId") ?: return@composable
            CaptureScreen(
                projectId = projectId,
                onDone = { navController.back(entry) }
            )
        }
        composable(
            "timeline/{projectId}?day={day}",
            arguments = listOf(
                navArgument("projectId") { type = NavType.LongType },
                navArgument("day") { type = NavType.LongType; defaultValue = -1L }
            )
        ) { entry ->
            val projectId = entry.arguments?.getLong("projectId") ?: return@composable
            val day = entry.arguments?.getLong("day")?.takeIf { it != -1L }
            TimelineScreen(
                projectId = projectId,
                initialEpochDay = day,
                onBack = { navController.back(entry) }
            )
        }
        composable(
            "compare/{projectId}",
            arguments = listOf(navArgument("projectId") { type = NavType.LongType })
        ) { entry ->
            val projectId = entry.arguments?.getLong("projectId") ?: return@composable
            CompareScreen(projectId = projectId, onBack = { navController.back(entry) })
        }
        composable(
            "video/{projectId}",
            arguments = listOf(navArgument("projectId") { type = NavType.LongType })
        ) { entry ->
            val projectId = entry.arguments?.getLong("projectId") ?: return@composable
            VideoExportScreen(projectId = projectId, onBack = { navController.back(entry) })
        }
    }
}
