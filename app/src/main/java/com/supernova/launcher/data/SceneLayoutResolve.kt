@file:Suppress("LongParameterList", "LongMethod", "CyclomaticComplexMethod", "NestedBlockDepth")

package com.supernova.launcher.data

// Makes a three-way-merged scene layout valid again: orphaned folder members
// are rescued out of folders that no longer exist, sparse folders dissolve,
// workspace items stay on existing pages and no two workspace items occupy
// the same cells. Items the user added or changed while the scene was active
// keep their positions ahead of items restored from the baseline.
internal object SceneLayoutResolve {
    private const val EPSILON = 0.08f

    fun resolve(
        model: LauncherModel,
        baseline: LauncherModel,
        applied: LauncherModel,
        current: LauncherModel,
        cols: Int,
        rows: Int,
        dockSlots: Int = 5,
        maxPages: Int = LauncherRepository.MAX_PAGES
    ): LauncherModel {
        val safeCols = cols.coerceAtLeast(1)
        val safeRows = rows.coerceAtLeast(1)
        val rescued = rescueMissingFolders(model, listOf(model, applied, current, baseline))
        val dissolved = LauncherRepository.withAllSparseFoldersDissolved(rescued)
        val currentMap = current.items.associateBy { it.id }
        val appliedMap = applied.items.associateBy { it.id }
        val ranked = resolveDockRanks(
            dissolved.items, currentMap, appliedMap, dockSlots.coerceAtLeast(1)
        )
        val items = resolveFolderRanks(ranked, currentMap, appliedMap).toMutableList()
        val workspace = items.withIndex()
            .filter { it.value.container == ContainerType.WORKSPACE }
            .sortedWith(compareBy({ priority(it.value, currentMap, appliedMap) }, { it.index }))
        val highestPage = workspace.maxOfOrNull { it.value.page.coerceAtLeast(0) } ?: 0
        var pageCount = maxOf(dissolved.pageCount, highestPage + 1).coerceIn(1, maxPages)
        val placed = HashMap<String, LauncherItem>()
        val occupied = HashMap<Int, MutableList<WorkspaceGeometry.CellRect>>()

        for ((_, original) in workspace) {
            var item = original
            var page = item.page
            if (page !in 0 until pageCount) {
                page = page.coerceIn(0, pageCount - 1)
                item = item.copy(page = page)
            }
            val rect = WorkspaceGeometry.itemRect(item, safeCols, safeRows)
            val taken = occupied[page].orEmpty()
            if (inBounds(rect, safeCols, safeRows) && taken.none { overlaps(it, rect) }) {
                placed[item.id] = item
                occupied.getOrPut(page) { mutableListOf() }.add(rect)
                continue
            }
            val (spanX, spanY) = spansOf(item, rect, safeCols, safeRows)
            val nearX = (rect.left + rect.right) / 2f
            val nearY = (rect.top + rect.bottom) / 2f
            var targetPage = -1
            var targetCell: Pair<Int, Int>? = null
            val pages = listOf(page) + (0 until pageCount).filter { it != page }
            for (candidate in pages) {
                val cell = nearestFree(
                    occupied[candidate].orEmpty(), nearX, nearY, spanX, spanY, safeCols, safeRows
                )
                if (cell != null) {
                    targetPage = candidate
                    targetCell = cell
                    break
                }
            }
            if (targetPage < 0 && pageCount < maxPages) {
                targetPage = pageCount
                targetCell = 0 to 0
                pageCount++
            }
            if (targetPage >= 0 && targetCell != null) {
                val moved = placedOn(
                    item, targetPage, targetCell.first, targetCell.second,
                    spanX, spanY, safeCols, safeRows
                )
                placed[item.id] = moved
                occupied.getOrPut(targetPage) { mutableListOf() }
                    .add(WorkspaceGeometry.itemRect(moved, safeCols, safeRows))
            } else {
                // Every page up to the cap is full; keep it on a valid page.
                placed[item.id] = item.copy(page = page.coerceIn(0, pageCount - 1))
            }
        }

        val finalItems = items.map { placed[it.id] ?: it }
        val hidden = dissolved.swipeHiddenPages.filter { it in 0 until pageCount }.distinct().sorted()
        return dissolved.copy(
            items = finalItems,
            pageCount = pageCount,
            defaultPage = dissolved.defaultPage.coerceIn(0, pageCount - 1),
            swipeHiddenPages = hidden
        )
    }

    // Dock slots are ranks. Keep the user's item in its slot and move a
    // restored baseline item to a free slot (or the home screen when the
    // dock is full).
    private fun resolveDockRanks(
        items: List<LauncherItem>,
        current: Map<String, LauncherItem>,
        applied: Map<String, LauncherItem>,
        dockSlots: Int
    ): List<LauncherItem> {
        val dock = items.withIndex().filter { it.value.container == ContainerType.DOCK }
        if (dock.size < 2) return items
        val result = items.toMutableList()
        val used = HashSet<Int>()
        val ordered = dock.sortedWith(
            compareBy({ priority(it.value, current, applied) }, { it.index })
        )
        for ((index, original) in ordered) {
            val item = if (original.rank >= 0 && used.add(original.rank)) {
                original
            } else {
                val free = (0 until dockSlots).firstOrNull { it !in used }
                if (free != null) {
                    used.add(free)
                    original.copy(rank = free)
                } else {
                    original.copy(
                        container = ContainerType.WORKSPACE,
                        page = 0,
                        cellX = 0,
                        cellY = 0,
                        workspaceX = null,
                        workspaceY = null,
                        rank = 0,
                        folderId = null
                    )
                }
            }
            result[index] = item
        }
        return result
    }

    // Folder members are ordered by rank within their folder. User edits keep
    // their ranks; a restored member that collides moves after the last one.
    private fun resolveFolderRanks(
        items: List<LauncherItem>,
        current: Map<String, LauncherItem>,
        applied: Map<String, LauncherItem>
    ): List<LauncherItem> {
        val result = items.toMutableList()
        val folders = items.withIndex()
            .filter { it.value.container == ContainerType.FOLDER && !it.value.folderId.isNullOrBlank() }
            .groupBy { it.value.folderId }
        for (entries in folders.values) {
            if (entries.size < 2) continue
            val used = HashSet<Int>()
            var nextRank = entries.maxOf { it.value.rank } + 1
            val ordered = entries.sortedWith(
                compareBy({ priority(it.value, current, applied) }, { it.index })
            )
            for ((index, original) in ordered) {
                val item = if (original.rank >= 0 && used.add(original.rank)) {
                    original
                } else {
                    while (nextRank in used) nextRank++
                    used.add(nextRank)
                    original.copy(rank = nextRank++)
                }
                result[index] = item
            }
        }
        return result
    }

    private fun rescueMissingFolders(
        model: LauncherModel,
        lookupModels: List<LauncherModel>
    ): LauncherModel {
        val folderItems = model.items.filter { it.itemType == ItemType.FOLDER }
        val folderIds = folderItems.mapTo(HashSet()) { it.id }
        val knownFolders = HashMap<String, LauncherItem>()
        lookupModels.forEach { candidate ->
            candidate.items.forEach { item ->
                if (item.itemType == ItemType.FOLDER && item.id !in knownFolders) {
                    knownFolders[item.id] = item
                }
            }
        }
        return model.copy(
            items = model.items.map { item ->
                if (item.container != ContainerType.FOLDER) return@map item
                val folderId = item.folderId
                if (!folderId.isNullOrBlank() && folderId in folderIds) return@map item
                val source = folderId?.let(knownFolders::get)
                val parentId = source?.folderId?.takeIf { it in folderIds }
                if (parentId != null) {
                    item.copy(
                        container = ContainerType.FOLDER,
                        folderId = parentId,
                        page = source.page,
                        cellX = source.cellX,
                        cellY = source.cellY,
                        workspaceX = null,
                        workspaceY = null
                    )
                } else {
                    item.copy(
                        container = ContainerType.WORKSPACE,
                        folderId = null,
                        page = (source?.page ?: item.page).coerceAtLeast(0),
                        cellX = (source?.cellX ?: item.cellX).coerceAtLeast(0),
                        cellY = (source?.cellY ?: item.cellY).coerceAtLeast(0),
                        workspaceX = source?.workspaceX,
                        workspaceY = source?.workspaceY,
                        rank = 0
                    )
                }
            }
        )
    }

    private fun priority(
        item: LauncherItem,
        current: Map<String, LauncherItem>,
        applied: Map<String, LauncherItem>
    ): Int {
        val currentItem = current[item.id] ?: return 2
        return if (currentItem != applied[item.id]) 0 else 1
    }

    private fun spansOf(
        item: LauncherItem,
        rect: WorkspaceGeometry.CellRect,
        cols: Int,
        rows: Int
    ): Pair<Int, Int> {
        val raw = if (item.itemType == ItemType.WIDGET) {
            WorkspaceGeometry.wholeSpans(rect)
        } else {
            item.spanX.coerceAtLeast(1) to item.spanY.coerceAtLeast(1)
        }
        return raw.first.coerceIn(1, cols) to raw.second.coerceIn(1, rows)
    }

    private fun nearestFree(
        placed: List<WorkspaceGeometry.CellRect>,
        nearX: Float,
        nearY: Float,
        spanX: Int,
        spanY: Int,
        cols: Int,
        rows: Int
    ): Pair<Int, Int>? {
        var best: Pair<Int, Int>? = null
        var bestDistance = Float.MAX_VALUE
        for (row in 0..(rows - spanY)) {
            for (col in 0..(cols - spanX)) {
                val rect = WorkspaceGeometry.cellRect(col, row, spanX, spanY)
                if (placed.any { overlaps(it, rect) }) continue
                val dx = (col + spanX / 2f) - nearX
                val dy = (row + spanY / 2f) - nearY
                val distance = dx * dx + dy * dy
                if (distance < bestDistance) {
                    bestDistance = distance
                    best = col to row
                }
            }
        }
        return best
    }

    private fun placedOn(
        item: LauncherItem,
        page: Int,
        cellX: Int,
        cellY: Int,
        spanX: Int,
        spanY: Int,
        cols: Int,
        rows: Int
    ): LauncherItem {
        val rect = WorkspaceGeometry.cellRect(cellX, cellY, spanX, spanY)
        if (item.itemType == ItemType.WIDGET) {
            return WorkspaceGeometry.widgetOn(item.copy(page = page, halfCells = false), rect)
        }
        val centered = if (item.workspaceX != null && item.workspaceY != null) {
            WorkspaceGeometry.cellCenteredPosition(cellX, cellY, cols, rows, spanX to spanY)
        } else {
            null
        }
        return item.copy(
            page = page,
            cellX = cellX,
            cellY = cellY,
            workspaceX = centered?.first ?: item.workspaceX,
            workspaceY = centered?.second ?: item.workspaceY
        )
    }

    private fun inBounds(rect: WorkspaceGeometry.CellRect, cols: Int, rows: Int): Boolean =
        rect.left > -EPSILON && rect.top > -EPSILON &&
            rect.right < cols + EPSILON && rect.bottom < rows + EPSILON

    private fun overlaps(a: WorkspaceGeometry.CellRect, b: WorkspaceGeometry.CellRect): Boolean =
        a.left + EPSILON < b.right - EPSILON &&
            b.left + EPSILON < a.right - EPSILON &&
            a.top + EPSILON < b.bottom - EPSILON &&
            b.top + EPSILON < a.bottom - EPSILON
}
