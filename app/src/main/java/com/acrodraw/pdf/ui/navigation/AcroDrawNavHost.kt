package com.acrodraw.pdf.ui.navigation

import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.acrodraw.pdf.ui.home.HomeScreen
import com.acrodraw.pdf.ui.project.ProjectScreen
import com.acrodraw.pdf.ui.viewer.ViewerScreen

@Composable
fun AcroDrawNavHost(windowSizeClass: WindowSizeClass) {
    val nav = rememberNavController()
    val expanded = windowSizeClass.widthSizeClass == WindowWidthSizeClass.Expanded
    NavHost(navController = nav, startDestination = "home") {
        composable("home") {
            HomeScreen(onOpenProject = { nav.navigate("project/$it") })
        }
        composable("project/{projectId}") { entry ->
            ProjectScreen(
                projectId = entry.arguments?.getString("projectId").orEmpty(),
                onBack = { nav.popBackStack() },
                onOpenDocument = { nav.navigate("viewer/$it") },
            )
        }
        composable("viewer/{documentId}") { entry ->
            ViewerScreen(
                documentId = entry.arguments?.getString("documentId").orEmpty(),
                twoPane = expanded,
                onBack = { nav.popBackStack() },
            )
        }
    }
}
