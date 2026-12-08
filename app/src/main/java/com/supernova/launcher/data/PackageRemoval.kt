package com.supernova.launcher.data

// An uninstalled app's items go. A folder that lost members to it
// gives way as one an app was dragged out of does: one app left
// takes its place, none and it goes. Only a real uninstall comes
// here - an update or an app out of reach for a while never does.
internal object PackageRemoval {
    fun applied(
        current: LauncherModel,
        packageName: String,
        userSerial: Long,
        ownUserSerial: Long
    ): LauncherModel {
        val touchedFolders = LinkedHashSet<String?>()
        val items = current.items.mapNotNull { item ->
            when (item.itemType) {
                ItemType.APP,
                ItemType.SHORTCUT -> {
                    if (item.packageName == packageName && item.userSerial == userSerial) {
                        touchedFolders += item.folderId
                        null
                    } else {
                        item
                    }
                }
                // So only the launcher's own user losing the app takes
                // its widgets: the work copy of an app going leaves the
                // personal widget alone. A stack drops matching members
                // and keeps the cell when anything else remains.
                ItemType.WIDGET -> {
                    if (userSerial != ownUserSerial) item
                    else trimWidgetStack(item, packageName)
                }
                ItemType.FOLDER -> item
            }
        }
        if (items == current.items) return current

        var next = current.copy(
            items = items,
            // Overrides for the removed app would otherwise accrete forever.
            appOverrides = current.appOverrides.filterKeys {
                !it.startsWith("$userSerial/$packageName/")
            }
        )
        touchedFolders.forEach { next = LauncherRepository.withSparseFolderDissolved(next, it) }
        // Any other folder found empty goes too, as it always has.
        val emptyFolderIds = next.items.filter { folder ->
            folder.itemType == ItemType.FOLDER && next.items.none { it.folderId == folder.id }
        }.mapTo(HashSet()) { it.id }
        return next.copy(items = next.items.filterNot { it.id in emptyFolderIds })
    }

    // Drops every stack member (and the primary) belonging to the package.
    // Null means the cell is empty and should leave the model.
    private fun trimWidgetStack(item: LauncherItem, packageName: String): LauncherItem? {
        fun matches(provider: String?) =
            provider?.substringBefore('/') == packageName

        var order = WidgetStacks.order(item)
        if (order.isEmpty()) {
            return if (matches(item.widgetProvider)) null else item
        }
        var front = item.widgetStackFront
        var index = 0
        while (index < order.size) {
            if (!matches(order[index].provider)) {
                index++
                continue
            }
            front = WidgetStacks.frontAfterRemove(order, index, front)
            order = WidgetStacks.remove(order, index)
        }
        if (order.isEmpty()) return null
        if (order == WidgetStacks.order(item) && front == item.widgetStackFront) return item
        return WidgetStacks.withOrder(item, order, front)
    }
}
