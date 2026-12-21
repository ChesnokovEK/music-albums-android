package ru.ches.musicalbums.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import ru.ches.musicalbums.app.ui.details.AlbumDetailsRoute
import ru.ches.musicalbums.app.ui.library.LibraryRoute
import ru.ches.musicalbums.app.ui.search.SearchRoute

private enum class MainTab(val route: String, val label: Int, val icon: Int) {
    Search("search", R.string.nav_search, R.drawable.ic_search),
    Library("library", R.string.nav_library, R.drawable.ic_library),
}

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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MusicAlbumsApp() {
    val navController = rememberNavController()
    val entry by navController.currentBackStackEntryAsState()
    val currentTab = MainTab.entries.firstOrNull { it.route == entry?.destination?.route }
    val openAlbum: (Long) -> Unit = { id ->
        navController.navigate("album/$id") { launchSingleTop = true }
    }
    val selectTab: (MainTab) -> Unit = { tab ->
        if (currentTab != tab) {
            navController.navigate(tab.route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }
    val isKeyboardVisible = WindowInsets.isImeVisible
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            if (currentTab != null && !isKeyboardVisible) {
                NavigationBar {
                    for (tab in MainTab.entries) {
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { selectTab(tab) },
                            icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                            label = { Text(stringResource(tab.label)) },
                        )
                    }
                }
            }
        },
    ) { contentPadding ->
        NavHost(
            navController = navController,
            startDestination = MainTab.Search.route,
            modifier = Modifier.fillMaxSize().padding(contentPadding).consumeWindowInsets(contentPadding),
        ) {
            composable(MainTab.Search.route) {
                SearchRoute(isKeyboardVisible = isKeyboardVisible, onAlbumClick = openAlbum)
            }
            composable(MainTab.Library.route) {
                LibraryRoute(onAlbumClick = openAlbum, onSearch = { selectTab(MainTab.Search) })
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
