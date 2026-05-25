package com.mangaautominer

import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.mangaautominer.anki.FlashCardsContract
import com.mangaautominer.ui.MainScreen
import com.mangaautominer.ui.SettingsScreen
import com.mangaautominer.ui.theme.MangaAutoMinerTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val requestAnkiPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted && viewModel.ankiAvailable()) viewModel.refreshAnkiCatalog()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ensureAnkiPermission()

        setContent {
            MangaAutoMinerTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val nav = rememberNavController()
                    NavHost(navController = nav, startDestination = "main") {
                        composable("main") {
                            MainScreen(
                                viewModel = viewModel,
                                onOpenSettings = { nav.navigate("settings") },
                            )
                        }
                        composable("settings") {
                            SettingsScreen(
                                viewModel = viewModel,
                                onBack = { nav.popBackStack() },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The catalog only loads after the permission is granted, so refresh whenever we come back.
        if (viewModel.ankiAvailable()) viewModel.refreshAnkiCatalog()
    }

    private fun ensureAnkiPermission() {
        val granted = ContextCompat.checkSelfPermission(
            this, FlashCardsContract.READ_WRITE_PERMISSION
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            requestAnkiPermission.launch(FlashCardsContract.READ_WRITE_PERMISSION)
        }
    }
}
