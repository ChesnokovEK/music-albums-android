package ru.ches.musicalbums.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import ru.ches.musicalbums.app.ui.details.AlbumDetailsRoute
import ru.ches.musicalbums.app.ui.search.SearchRoute

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                MusicAlbumsApp()
            }
        }
    }
}

@Composable
private fun MusicAlbumsApp() {
    val navController = rememberNavController()
    Scaffold(modifier = Modifier.fillMaxSize()) { contentPadding ->
        NavHost(
            navController = navController,
            startDestination = "search",
            modifier = Modifier.fillMaxSize().padding(contentPadding),
        ) {
            composable("search") {
                SearchRoute(onAlbumClick = { id ->
                    navController.navigate("album/$id") { launchSingleTop = true }
                })
            }
            composable(
                route = "album/{albumId}",
                arguments = listOf(navArgument("albumId") { type = NavType.LongType }),
            ) {
                AlbumDetailsRoute(onBack = { navController.popBackStack() })
            }
        }
    }
}
