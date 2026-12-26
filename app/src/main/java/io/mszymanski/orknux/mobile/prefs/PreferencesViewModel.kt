package io.mszymanski.orknux.mobile.prefs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

data class PreferencesState(
    /** Null until read. */
    val me: Me? = null,
    val error: String? = null,
    /** A line saying what was just done, as the web's under the field it changed. */
    val said: String? = null,
    /** The settings being saved now, by name. */
    val saving: Set<String> = emptySet(),
    val tokens: List<UserToken>? = null,
    val clients: List<ClientCredential>? = null,
    /** Null on a server before 1.7.0, which has no Slack links. */
    val slack: List<SlackLink>? = null,
    val slackCode: SlackLinkCode? = null,
    val passwordSaid: String? = null,
    val changingPassword: Boolean = false,
)

/** User Preferences on the web: what the signed-in person keeps with their account. */
class PreferencesViewModel(private val api: PreferencesApi) : ViewModel() {
    private val _state = MutableStateFlow(PreferencesState())
    val state: StateFlow<PreferencesState> = _state.asStateFlow()

    init {
        reload()
    }

    fun reload() {
        viewModelScope.launch {
            try {
                val me = api.me()
                _state.update { it.copy(me = me, error = null) }
                if (me.tokensAllowed) runCatching { api.tokens() }.onSuccess { found -> _state.update { it.copy(tokens = found) } }
                runCatching { api.clients() }.onSuccess { found -> _state.update { it.copy(clients = found) } }
                if (runCatching { api.since170() }.getOrDefault(false)) {
                    runCatching { api.slackLinks() }.onSuccess { found -> _state.update { it.copy(slack = found) } }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "Your preferences could not be read.") }
            }
        }
    }

    private fun save(what: String, done: (Me) -> String? = { null }, call: suspend (Me) -> Me) {
        val me = _state.value.me ?: return
        viewModelScope.launch {
            _state.update { it.copy(saving = it.saving + what, said = null, error = null) }
            try {
                val now = call(me)
                _state.update { it.copy(me = now, said = done(now)) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "That could not be saved.") }
            } finally {
                _state.update { it.copy(saving = it.saving - what) }
            }
        }
    }

    fun setEmail(email: String) = save("email", { now ->
        if (now.email.isNullOrBlank()) "Cleared. Your directory entry fills it in again at your next sign-in." else "Saved. Signing in no longer overwrites it."
    }) { api.setEmail(it, email) }

    fun setIssueEmail(on: Boolean) = save("issueEmail") { api.setIssueEmail(it, on) }
    fun setCostShown(on: Boolean) = save("cost") { api.setCostShown(it, on) }
    fun setAvatarShown(on: Boolean) = save("avatar") { api.setAvatarShown(it, on) }
    fun setSpeedShown(on: Boolean) = save("speed") { api.setSpeedShown(it, on) }
    fun setLanguage(language: String?) = save("language") { api.setLanguage(it, language) }
    fun setTimeZone(zone: String?) = save("timeZone") { api.setTimeZone(it, zone) }
    fun setChannelsListed(count: Int) = save("channels") { api.setChannelsListed(it, count.coerceIn(Preferences.CHANNELS_LISTED)) }

    /** As the web checks it before asking: what is missing, said in one line. */
    fun changePassword(current: String, new: String, again: String, onChanged: () -> Unit) {
        val missing = Preferences.passwordMissing(current, new, again)
        if (missing != null) {
            _state.update { it.copy(passwordSaid = missing) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(changingPassword = true, passwordSaid = null) }
            try {
                api.changePassword(current, new)
                _state.update { it.copy(passwordSaid = "Password changed. You stay signed in here; your other sessions were signed out.") }
                onChanged()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(passwordSaid = "Password not changed. ${failure.message.orEmpty()}".trim()) }
            } finally {
                _state.update { it.copy(changingPassword = false) }
            }
        }
    }

    fun revokeToken(token: UserToken) = remove("The token could not be revoked.", { api.revokeToken(token.id) }) {
        it.copy(tokens = it.tokens?.filterNot { t -> t.id == token.id })
    }

    fun disconnect(one: ClientCredential) = remove("It could not be disconnected.", { api.disconnectClient(one.id) }) {
        it.copy(clients = it.clients?.filterNot { c -> c.id == one.id })
    }

    fun unlink(link: SlackLink) = remove("It could not be unlinked.", { api.unlinkSlack(link.id) }) {
        it.copy(slack = it.slack?.filterNot { l -> l.id == link.id })
    }

    fun startSlackLink() {
        viewModelScope.launch {
            runCatching { api.startSlackLink() }
                .onSuccess { code -> _state.update { it.copy(slackCode = code) } }
                .onFailure { failure -> _state.update { it.copy(error = failure.message ?: "A link could not be started.") } }
        }
    }

    /** Looks again whether the link was made, as the web's page does while the code is good. */
    fun checkSlack() {
        viewModelScope.launch {
            runCatching { api.slackLinks() }.onSuccess { found ->
                _state.update { s -> s.copy(slack = found, slackCode = s.slackCode.takeIf { found.size == s.slack?.size }) }
            }
        }
    }

    fun forgetSlackCode() = _state.update { it.copy(slackCode = null) }

    private fun remove(failed: String, call: suspend () -> Boolean, gone: (PreferencesState) -> PreferencesState) {
        viewModelScope.launch {
            runCatching { call() }
                .onSuccess { _state.update(gone) }
                .onFailure { failure -> _state.update { it.copy(error = failure.message ?: failed) } }
        }
    }

    fun dismiss() = _state.update { it.copy(error = null, said = null) }
}

object Preferences {
    val CHANNELS_LISTED = 1..50
    const val SHORTEST_PASSWORD = 12

    /** The languages the web is in, each named in itself. */
    val LANGUAGES = listOf("en" to "English", "pl" to "Polski")

    /** Null where it may be asked; otherwise what is missing, as the web lists it. */
    fun passwordMissing(current: String, new: String, again: String): String? {
        val missing = listOfNotNull(
            "your current password".takeIf { current.isEmpty() },
            "a new password of at least $SHORTEST_PASSWORD characters".takeIf { new.length < SHORTEST_PASSWORD },
            "the new password typed the same twice".takeIf { new.length >= SHORTEST_PASSWORD && new != again },
        )
        return if (missing.isEmpty()) null else "Still needed: ${missing.joinToString(", ")}."
    }

    /** "Read and write", "Read-only" or "Custom: 3 tools", and the workspaces it is held to. */
    fun access(token: UserToken): String = listOfNotNull(
        when {
            token.tools != null -> "Custom: ${token.tools.size} ${if (token.tools.size == 1) "tool" else "tools"}"
            token.readOnly -> "Read-only"
            else -> "Read and write"
        },
        token.workspaces?.let { "${it.size} ${if (it.size == 1) "workspace" else "workspaces"}" },
    ).joinToString(" · ")

    /** Zone ids as a picker offers them: sorted, the device's own first. */
    fun zones(device: String = java.time.ZoneId.systemDefault().id): List<String> =
        listOf(device) + java.time.ZoneId.getAvailableZoneIds().filter { it.contains('/') && !it.startsWith("Etc/") && !it.startsWith("SystemV/") && it != device }.sorted()
}
