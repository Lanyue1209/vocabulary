package com.vocabulary.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.vocabulary.app.ui.WordbookListScreen
import com.vocabulary.app.ui.settings.ApiSettingsScreen
import com.vocabulary.app.ui.study.StudyScreen
import com.vocabulary.app.ui.study.StudyViewModel
import com.vocabulary.app.ui.theme.VocabularyTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VocabularyTheme {
                VocabularyNavHost()
            }
        }
    }
}

@Composable
private fun VocabularyNavHost() {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = "wordbooks") {
        composable("wordbooks") {
            WordbookListScreen(
                onStudyAll = { navController.navigate("study") },
                onStudyWordbook = { wordbookId ->
                    navController.navigate("study?wordbookId=$wordbookId")
                },
                onOpenSettings = { navController.navigate("settings") }
            )
        }

        composable("settings") {
            ApiSettingsScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route = "study?wordbookId={wordbookId}",
            arguments = listOf(
                navArgument("wordbookId") {
                    type = NavType.LongType
                    defaultValue = -1L
                }
            )
        ) { entry ->
            val wordbookId = entry.arguments?.getLong("wordbookId") ?: -1L
            val application = LocalContext.current.applicationContext as VocabApp
            val studyViewModel: StudyViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        StudyViewModel(
                            application = application,
                            wordbookId = wordbookId.takeIf { it > 0 }
                        )
                    }
                }
            )
            StudyScreen(
                viewModel = studyViewModel,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
