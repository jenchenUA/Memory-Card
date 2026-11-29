package ua.jenchen.saveshelf

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import ua.jenchen.saveshelf.feature.library.LibraryRoute
import ua.jenchen.saveshelf.feature.library.autosync.AutoSyncSetupRoute
import ua.jenchen.saveshelf.feature.library.covers.CoversSetupRoute
import ua.jenchen.saveshelf.feature.setup.SetupRoute
import ua.jenchen.saveshelf.feature.spike.ui.SpikeRoute

object Routes {
    const val SETUP = "setup"
    const val LIBRARY = "library"
    const val DIAGNOSTICS = "diagnostics"
    const val COVERS = "covers"
    const val AUTOSYNC = "autosync"
}

@Composable
fun SaveShelfNavHost(startDestination: String) {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = startDestination) {
        composable(Routes.SETUP) {
            SetupRoute(onDone = {
                // First run (nothing behind the wizard): offer covers next. From the menu: back to a fresh
                // library screen, so it rescans with the new selection.
                val firstRun = nav.previousBackStackEntry == null
                nav.navigate(if (firstRun) Routes.COVERS else Routes.LIBRARY) { popUpTo(0) { inclusive = true } }
            })
        }
        composable(Routes.COVERS) {
            CoversSetupRoute(onDone = { nav.navigate(Routes.AUTOSYNC) { popUpTo(0) { inclusive = true } } })
        }
        composable(Routes.AUTOSYNC) {
            AutoSyncSetupRoute(onDone = { nav.navigate(Routes.LIBRARY) { popUpTo(0) { inclusive = true } } })
        }
        composable(Routes.LIBRARY) {
            LibraryRoute(
                onOpenSources = { nav.navigate(Routes.SETUP) },
                onOpenDiagnostics = { nav.navigate(Routes.DIAGNOSTICS) },
            )
        }
        composable(Routes.DIAGNOSTICS) { SpikeRoute() }
    }
}
