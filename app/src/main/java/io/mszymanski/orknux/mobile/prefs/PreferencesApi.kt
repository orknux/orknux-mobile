package io.mszymanski.orknux.mobile.prefs

import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.core.OrknuxJson
import io.mszymanski.orknux.mobile.core.ServerFeatures
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The signed-in person's own settings, as the web's Preferences page keeps them: with the account, so they follow it
 * to another machine. Read from `/api/session`, the one place a person who is not an administrator can read them.
 */
@Serializable
data class Me(
    val username: String = "",
    val displayName: String? = null,
    val admin: Boolean = false,
    val email: String? = null,
    /** Mail about issues, as the bell rings for them. */
    val emailNotifications: Boolean = true,
    /** en or pl; null lets the browser's language decide. */
    val language: String? = null,
    val chatCostShown: Boolean = true,
    val chatAvatarShown: Boolean = true,
    val chatSpeedShown: Boolean = true,
    /** How many channels the Chat page lists before Show all, 1 to 50. */
    val groupChatsShown: Int = 5,
    /** An IANA zone; null is the device's own. */
    val timeZone: String? = null,
    /** Only an account of this server's own may hold tokens. */
    val tokensAllowed: Boolean = false,
    /** Only an account of this server's own, with a password, may change it here. */
    val passwordChangeable: Boolean = false,
) {
    val name: String get() = displayName?.takeIf { it.isNotBlank() } ?: username
}

/** What a setter answers with: the account as it now is. */
@Serializable
internal data class AppUser(
    val email: String? = null,
    val emailNotifications: Boolean = true,
    val chatCostShown: Boolean = true,
    val chatAvatarShown: Boolean = true,
    val chatSpeedShown: Boolean = true,
    val language: String? = null,
    val timeZone: String? = null,
)

@Serializable
internal data class Shown(val groupChatsShown: Int = 5)

/** A token that is the person by another door; its secret is never shown again. */
@Serializable
data class UserToken(
    val id: String = "",
    val name: String = "",
    val createdAt: String = "",
    val lastUsedAt: String? = null,
    val readOnly: Boolean = false,
    /** Null unless it may call only these tools. */
    val tools: List<String>? = null,
    /** Null for every workspace. */
    val workspaces: List<String>? = null,
)

/** The Chrome extension, Orknux for Windows or the Claude Code plugin, connected with a one-time code. */
@Serializable
data class ClientCredential(val id: String = "", val name: String = "", val client: String = "", val createdAt: String = "", val lastUsedAt: String? = null)

/** A Slack account linked to this one, so an agent messaged there may use this person's Chrome. From 1.7.0. */
@Serializable
data class SlackLink(val id: String = "", val slackTeamId: String = "", val slackUserId: String = "", val slackName: String? = null, val linkedAt: String = "")

/** What to paste to the Orknux bot in Slack: "link CODE", good once, for ten minutes. */
@Serializable
data class SlackLinkCode(val code: String = "", val expiresAt: String = "", val message: String = "")

private const val USER_FIELDS = "email emailNotifications chatCostShown chatAvatarShown chatSpeedShown language timeZone"

class PreferencesApi(private val client: OrknuxClient) {
    suspend fun me(): Me = client.send(client.request("/api/session").build()) { OrknuxJson.decodeFromString(Me.serializer(), it.body.string()) }

    /** Slack links: a server from 1.7.0. */
    suspend fun since170(): Boolean = ServerFeatures.v170(client)

    /** Blank hands the address back to the directory, which fills it in again at the next sign-in. */
    suspend fun setEmail(me: Me, email: String): Me = setWith(
        "setUserEmail", "(\$e: String)", "(email: \$e)", buildJsonObject { if (email.isBlank()) put("e", JsonNull) else put("e", email.trim()) }, me,
    )

    suspend fun setIssueEmail(me: Me, on: Boolean): Me = setWith("setUserEmailNotifications", "(\$on: Boolean!)", "(enabled: \$on)", buildJsonObject { put("on", on) }, me)
    suspend fun setCostShown(me: Me, on: Boolean): Me = setWith("setChatCostShown", "(\$on: Boolean!)", "(shown: \$on)", buildJsonObject { put("on", on) }, me)
    suspend fun setAvatarShown(me: Me, on: Boolean): Me = setWith("setChatAvatarShown", "(\$on: Boolean!)", "(shown: \$on)", buildJsonObject { put("on", on) }, me)
    suspend fun setSpeedShown(me: Me, on: Boolean): Me = setWith("setChatSpeedShown", "(\$on: Boolean!)", "(shown: \$on)", buildJsonObject { put("on", on) }, me)

    /** Null lets the device's language decide. */
    suspend fun setLanguage(me: Me, language: String?): Me =
        setWith("setMyLanguage", "(\$l: String)", "(language: \$l)", buildJsonObject { if (language == null) put("l", JsonNull) else put("l", language) }, me)

    /** Null is the device's own zone. */
    suspend fun setTimeZone(me: Me, zone: String?): Me =
        setWith("setMyTimeZone", "(\$z: String)", "(timeZone: \$z)", buildJsonObject { if (zone == null) put("z", JsonNull) else put("z", zone) }, me)

    suspend fun setChannelsListed(me: Me, count: Int): Me = me.copy(
        groupChatsShown = client.graphql(
            Shown.serializer(), "setGroupChatsShown",
            "mutation (\$n: Int!) { setGroupChatsShown(count: \$n) { groupChatsShown } }", buildJsonObject { put("n", count) },
        ).groupChatsShown,
    )

    private suspend fun setWith(field: String, params: String, args: String, vars: kotlinx.serialization.json.JsonObject, me: Me): Me {
        val now = client.graphql(AppUser.serializer(), field, "mutation $params { $field$args { $USER_FIELDS } }", vars)
        return me.copy(
            email = now.email, emailNotifications = now.emailNotifications, chatCostShown = now.chatCostShown,
            chatAvatarShown = now.chatAvatarShown, chatSpeedShown = now.chatSpeedShown, language = now.language, timeZone = now.timeZone,
        )
    }

    /** Signs out every other session of the account; this one stays. */
    suspend fun changePassword(current: String, new: String): Boolean = client.graphql(
        Boolean.serializer(), "changeMyPassword",
        "mutation (\$c: String!, \$n: String!) { changeMyPassword(currentPassword: \$c, newPassword: \$n) }",
        buildJsonObject { put("c", current); put("n", new) },
    )

    suspend fun tokens(): List<UserToken> = client.graphql(
        ListSerializer(UserToken.serializer()), "myTokens", "query { myTokens { id name createdAt lastUsedAt readOnly tools workspaces } }",
    )

    suspend fun revokeToken(id: String): Boolean = client.graphql(
        Boolean.serializer(), "deleteUserToken", "mutation (\$id: ID!) { deleteUserToken(id: \$id) }", buildJsonObject { put("id", id) },
    )

    suspend fun clients(): List<ClientCredential> = client.graphql(
        ListSerializer(ClientCredential.serializer()), "myClients", "query { myClients { id name client createdAt lastUsedAt } }",
    )

    suspend fun disconnectClient(id: String): Boolean = client.graphql(
        Boolean.serializer(), "disconnectClient", "mutation (\$id: ID!) { disconnectClient(id: \$id) }", buildJsonObject { put("id", id) },
    )

    suspend fun slackLinks(): List<SlackLink> = client.graphql(
        ListSerializer(SlackLink.serializer()), "mySlackLinks", "query { mySlackLinks { id slackTeamId slackUserId slackName linkedAt } }",
    )

    suspend fun startSlackLink(): SlackLinkCode = client.graphql(
        SlackLinkCode.serializer(), "startSlackLink", "mutation { startSlackLink { code expiresAt message } }",
    )

    suspend fun unlinkSlack(id: String): Boolean = client.graphql(
        Boolean.serializer(), "unlinkSlack", "mutation (\$id: ID!) { unlinkSlack(id: \$id) }", buildJsonObject { put("id", id) },
    )
}
