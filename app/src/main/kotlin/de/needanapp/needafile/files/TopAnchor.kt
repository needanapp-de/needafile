package de.needanapp.needafile.files

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * The first item of a list of files, there before any file is. A lazy list keeps the item at its top in place when others
 * are added before it: without this one, a folder that opens with nothing but its loading animation would end up
 * scrolled down to that, and one whose first file changes would follow the file that was first.
 */
internal fun LazyListScope.topAnchor() = item(key = TOP_ANCHOR) { Spacer(Modifier.height(1.dp)) }

internal fun LazyGridScope.topAnchor() = item(key = TOP_ANCHOR, span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(1.dp)) }

private const val TOP_ANCHOR = "top"
