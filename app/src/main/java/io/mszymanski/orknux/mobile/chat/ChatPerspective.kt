package io.mszymanski.orknux.mobile.chat

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import io.mszymanski.orknux.mobile.group.GroupApi
import io.mszymanski.orknux.mobile.group.GroupListViewModel
import io.mszymanski.orknux.mobile.group.GroupScreen
import io.mszymanski.orknux.mobile.group.GroupViewModel
import io.mszymanski.orknux.mobile.shell.switchedOff
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.navArgument
import io.mszymanski.orknux.mobile.agent.AGENT_SAVED
import io.mszymanski.orknux.mobile.agent.agentSettingsRoute
import io.mszymanski.orknux.mobile.design.OrkIcons
import io.mszymanski.orknux.mobile.shell.OPTIONS_ROUTE
import io.mszymanski.orknux.mobile.shell.Perspective

private const val LIST = "chat/list"
private const val NEW = "new"
private const val GROUP = "group/{group}"

/** A channel or direct conversation, as a notification or a link opens one. */
fun groupRoute(id: String) = "group/$id"

val ChatPerspective = Perspective(
    route = "chat",
    label = "Chat",
    icon = OrkIcons.Message,
    module = "chat.chats",
) { context ->
    navigation(startDestination = LIST, route = "chat") {
        composable(LIST) {
            val api = remember(context.client) { ChatApi(context.client) }
            val model: ChatListViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { ChatListViewModel(api, io.mszymanski.orknux.mobile.notify.BellApi(context.client), { context.session.lastWorkspace }) { context.session.lastWorkspace = it } }
                },
            )
            val groupApi = remember(context.client) { GroupApi(context.client) }
            val groups: GroupListViewModel = viewModel(factory = viewModelFactory { initializer { GroupListViewModel(groupApi) } })
            // Offered unless an administrator switched channels off, as the web leaves them out of its sidebar.
            LaunchedEffect(context.client) {
                val off = switchedOff(context.client)
                groups.switchedOff("chat.groups" in off || "chat" in off)
            }
            val me by produceState<String?>(null, context.client) { value = runCatching { context.session.user(context.client).username }.getOrNull() }
            ChatListScreen(
                model,
                context.userName(),
                onOpen = { workspace, chat -> context.navController.navigate("chat/$workspace/$chat") },
                onNew = { workspace -> context.navController.navigate("chat/$workspace/$NEW") },
                onOptions = { context.navController.navigate(OPTIONS_ROUTE) },
                onSignOut = context.session::signOut,
                onPerspective = context.switchTo,
                groups = groups,
                me = me,
                onOpenGroup = { context.navController.navigate(groupRoute(it.id)) },
                onRoute = { route -> runCatching { context.navController.navigate(route) }.isSuccess },
            )
        }
        composable(GROUP, listOf(navArgument("group") { type = NavType.StringType })) { entry ->
            val id = entry.arguments?.getString("group").orEmpty()
            val api = remember(context.client) { GroupApi(context.client) }
            val model: GroupViewModel = viewModel(
                factory = viewModelFactory { initializer { GroupViewModel(api, id) { context.session.user(context.client).username } } },
            )
            GroupScreen(model, context.client, listenOf = { context.session.listenEngine }, onBack = { context.navController.popBackStack() })
        }
        composable(
            "chat/{workspace}/{chat}",
            listOf(navArgument("workspace") { type = NavType.StringType }, navArgument("chat") { type = NavType.StringType }),
        ) { entry ->
            val workspace = entry.arguments?.getString("workspace").orEmpty()
            val chat = entry.arguments?.getString("chat")?.takeUnless { it == NEW }
            val api = remember(context.client) { ChatApi(context.client) }
            val model: ConversationViewModel = viewModel(
                factory = viewModelFactory { initializer { ConversationViewModel(api, workspace, chat, context.session.chatCache(context.client)) } },
            )
            val agentSaved by entry.savedStateHandle.getStateFlow(AGENT_SAVED, 0L).collectAsState()
            LaunchedEffect(agentSaved) { if (agentSaved != 0L) model.agentChanged() }
            ConversationScreen(
                model,
                base = context.client.base,
                workspaceId = workspace,
                client = context.client,
                engineOf = { context.session.speechEngine },
                listenOf = { context.session.listenEngine },
                thinkingPauseOf = { context.session.thinkingPauseMs },
                thinkingPitchOf = { context.session.thinkingPitchHz },
                speedOf = { context.session.speechSpeed },
                onSpeedChosen = { context.session.speechSpeed = it },
                onAgentSettings = { agent -> context.navController.navigate(agentSettingsRoute(workspace, agent)) },
                onBack = { context.navController.popBackStack() },
            )
        }
    }
}
