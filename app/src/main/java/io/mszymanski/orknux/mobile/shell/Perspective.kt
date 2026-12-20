package io.mszymanski.orknux.mobile.shell

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import io.mszymanski.orknux.mobile.core.AppSession
import io.mszymanski.orknux.mobile.core.OrknuxClient
import java.io.IOException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

/** What a perspective is given to draw itself with. */
class PerspectiveContext(
    val session: AppSession,
    val client: OrknuxClient,
    /** Read while drawing: it arrives after the graph is built, and the graph is only built once. */
    val userName: () -> String?,
    val navController: NavController,
    /** Goes to another perspective, keeping where each one was, as the top-left menu does. */
    val switchTo: (Perspective) -> Unit,
)

/**
 * One of the product's top-level areas, as in the web client's top bar: Chat,
 * Flow, Workspace and so on. Adding one means writing its screens and listing it
 * in [Perspectives]; the top-left [PerspectiveMenu] of its first screen goes to the others.
 */
class Perspective(
    val route: String,
    val label: String,
    val icon: ImageVector,
    /** The server's module it is: `perspective.page`, as Admin Settings → Modules switches it off. */
    val module: String,
    /** The name under its bottom-bar icon, where five share the width: short enough not to wrap. */
    val barLabel: String = label,
    val graph: NavGraphBuilder.(PerspectiveContext) -> Unit,
) {
    /** Whether an administrator switched it off for the installation: its page, or the whole perspective it is under. */
    fun switchedOff(off: Set<String>): Boolean = module in off || module.substringBefore('.') in off
}

/** The perspectives the server has not switched off, as the shell provides them to the menu. */
val LocalOffered = staticCompositionLocalOf<List<Perspective>> { Perspectives }

/** The ids switched off on the server; nothing where the server predates modules (1.5.8) or cannot be asked now. */
suspend fun switchedOff(client: OrknuxClient): Set<String> = try {
    client.graphql(ListSerializer(String.serializer()), "modulesSwitchedOff", "query { modulesSwitchedOff }").toSet()
} catch (failure: IOException) {
    emptySet()
}
