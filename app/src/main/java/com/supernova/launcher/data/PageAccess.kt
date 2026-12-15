package com.supernova.launcher.data

// Swipe / indicator only walk visible pages; !p and the Pages sheet can
// still open a swipe-hidden page by its real 0-based index.
object PageAccess {

    fun hiddenSet(model: LauncherModel): Set<Int> =
        model.swipeHiddenPages.filter { it in 0 until model.pageCount }.toSet()

    fun visiblePages(model: LauncherModel): List<Int> {
        val hidden = hiddenSet(model)
        return (0 until model.pageCount.coerceAtLeast(1)).filter { it !in hidden }
    }

    fun isHidden(model: LauncherModel, page: Int): Boolean = page in hiddenSet(model)

    // Visible rank for the indicator (0-based among swipeable pages), or -1.
    fun visibleIndex(model: LauncherModel, page: Int): Int =
        visiblePages(model).indexOf(page)

    fun pageForVisibleIndex(model: LauncherModel, visibleIndex: Int): Int {
        val visible = visiblePages(model)
        if (visible.isEmpty()) return 0
        return visible[visibleIndex.coerceIn(0, visible.lastIndex)]
    }

    fun nearestVisible(model: LauncherModel, page: Int, preferForward: Boolean = true): Int {
        val visible = visiblePages(model)
        if (visible.isEmpty()) return page.coerceIn(0, (model.pageCount - 1).coerceAtLeast(0))
        if (page in visible) return page
        if (preferForward) {
            visible.firstOrNull { it > page }?.let { return it }
            return visible.last()
        }
        visible.lastOrNull { it < page }?.let { return it }
        return visible.first()
    }

    // Home button: the configured default, even when swipe-hidden.
    fun homePage(model: LauncherModel): Int =
        model.defaultPage.coerceIn(0, (model.pageCount - 1).coerceAtLeast(0))

    fun remapAfterRemove(hidden: List<Int>, removed: Int): List<Int> =
        hidden.mapNotNull { page ->
            when {
                page == removed -> null
                page > removed -> page - 1
                else -> page
            }
        }.distinct().sorted()

    fun remapAfterMove(hidden: List<Int>, from: Int, to: Int): List<Int> {
        fun remap(page: Int): Int = when {
            page == from -> to
            from < to && page in (from + 1)..to -> page - 1
            to < from && page in to until from -> page + 1
            else -> page
        }
        return hidden.map(::remap).distinct().sorted()
    }

    fun remapAfterInsertFirst(hidden: List<Int>): List<Int> =
        hidden.map { it + 1 }.distinct().sorted()

    fun withHidden(model: LauncherModel, page: Int, hidden: Boolean): LauncherModel {
        if (page !in 0 until model.pageCount) return model
        val set = hiddenSet(model).toMutableSet()
        if (hidden) set.add(page) else set.remove(page)
        // Never hide every page.
        if (hidden && set.size >= model.pageCount) set.remove(page)
        return model.copy(swipeHiddenPages = set.sorted())
    }
}
