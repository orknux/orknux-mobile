package io.mszymanski.orknux.mobile.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow

/** Where the lines that arrived since the reader last looked begin. */
object Unread {
    /**
     * The place in [items] of the first of the last [count] that [counts] - the server counts answers, or messages,
     * and keeps nothing more of where they start. Null where nothing is unread.
     */
    fun <T> firstOf(items: List<T>, count: Int, counts: (T) -> Boolean = { true }): Int? {
        if (count <= 0) return null
        var left = count
        for (at in items.indices.reversed()) {
            if (counts(items[at])) {
                left--
                if (left == 0) return at
            }
        }
        // Fewer there than the count, as after a summary shortened the thread: all of what is there is new.
        return items.indexOfFirst(counts).takeIf { it >= 0 }
    }

    fun label(count: Int) = if (count == 1) "1 new message" else "$count new messages"
}

/** The line above what is new, as a chat app marks it: across the conversation, in the accent colour. */
@Composable
fun UnreadDivider(count: Int, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f).height(1.dp).background(Ork.accent.copy(alpha = 0.6f)))
        Text(Unread.label(count), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = Ork.accent)
        Box(Modifier.weight(1f).height(1.dp).background(Ork.accent.copy(alpha = 0.6f)))
    }
}

/**
 * In a list drawn from the bottom up, brings the item at [index] - its place counted from the bottom - to near the
 * top, what came after it below; where all of that fits, the list stays at the bottom. Once, and once more a moment
 * later if something laid out late moved it, unless the reader has scrolled meanwhile: never a running fight with
 * the layout, which draws as flicker.
 */
suspend fun LazyListState.showUnreadFromTop(index: Int) {
    snapshotFlow { layoutInfo.totalItemsCount }.first { it > index }
    place(index)
    val lines = layoutInfo.totalItemsCount
    val at = firstVisibleItemIndex to firstVisibleItemScrollOffset
    delay(SETTLING_MS)
    if (isScrollInProgress || layoutInfo.totalItemsCount != lines) return
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    // Still where it was put, or the reader has moved: left alone.
    if (item != null && abs(targetOf(item.size) - item.offset) <= SLACK_PX) return
    if (at != (firstVisibleItemIndex to firstVisibleItemScrollOffset) && item != null) return
    place(index)
}

private suspend fun LazyListState.place(index: Int) {
    if (layoutInfo.visibleItemsInfo.none { it.index == index }) scrollToItem(index)
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    // Offsets count up from the bottom here: the line goes to near the top, a little room above it.
    val move = targetOf(item.size) - item.offset
    if (abs(move) > SLACK_PX) scrollBy(-move.toFloat())
}

private fun LazyListState.targetOf(size: Int): Int {
    val viewport = layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset
    return (viewport - size - viewport / 24).coerceAtLeast(0)
}

private const val SLACK_PX = 24
private const val SETTLING_MS = 500L
