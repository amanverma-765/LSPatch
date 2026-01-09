package org.lsposed.lspatch.ui.util

import androidx.compose.foundation.lazy.LazyListState

/** Index of the last currently visible item, or null if list is empty. */
val LazyListState.lastVisibleItemIndex
    get() = layoutInfo.visibleItemsInfo.lastOrNull()?.index

/** Total item count in the list, or null if empty. */
val LazyListState.lastItemIndex
    get() = layoutInfo.totalItemsCount.let { if (it == 0) null else it }

/** Whether the list is scrolled to show the last item. */
val LazyListState.isScrolledToEnd
    get() = lastVisibleItemIndex == lastItemIndex
