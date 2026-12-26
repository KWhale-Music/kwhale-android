package org.dueattendant149.kwhale.ui.components

import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable

/**
 * Produces mathematically unique LazyList keys even when the server or search
 * history returns duplicate IDs or repeated strings.
 *
 * The first occurrence keeps its exact raw key so Compose animations/state stay
 * attached to it; any subsequent duplicate gets a deterministic `#n` suffix.
 */
fun <T> stableUniqueKeys(items: List<T>, rawKey: (T) -> Any): List<Any> {
    if (items.isEmpty()) return emptyList()
    val used = HashSet<Any>(items.size * 2)
    val nextSuffix = HashMap<Any, Int>(items.size)
    return items.map { item ->
        val base = rawKey(item)
        if (used.add(base)) {
            base
        } else {
            var n = nextSuffix[base] ?: 1
            var candidate: Any = "$base#$n"
            while (!used.add(candidate)) {
                n += 1
                candidate = "$base#$n"
            }
            nextSuffix[base] = n + 1
            candidate
        }
    }
}

fun <T> stableUniqueKeysIndexed(items: List<T>, rawKey: (index: Int, item: T) -> Any): List<Any> {
    if (items.isEmpty()) return emptyList()
    val used = HashSet<Any>(items.size * 2)
    val nextSuffix = HashMap<Any, Int>(items.size)
    return List(items.size) { index ->
        val base = rawKey(index, items[index])
        if (used.add(base)) {
            base
        } else {
            var n = nextSuffix[base] ?: 1
            var candidate: Any = "$base#$n"
            while (!used.add(candidate)) {
                n += 1
                candidate = "$base#$n"
            }
            nextSuffix[base] = n + 1
            candidate
        }
    }
}

inline fun <T> LazyListScope.itemsUnique(
    items: List<T>,
    noinline key: (item: T) -> Any,
    crossinline contentType: (item: T) -> Any? = { null },
    crossinline itemContent: @Composable LazyItemScope.(item: T) -> Unit,
) {
    val uniqueKeys = stableUniqueKeys(items, key)
    itemsIndexed(
        items = items,
        key = { index, _ -> uniqueKeys[index] },
        contentType = { _, item -> contentType(item) },
    ) { _, item ->
        itemContent(item)
    }
}

inline fun <T> LazyListScope.itemsIndexedUnique(
    items: List<T>,
    noinline key: (index: Int, item: T) -> Any,
    crossinline contentType: (index: Int, item: T) -> Any? = { _, _ -> null },
    crossinline itemContent: @Composable LazyItemScope.(index: Int, item: T) -> Unit,
) {
    val uniqueKeys = stableUniqueKeysIndexed(items, key)
    itemsIndexed(
        items = items,
        key = { index, _ -> uniqueKeys[index] },
        contentType = { index, item -> contentType(index, item) },
    ) { index, item ->
        itemContent(index, item)
    }
}
