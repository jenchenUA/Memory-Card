package ua.jenchen.saveshelf

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import ua.jenchen.saveshelf.feature.library.LibraryRoute
import ua.jenchen.saveshelf.feature.setup.SetupRoute
import ua.jenchen.saveshelf.feature.spike.ui.SpikeRoute

object Routes {
    const val SETUP = "setup"
    const val LIBRARY = "library"
    const val DIAGNOSTICS = "diagnostics"
}

@Composable
fun SaveShelfNavHost(startDestination: String) {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = startDestination) {
        composable(Routes.SETUP) {
            SetupRoute(onDone = {
                // Fresh library screen so it rescans with the new selection.
                nav.navigate(Routes.LIBRARY) { popUpTo(0) { inclusive = true } }
            })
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
