package io.mszymanski.orknux.mobile.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.mszymanski.orknux.mobile.chat.Workspace
import io.mszymanski.orknux.mobile.design.InitialsTile
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkField
import io.mszymanski.orknux.mobile.design.OrkIcons
import io.mszymanski.orknux.mobile.design.OrknuxMark
import io.mszymanski.orknux.mobile.design.SectionLabel

/**
 * The top left of every top-level screen: where you are - the perspective and the workspace - and, opened, the way
 * to any other. The workspace chosen here is the one every perspective shows; a perspective's pin puts it in the
 * bottom bar - the first five are, until somebody changes it - which is there only while one is pinned.
 */
@Composable
fun PerspectiveMenu(
    route: String,
    workspace: Workspace?,
    workspaces: List<Workspace>,
    onWorkspace: (Workspace) -> Unit,
    onPerspective: (Perspective) -> Unit,
    modifier: Modifier = Modifier,
) {
    val offered = LocalOffered.current
    val current = Perspectives.firstOrNull { it.route == route }
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    // A search only where the workspaces would not all fit below the header: a long list is found, not scrolled.
    val searchable = Menu.overflows(offered.size, workspaces.size, LocalConfiguration.current.screenHeightDp)
    val listed = if (searchable && query.isNotBlank()) workspaces.filter { it.name.contains(query.trim(), ignoreCase = true) } else workspaces
    Box(modifier) {
        Row(
            Modifier.clip(RoundedCornerShape(Ork.radius8)).clickable { open = true }.padding(end = 6.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(Ork.radius8)).background(Ork.surfaceRaised)
                    .border(1.dp, Ork.border, RoundedCornerShape(Ork.radius8)),
                contentAlignment = Alignment.Center,
            ) { OrknuxMark(16.dp) }
            Column(Modifier.widthIn(max = 220.dp)) {
                Text(current?.label ?: "Orknux", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(
                    workspace?.name ?: "…",
                    style = MaterialTheme.typography.bodySmall,
                    color = Ork.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(OrkIcons.ChevronDown, "Switch perspective or workspace", Modifier.size(18.dp), tint = Ork.textSecondary)
        }
        DropdownMenu(open, { open = false; query = "" }, containerColor = Ork.surfaceRaised) {
            SectionLabel("Perspective", Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            offered.forEach { perspective ->
                DropdownMenuItem(
                    text = { Text(perspective.label) },
                    leadingIcon = { Icon(perspective.icon, null, Modifier.size(18.dp), tint = Ork.textSecondary) },
                    trailingIcon = {
                        val pins = LocalPins.current
                        val pinned = perspective.route in pins.pinned
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                                if (perspective == current) Icon(OrkIcons.Check, "Current", Modifier.size(14.dp), tint = Ork.accent)
                            }
                            IconButton({ pins.set(perspective.route, !pinned) }, Modifier.size(36.dp)) {
                                Icon(
                                    OrkIcons.Pin,
                                    if (pinned) "Unpin ${perspective.label} from the bottom bar" else "Pin ${perspective.label} to the bottom bar",
                                    Modifier.size(16.dp),
                                    tint = if (pinned) Ork.accent else Ork.textMuted.copy(alpha = 0.6f),
                                )
                            }
                        }
                    },
                    onClick = { open = false; if (perspective != current) onPerspective(perspective) },
                )
            }
            if (workspaces.isNotEmpty()) {
                HorizontalDivider(color = Ork.border, modifier = Modifier.padding(vertical = 4.dp))
                SectionLabel("Workspace", Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                if (searchable) {
                    OrkField(query, { query = it }, "Search workspaces…", Modifier.padding(horizontal = 12.dp, vertical = 4.dp).widthIn(max = 280.dp), leading = OrkIcons.Search)
                    if (listed.isEmpty()) {
                        Text("No workspace is called that.", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
                    }
                }
                listed.forEach { one ->
                    DropdownMenuItem(
                        text = { Text(one.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { InitialsTile(one.name) },
                        trailingIcon = { if (one.id == workspace?.id) Icon(OrkIcons.Check, "Current", Modifier.size(14.dp), tint = Ork.accent) },
                        onClick = { open = false; query = ""; if (one.id != workspace?.id) onWorkspace(one) },
                    )
                }
            }
        }
    }
}

/** Which perspectives are pinned to the bottom bar, and how to change it; the shell provides it. */
class Pins(val pinned: Set<String>, val set: (route: String, pinned: Boolean) -> Unit)

val LocalPins = staticCompositionLocalOf { Pins(emptySet()) { _, _ -> } }

/** The menu's sizes, in dp, as Material draws it: what decides whether its workspaces need a search. */
internal object Menu {
    private const val ROW = 48
    private const val LABEL = 32
    private const val DIVIDER = 9
    private const val PADDING = 16

    /** What sits above the menu - the status bar and the header - and the margin Material keeps below it. */
    private const val ABOVE = 120

    fun overflows(perspectives: Int, workspaces: Int, screenHeight: Int): Boolean {
        val needed = PADDING + LABEL + perspectives * ROW + DIVIDER + LABEL + workspaces * ROW
        return needed > screenHeight - ABOVE
    }
}
