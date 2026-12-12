package io.mszymanski.orknux.mobile.shell

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import io.mszymanski.orknux.mobile.core.AppSession
import io.mszymanski.orknux.mobile.core.OrknuxClient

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
    /** The name under its bottom-bar icon, where five share the width: short enough not to wrap. */
    val barLabel: String = label,
    val graph: NavGraphBuilder.(PerspectiveContext) -> Unit,
)
