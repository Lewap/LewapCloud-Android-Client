package com.lewapcloud.client

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.lewapcloud.client.data.local.ShareInbox
import com.lewapcloud.client.ui.RootViewModel
import com.lewapcloud.client.ui.admin.AdminHubRoute
import com.lewapcloud.client.ui.backup.BackupRoute
import com.lewapcloud.client.ui.files.FileBrowserRoute
import com.lewapcloud.client.ui.login.LoginRoute
import com.lewapcloud.client.ui.photos.AlbumDetailRoute
import com.lewapcloud.client.ui.photos.PhotoGalleryRoute
import com.lewapcloud.client.ui.photos.PhotoViewerRoute
import com.lewapcloud.client.ui.search.SearchRoute
import com.lewapcloud.client.ui.settings.SettingsRoute
import com.lewapcloud.client.ui.share.ShareUploadRoute
import com.lewapcloud.client.ui.theme.LewapCloudTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var shareInbox: ShareInbox

    @Inject
    lateinit var imageLoader: ImageLoader

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Install the Hilt-provided Coil loader (authenticated OkHttp client)
        // into Coil's singleton; the gallery uses the singleton AsyncImage
        // overload. setSafe tolerates repeated calls.
        SingletonImageLoader.setSafe { imageLoader }
        // Capture shared files before anything else: the content-URI grant
        // must be copied to cache while the grant is still alive.
        if (intent?.action in listOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) {
            shareInbox.storeIntent(intent!!)
        }
        setContent {
            LewapCloudTheme {
                // Workaround for a platform bug (Google IssueTracker 227926002):
                // when the activity is launched via an intent — e.g. from a share
                // sheet — the window never receives its first frame until the first
                // touch on affected devices/ROMs, so the screen looks frozen. The
                // window's insets are never consumed, so no frame is scheduled.
                // Reading the scaffold's content window insets forces the insets to
                // be consumed, which schedules the first frame. Confirmed fix on
                // multiple devices; wrapping the NavHost in a Scaffold is the
                // equivalent but less reliable.
                ScaffoldDefaults.contentWindowInsets
                Surface(modifier = Modifier.fillMaxSize()) {
                    LewapCloudNavHost()
                }
            }
        }
    }
}

@Composable
private fun LewapCloudNavHost() {
    val navController = rememberNavController()
    val rootViewModel: RootViewModel = hiltViewModel()
    val session by rootViewModel.session.collectAsStateWithLifecycle()
    val isLoaded by rootViewModel.isLoaded.collectAsStateWithLifecycle()

    // Global guard: whenever the session disappears (explicit logout or a
    // 401 caught by AuthInterceptor), fall back to the login screen.
    // Skipped while the splash is the current destination: the splash's own
    // LaunchedEffect routes to login once validation finishes, and popping the
    // splash here would cancel the in-flight share ingest — which has already
    // cleared ShareInbox.storedIntent — losing the shared files.
    LaunchedEffect(session, isLoaded) {
        val route = navController.currentDestination?.route
        if (isLoaded && session == null && route != "login" && route != "splash") {
            navController.navigate("login") {
                popUpTo(navController.graph.id) { inclusive = true }
            }
        }
    }

    NavHost(navController = navController, startDestination = "splash") {
        composable("splash") {
            LaunchedEffect(Unit) {
                rootViewModel.awaitLoadedAndValidated()
                val loggedIn = rootViewModel.session.value != null
                val target = when {
                    loggedIn && rootViewModel.hasPendingShares() -> "share_upload"
                    loggedIn -> "files"
                    else -> "login"
                }
                navController.navigate(target) {
                    popUpTo("splash") { inclusive = true }
                }
            }
            SplashScreen()
        }
        composable("login") {
            LoginRoute(navController)
        }
        composable("settings") {
            SettingsRoute(navController)
        }
        composable("files") {
            FileBrowserRoute(navController)
        }
        composable("photos") {
            PhotoGalleryRoute(navController)
        }
        composable(
            route = "photos/album/{albumId}",
            arguments = listOf(navArgument("albumId") { type = NavType.StringType }),
        ) { entry ->
            // StringType + manual parse keeps the route version-proof (same
            // convention as the viewer route); a malformed id pops back.
            val albumId = entry.arguments?.getString("albumId")?.toLongOrNull()
            AlbumDetailRoute(navController, albumId)
        }
        composable(
            route = "photos/viewer/{fileId}",
            arguments = listOf(navArgument("fileId") { type = NavType.StringType }),
        ) { entry ->
            // StringType + manual parse keeps the route version-proof; a
            // malformed id simply pops back to the grid.
            val fileId = entry.arguments?.getString("fileId")?.toLongOrNull()
            PhotoViewerRoute(navController, fileId)
        }
        composable("search") {
            SearchRoute(navController)
        }
        composable("admin") {
            AdminHubRoute(navController)
        }
        composable("admin/backup") {
            BackupRoute(navController)
        }
        composable("share_upload") {
            ShareUploadRoute(navController)
        }
    }
}

@Composable
private fun SplashScreen() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("LewapCloud", style = MaterialTheme.typography.headlineMedium)
        CircularProgressIndicator(modifier = Modifier.padding(top = 24.dp))
    }
}