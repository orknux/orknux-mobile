package io.mszymanski.orknux.mobile.design

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp

/**
 * Making something new, from the bottom: its name. [note] says where it will go. Stays open while [creating], and
 * shows [error] when that failed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewItemSheet(
    title: String,
    namePlaceholder: String,
    creating: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onCreate: (name: String) -> Unit,
    note: String? = null,
) {
    var name by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val create = { if (name.isNotBlank() && !creating) onCreate(name.trim()) }
    ModalBottomSheet({ if (!creating) onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Ork.surface) {
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Ork.textPrimary)
            note?.let { Text(it, style = MonoLabel, color = Ork.textMuted) }
            OrkField(
                name,
                { name = it },
                namePlaceholder,
                Modifier.focusRequester(focus),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { create() }),
                enabled = !creating,
            )
            error?.let { Banner(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Cancel", onDismiss, Modifier.weight(1f), enabled = !creating)
                PrimaryButton(if (creating) "Creating…" else "Create", create, Modifier.weight(1f), enabled = name.isNotBlank() && !creating)
            }
        }
    }
}

/** How far [ToTop][io.mszymanski.orknux.mobile.feed.ToTop] sits above a [NewButton] sharing its corner. */
val ABOVE_NEW_BUTTON = 64.dp

/** Making something new, in the bottom-right corner of a list, under the thumb. */
@Composable
fun BoxScope.NewButton(description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.align(Alignment.BottomEnd).padding(16.dp).navigationBarsPadding()
            .shadow(6.dp, CircleShape).size(52.dp).clip(CircleShape)
            .background(if (enabled) Ork.accent else Ork.surfaceRaised)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Icon(OrkIcons.Plus, null, Modifier.size(22.dp), tint = if (enabled) Ork.onAccent else Ork.textMuted) }
}
