package io.mszymanski.orknux.mobile.docs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.mszymanski.orknux.mobile.core.ApiException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** The editor page, as the model needs it: somebody else's saved document shown, or merged with what is on it. */
interface DocumentPage {
    /** Puts [content] on the page, where nothing was changed on it; gives back the document as the page writes it. */
    suspend fun show(content: String): String?

    /** Merges what is on the page, written over [base], into [theirs]; shows it and gives it back. */
    suspend fun merge(base: String, theirs: String): String?
}

enum class SaveState { SAVED, UNSAVED, SAVING, FAILED }

data class DocumentState(
    val document: DesignDocument? = null,
    val error: String? = null,
    val save: SaveState = SaveState.SAVED,
    /** Why the last save failed. */
    val saveError: String? = null,
    /** It holds something the page cannot (from a newer web): not opened, so nothing typed here can save over it. */
    val unreadable: Boolean = false,
)

const val UNREADABLE = "This document holds something this version of the app cannot show. Open it on the web, or update the app."

/**
 * One document in the editor, saved as it is written: a moment after the last change, on leaving, and when the app
 * goes to the background. Each save is checked against the revision it was written over; where somebody saved first,
 * theirs is read and what was written here is merged into it passage by passage, as the web's editor does, so
 * nobody's writing is lost.
 */
class DocumentViewModel(private val api: DocumentApi, private val id: String) : ViewModel() {
    private val _state = MutableStateFlow(DocumentState())
    val state: StateFlow<DocumentState> = _state.asStateFlow()

    var page: DocumentPage? = null

    /** The document as last saved, and as it is on the page now; both as the page writes them. */
    private var saved: String? = null
    private var latest: String? = null
    private val saving = Mutex()
    private var waiting: Job? = null

    val unsaved: Boolean get() = latest != null && latest != saved

    /** Reads the document; on a return, somebody else's saves are taken in where nothing here is waiting to be saved. */
    fun load() {
        viewModelScope.launch {
            try {
                val found = api.document(id)
                if (found == null) {
                    _state.update { it.copy(error = "This document is gone.") }
                    return@launch
                }
                val held = _state.value.document
                when {
                    held == null -> _state.update { it.copy(document = found, error = null) }
                    found.revision != held.revision && !unsaved && !saving.isLocked -> {
                        val shown = page?.show(found.content) ?: return@launch
                        saved = shown
                        latest = shown
                        _state.update { it.copy(document = found) }
                    }
                }
            } catch (failure: IOException) {
                if (_state.value.document == null) _state.update { it.copy(error = failure.message ?: "The document could not be read.") }
            }
        }
    }

    /** The page has the document: as it writes it, it is what is saved. */
    fun ready(content: String) {
        saved = content
        latest = content
        _state.update { it.copy(save = SaveState.SAVED, saveError = null) }
    }

    /** The page could not hold the document; it is never saved from here. */
    fun unreadable() {
        waiting?.cancel()
        saved = null
        latest = null
        _state.update { it.copy(unreadable = true, save = SaveState.SAVED) }
    }

    fun changed(content: String) {
        if (_state.value.unreadable) return
        latest = content
        if (!unsaved) {
            if (!saving.isLocked) _state.update { it.copy(save = SaveState.SAVED) }
            return
        }
        _state.update { it.copy(save = SaveState.UNSAVED) }
        waiting?.cancel()
        waiting = viewModelScope.launch {
            delay(PAUSE_MS)
            save()
        }
    }

    /** Saves now, as on leaving; [then] is told whether it is all saved. */
    fun saveNow(then: (Boolean) -> Unit = {}) {
        waiting?.cancel()
        viewModelScope.launch { then(save()) }
    }

    private suspend fun save(): Boolean = saving.withLock {
        repeat(ATTEMPTS) {
            val document = _state.value.document ?: return false
            val mine = latest ?: return true
            if (mine == saved) {
                _state.update { it.copy(save = SaveState.SAVED, saveError = null) }
                return true
            }
            _state.update { it.copy(save = SaveState.SAVING, saveError = null) }
            try {
                val written = api.save(document.id, mine, document.revision)
                saved = mine
                _state.update { it.copy(document = written, save = if (unsaved) SaveState.UNSAVED else SaveState.SAVED) }
                // Written to meanwhile: that goes in the next save.
                if (unsaved) changed(latest!!)
                return true
            } catch (refused: ApiException) {
                if (refused.code != CHANGED) return failed(refused)
                // Somebody saved first: theirs is read, what was written here merged into it, and the merge saved.
                val theirs = try {
                    api.document(document.id)
                } catch (failure: IOException) {
                    return failed(failure)
                } ?: return failed(IOException("This document is gone."))
                val merged = page?.merge(saved ?: mine, theirs.content) ?: return failed(refused)
                saved = theirs.content
                latest = merged
                _state.update { it.copy(document = theirs) }
            } catch (failure: IOException) {
                return failed(failure)
            }
        }
        return failed(IOException("Others keep saving this document; try again in a moment."))
    }

    private fun failed(failure: IOException): Boolean {
        _state.update { it.copy(save = SaveState.FAILED, saveError = failure.message ?: "The document could not be saved.") }
        return false
    }

    private companion object {
        /** How long the writing rests before it is saved, in milliseconds. */
        const val PAUSE_MS = 1500L
        const val ATTEMPTS = 3
        /** The server's name for a save refused because the document was saved since. */
        const val CHANGED = "DocumentChanged"
    }
}
