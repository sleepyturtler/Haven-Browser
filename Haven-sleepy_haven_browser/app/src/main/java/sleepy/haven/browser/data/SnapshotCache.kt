package sleepy.haven.browser.data

import android.content.Context
import sleepy.haven.browser.sync.SpacesSyncEdits
import sleepy.haven.browser.sync.ZenSpaces
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import org.json.JSONObject
import java.io.File

/** Cross-cutting events (ports of the Swift Notification.Name usages). */
object AppEvents {
    private val _signedOut = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val signedOut: SharedFlow<Unit> = _signedOut

    private val _snapshotStale = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val snapshotStale: SharedFlow<Unit> = _snapshotStale

    /**
     * The server definitively rejected the stored Mozilla account session.
     * [sleepy.haven.browser.ui.AppViewModel] signs out and lands on the
     * sign-in screen with an explanation.
     */
    private val _sessionExpired = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val sessionExpired: SharedFlow<Unit> = _sessionExpired

    fun emitSignedOut() {
        _signedOut.tryEmit(Unit)
    }

    fun emitSnapshotStale() {
        _snapshotStale.tryEmit(Unit)
    }

    fun emitSessionExpired() {
        _sessionExpired.tryEmit(Unit)
    }
}

/**
 * Application-wide context handle so service-layer code without UI access
 * can reach files/prefs (single-process app, mirrors the Swift singletons).
 */
object AppContextHolder {
    @Volatile
    lateinit var appContext: Context
        internal set

    /** True once [initialize] ran; unit tests without an Android Context stay memory-only. */
    internal val isInitialized: Boolean
        get() = ::appContext.isInitialized

    internal fun initialize(context: Context) {
        appContext = context.applicationContext
    }
}

/**
 * Port of `Shared/SpacesSyncService.swift` cache layer: one JSON file in the
 * app's private directory, plus `lastSpaceId` in plain prefs (not a secret).
 */
object SnapshotCache {
    const val PREFS_NAME = "zen_prefs"
    private const val CACHE_FILE = "spaces-cache.json"
    private const val KEY_LAST_SPACE = "lastSpaceId"

    private val contextOrNull: Context?
        get() = if (AppContextHolder.isInitialized) AppContextHolder.appContext else null

    /** Live cached snapshot for service-layer fallbacks and instant UI. */
    @Volatile
    private var memorySnapshot: ZenSpaces.ZenSnapshot? = null

    val cachedSnapshotShared: ZenSpaces.ZenSnapshot?
        get() = synchronized(this) {
            // Without an initialized context (pure-JVM tests) stay memory-only.
            memorySnapshot ?: contextOrNull?.let { cachedSnapshot(it) }?.also { memorySnapshot = it }
        }

    fun invalidateMemory() {
        synchronized(this) { memorySnapshot = null }
    }

    fun cache(snapshot: ZenSpaces.ZenSnapshot) {
        val context = contextOrNull
        if (context != null) {
            cache(context, snapshot)
        } else {
            synchronized(this) { memorySnapshot = snapshot }
        }
    }

    fun cache(context: Context, snapshot: ZenSpaces.ZenSnapshot) {
        runCatching {
            File(context.filesDir, CACHE_FILE).writeText(
                ZenSpaces.encodeSnapshot(snapshot).toString(),
                Charsets.UTF_8,
            )
        }
        synchronized(this) { memorySnapshot = snapshot }
    }

    fun cachedSnapshot(context: Context): ZenSpaces.ZenSnapshot? {
        val file = File(context.filesDir, CACHE_FILE)
        if (!file.exists()) return null
        return runCatching {
            ZenSpaces.decodeSnapshot(JSONObject(file.readText(Charsets.UTF_8)))
        }.getOrNull()
    }

    /** Removes cached preview data so tab titles/URLs never outlive sign-in. */
    fun deleteCachedSnapshot(context: Context? = contextOrNull) {
        if (context != null) {
            runCatching { File(context.filesDir, CACHE_FILE).delete() }
            lastSpacePrefs(context).edit().remove(KEY_LAST_SPACE).apply()
        }
        synchronized(this) { memorySnapshot = null }
    }

    /**
     * Inserts a pinned tab at the space root, or inside the folder with the
     * given id (any nesting depth); a normal tab always lands in the space's
     * normal (`tabs`) bucket and ignores [folderId]. Falls back to the root
     * when the folder does not exist. Mirrors the Swift
     * `SpacesSyncEdits.inserting`.
     */
    fun insertCachedTab(
        spaceId: String,
        tab: ZenSpaces.ZenTab,
        folderId: String?,
        fetchedAtMillis: Long,
        kind: SaveKind = SaveKind.PINNED,
    ) {
        val current = cachedSnapshotShared ?: return
        cache(
            SpacesSyncCacheOps.insertTab(current, spaceId, tab, folderId, fetchedAtMillis, kind),
        )
    }

    fun removeCachedTab(tabId: String, fetchedAtMillis: Long) {
        val current = cachedSnapshotShared ?: return
        cache(SpacesSyncCacheOps.removeTab(current, tabId, fetchedAtMillis))
    }

    fun renameCachedTab(tabId: String, staticLabel: String?, fetchedAtMillis: Long) {
        val current = cachedSnapshotShared ?: return
        cache(SpacesSyncCacheOps.renameTab(current, tabId, staticLabel, fetchedAtMillis))
    }

    fun moveCachedTab(tabId: String, folderId: String?, spaceId: String, fetchedAtMillis: Long) {
        val current = cachedSnapshotShared ?: return
        cache(SpacesSyncCacheOps.moveTab(current, tabId, folderId, spaceId, fetchedAtMillis))
    }

    fun pinCachedTab(tabId: String, spaceId: String, fetchedAtMillis: Long) {
        val current = cachedSnapshotShared ?: return
        cache(SpacesSyncCacheOps.pinTab(current, tabId, spaceId, fetchedAtMillis))
    }

    fun makeCachedEssential(tabId: String, spaceId: String, fetchedAtMillis: Long) {
        val current = cachedSnapshotShared ?: return
        cache(SpacesSyncCacheOps.makeEssential(current, tabId, spaceId, fetchedAtMillis))
    }

    fun reorderCachedEssential(tabId: String, section: List<String>, targetIndex: Int, fetchedAtMillis: Long) {
        val current = cachedSnapshotShared ?: return
        cache(SpacesSyncCacheOps.reorderEssential(current, tabId, section, targetIndex, fetchedAtMillis))
    }

    fun moveCachedNode(move: NodeMove, fetchedAtMillis: Long) {
        val current = cachedSnapshotShared ?: return
        cache(SpacesSyncCacheOps.moveNode(current, move, fetchedAtMillis))
    }

    fun reorderCachedTab(
        tabId: String,
        section: List<String>,
        targetIndex: Int,
        spaceId: String,
        fetchedAtMillis: Long,
    ) {
        val current = cachedSnapshotShared ?: return
        cache(SpacesSyncCacheOps.reorderTab(current, spaceId, tabId, section, targetIndex, fetchedAtMillis))
    }

    fun createCachedFolder(
        spaceId: String,
        folder: ZenSpaces.ZenFolder,
        tabId: String,
        fetchedAtMillis: Long,
    ) {
        val current = cachedSnapshotShared ?: return
        cache(SpacesSyncCacheOps.createFolder(current, spaceId, folder, tabId, fetchedAtMillis))
    }

    fun renameCachedFolder(folderId: String, name: String, fetchedAtMillis: Long) {
        val current = cachedSnapshotShared ?: return
        cache(SpacesSyncCacheOps.renameFolder(current, folderId, name, fetchedAtMillis))
    }

    fun unpackCachedFolder(folderId: String, fetchedAtMillis: Long) {
        val current = cachedSnapshotShared ?: return
        cache(SpacesSyncCacheOps.unpackFolder(current, folderId, fetchedAtMillis))
    }

    fun deleteCachedFolder(folderId: String, fetchedAtMillis: Long) {
        val current = cachedSnapshotShared ?: return
        cache(SpacesSyncCacheOps.deleteFolder(current, folderId, fetchedAtMillis))
    }

    fun expandCachedSplit(splitId: String, fetchedAtMillis: Long) {
        val current = cachedSnapshotShared ?: return
        cache(SpacesSyncCacheOps.expandSplit(current, splitId, fetchedAtMillis))
    }

    fun lastSpaceId(context: Context): String? =
        lastSpacePrefs(context).getString(KEY_LAST_SPACE, null)

    fun setLastSpaceId(context: Context, id: String?) {
        lastSpacePrefs(context).edit().putString(KEY_LAST_SPACE, id).apply()
    }

    fun lastSpacePrefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}

internal object SpacesSyncCacheOps {
    fun appendTab(
        snapshot: ZenSpaces.ZenSnapshot,
        spaceId: String,
        tab: ZenSpaces.ZenTab,
        fetchedAtMillis: Long,
    ): ZenSpaces.ZenSnapshot = insertTab(snapshot, spaceId, tab, folderId = null, fetchedAtMillis)

    fun insertTab(
        snapshot: ZenSpaces.ZenSnapshot,
        spaceId: String,
        tab: ZenSpaces.ZenTab,
        folderId: String?,
        fetchedAtMillis: Long,
        kind: SaveKind = SaveKind.PINNED,
    ): ZenSpaces.ZenSnapshot = snapshot.copy(
        spaces = snapshot.spaces.map { space ->
            if (space.id == spaceId) {
                if (kind == SaveKind.NORMAL) {
                    // Normal tabs are never placed in a folder.
                    space.copy(tabs = space.tabs + listOf(ZenSpaces.ZenItem.Tab(tab)))
                } else {
                    space.copy(
                        pinned = insertIntoPinned(space.pinned, tab, folderId),
                    )
                }
            } else {
                space
            }
        },
        fetchedAtMillis = fetchedAtMillis,
    )

    private fun insertIntoPinned(
        pinned: List<ZenSpaces.ZenItem>,
        tab: ZenSpaces.ZenTab,
        folderId: String?,
    ): List<ZenSpaces.ZenItem> {
        if (folderId.isNullOrEmpty()) return pinned + listOf(ZenSpaces.ZenItem.Tab(tab))
        val next = pinned.toMutableList()
        if (insertRecursively(next, tab, folderId)) return next
        return pinned + listOf(ZenSpaces.ZenItem.Tab(tab))
    }

    private fun insertRecursively(
        items: MutableList<ZenSpaces.ZenItem>,
        tab: ZenSpaces.ZenTab,
        folderId: String,
    ): Boolean {
        for (index in items.indices) {
            val folder = (items[index] as? ZenSpaces.ZenItem.Folder)?.folder ?: continue
            if (folder.id == folderId) {
                items[index] = ZenSpaces.ZenItem.Folder(folder.copy(tabs = folder.tabs + listOf(tab)))
                return true
            }
            val subs = (folder.subfolders ?: emptyList()).toMutableList()
            if (insertRecursivelyIntoFolders(subs, tab, folderId)) {
                items[index] = ZenSpaces.ZenItem.Folder(folder.copy(subfolders = subs))
                return true
            }
        }
        return false
    }

    private fun insertRecursivelyIntoFolders(
        folders: MutableList<ZenSpaces.ZenFolder>,
        tab: ZenSpaces.ZenTab,
        folderId: String,
    ): Boolean {
        for (index in folders.indices) {
            if (folders[index].id == folderId) {
                folders[index] = folders[index].copy(tabs = folders[index].tabs + listOf(tab))
                return true
            }
            val subs = (folders[index].subfolders ?: emptyList()).toMutableList()
            if (insertRecursivelyIntoFolders(subs, tab, folderId)) {
                folders[index] = folders[index].copy(subfolders = subs)
                return true
            }
        }
        return false
    }

    fun renameTab(
        snapshot: ZenSpaces.ZenSnapshot,
        tabId: String,
        staticLabel: String?,
        fetchedAtMillis: Long,
    ): ZenSpaces.ZenSnapshot = snapshot.copy(
        spaces = snapshot.spaces.map { space ->
            space.copy(
                pinned = renameInItems(space.pinned, tabId, staticLabel),
                tabs = renameInItems(space.tabs, tabId, staticLabel),
            )
        },
        essentials = snapshot.essentials.mapValues { (_, tabs) ->
            tabs.map { renameOne(it, tabId, staticLabel) }
        },
        fetchedAtMillis = fetchedAtMillis,
    )

    private fun renameInItems(
        items: List<ZenSpaces.ZenItem>,
        tabId: String,
        staticLabel: String?,
    ): List<ZenSpaces.ZenItem> = items.map { item ->
        when (item) {
            is ZenSpaces.ZenItem.Tab ->
                ZenSpaces.ZenItem.Tab(renameOne(item.tab, tabId, staticLabel))
            is ZenSpaces.ZenItem.Folder ->
                ZenSpaces.ZenItem.Folder(renameInFolder(item.folder, tabId, staticLabel))
            is ZenSpaces.ZenItem.Split ->
                ZenSpaces.ZenItem.Split(
                    item.split.copy(tabs = item.split.tabs.map { renameOne(it, tabId, staticLabel) }),
                )
        }
    }

    private fun renameInFolder(
        folder: ZenSpaces.ZenFolder,
        tabId: String,
        staticLabel: String?,
    ): ZenSpaces.ZenFolder = folder.copy(
        tabs = folder.tabs.map { renameOne(it, tabId, staticLabel) },
        subfolders = folder.subfolders?.map { renameInFolder(it, tabId, staticLabel) },
    )

    private fun renameOne(tab: ZenSpaces.ZenTab, tabId: String, staticLabel: String?): ZenSpaces.ZenTab =
        if (tab.id == tabId) tab.copy(staticLabel = staticLabel) else tab

    /**
     * Local cache after moving a pinned tab into a folder of the same space,
     * or back to the space root when [folderId] is null. Normal tabs (the
     * `tabs` bucket) stay put. The current place is left unchanged.
     */
    fun moveTab(
        snapshot: ZenSpaces.ZenSnapshot,
        tabId: String,
        folderId: String?,
        spaceId: String,
        fetchedAtMillis: Long,
    ): ZenSpaces.ZenSnapshot {
        val target = folderId?.takeIf { it.isNotEmpty() }
        var changed = false
        val spaces = snapshot.spaces.map { space ->
            if (space.id != spaceId) return@map space
            when (val place = pinnedPlace(tabId, space.pinned)) {
                PinnedPlace.Missing -> space
                PinnedPlace.Root -> if (target == null) space else relocate(space, tabId, target).also { changed = true }
                is PinnedPlace.Folder ->
                    if (place.id == target) space else relocate(space, tabId, target).also { changed = true }
            }
        }
        if (!changed) return snapshot
        return snapshot.copy(spaces = spaces, fetchedAtMillis = fetchedAtMillis)
    }

    private sealed class PinnedPlace {
        data object Missing : PinnedPlace()
        data object Root : PinnedPlace()
        data class Folder(val id: String) : PinnedPlace()
    }

    private fun pinnedPlace(tabId: String, items: List<ZenSpaces.ZenItem>): PinnedPlace {
        for (item in items) {
            when (item) {
                is ZenSpaces.ZenItem.Tab -> if (item.tab.id == tabId) return PinnedPlace.Root
                is ZenSpaces.ZenItem.Folder -> pinnedPlace(tabId, item.folder)?.let { return it }
                is ZenSpaces.ZenItem.Split -> Unit
            }
        }
        return PinnedPlace.Missing
    }

    private fun pinnedPlace(tabId: String, folder: ZenSpaces.ZenFolder): PinnedPlace? {
        if (folder.tabs.any { it.id == tabId }) return PinnedPlace.Folder(folder.id)
        for (nested in folder.subfolders.orEmpty()) {
            pinnedPlace(tabId, nested)?.let { return it }
        }
        return null
    }

    private fun relocate(
        space: ZenSpaces.ZenSpace,
        tabId: String,
        folderId: String?,
    ): ZenSpaces.ZenSpace {
        val pinned = space.pinned.toMutableList()
        val tab = extractPinnedTab(pinned, tabId) ?: return space
        if (folderId != null && insertRecursively(pinned, tab, folderId)) {
            return space.copy(pinned = pinned)
        }
        pinned.add(ZenSpaces.ZenItem.Tab(tab))
        return space.copy(pinned = pinned)
    }

    private fun extractPinnedTab(items: MutableList<ZenSpaces.ZenItem>, tabId: String): ZenSpaces.ZenTab? {
        for (index in items.indices) {
            when (val item = items[index]) {
                is ZenSpaces.ZenItem.Tab -> if (item.tab.id == tabId) {
                    items.removeAt(index)
                    return item.tab
                }
                is ZenSpaces.ZenItem.Folder -> {
                    val extracted = extractFromFolder(item.folder, tabId) ?: continue
                    items[index] = ZenSpaces.ZenItem.Folder(extracted.folder)
                    return extracted.tab
                }
                is ZenSpaces.ZenItem.Split -> Unit
            }
        }
        return null
    }

    private class Extracted(val folder: ZenSpaces.ZenFolder, val tab: ZenSpaces.ZenTab)

    private fun extractFromFolder(folder: ZenSpaces.ZenFolder, tabId: String): Extracted? {
        val direct = folder.tabs.indexOfFirst { it.id == tabId }
        if (direct >= 0) {
            val tabs = folder.tabs.toMutableList()
            val tab = tabs.removeAt(direct)
            return Extracted(folder.copy(tabs = tabs), tab)
        }
        val subs = folder.subfolders?.toMutableList() ?: return null
        for (index in subs.indices) {
            val extracted = extractFromFolder(subs[index], tabId) ?: continue
            subs[index] = extracted.folder
            return Extracted(folder.copy(subfolders = subs), extracted.tab)
        }
        return null
    }

    /**
     * Local cache after pinning a normal tab: the row leaves the normal
     * (`tabs`) bucket and reappears at the space root of the pinned section,
     * keeping every displayed field. A tab that is not in the normal bucket
     * leaves the snapshot untouched.
     */
    fun pinTab(
        snapshot: ZenSpaces.ZenSnapshot,
        tabId: String,
        spaceId: String,
        fetchedAtMillis: Long,
    ): ZenSpaces.ZenSnapshot {
        var changed = false
        val spaces = snapshot.spaces.map { space ->
            if (space.id != spaceId) return@map space
            val tabs = space.tabs.toMutableList()
            val index = tabs.indexOfFirst { it is ZenSpaces.ZenItem.Tab && it.tab.id == tabId }
            if (index < 0) return@map space
            val tab = (tabs.removeAt(index) as ZenSpaces.ZenItem.Tab).tab
            changed = true
            space.copy(
                pinned = space.pinned + ZenSpaces.ZenItem.Tab(tab),
                tabs = tabs,
            )
        }
        if (!changed) return snapshot
        return snapshot.copy(spaces = spaces, fetchedAtMillis = fetchedAtMillis)
    }

    /** An essential leaves the grid and joins the end of a space's pinned tabs. */
    fun pinEssential(
        snapshot: ZenSpaces.ZenSnapshot,
        tabId: String,
        spaceId: String,
        fetchedAtMillis: Long,
    ): ZenSpaces.ZenSnapshot {
        val tab = snapshot.essentials.values.flatten().firstOrNull { it.id == tabId } ?: return snapshot
        if (snapshot.spaces.none { it.id == spaceId }) return snapshot
        return snapshot.copy(
            spaces = snapshot.spaces.map {
                if (it.id != spaceId) it else it.copy(pinned = it.pinned + ZenSpaces.ZenItem.Tab(tab))
            },
            essentials = snapshot.essentials.mapValues { (_, tabs) -> tabs.filter { it.id != tabId } },
            fetchedAtMillis = fetchedAtMillis,
        )
    }

    /** The optimistic form of a drag: takes the node from wherever it is and puts it at [move]. */
    fun moveNode(snapshot: ZenSpaces.ZenSnapshot, move: NodeMove, fetchedAtMillis: Long): ZenSpaces.ZenSnapshot {
        val id = move.id
        var found: ZenSpaces.ZenItem? = snapshot.essentials.values.flatten()
            .firstOrNull { it.id == id }?.let { ZenSpaces.ZenItem.Tab(it) }

        fun strip(folder: ZenSpaces.ZenFolder): ZenSpaces.ZenFolder {
            folder.tabs.firstOrNull { it.id == id }?.let { found = ZenSpaces.ZenItem.Tab(it) }
            folder.subfolders?.firstOrNull { it.id == id }?.let { found = ZenSpaces.ZenItem.Folder(it) }
            return folder.copy(
                tabs = folder.tabs.filter { it.id != id },
                subfolders = folder.subfolders?.filter { it.id != id }?.map { strip(it) },
                order = folder.order.filter { it != id },
            )
        }
        fun stripAll(items: List<ZenSpaces.ZenItem>) = items.mapNotNull { item ->
            when {
                item.id == id -> {
                    found = item
                    null
                }
                item is ZenSpaces.ZenItem.Folder -> ZenSpaces.ZenItem.Folder(strip(item.folder))
                else -> item
            }
        }
        val stripped = snapshot.spaces.map { it.copy(pinned = stripAll(it.pinned), tabs = stripAll(it.tabs)) }
        val node = found ?: return snapshot

        fun place(items: List<ZenSpaces.ZenItem>): List<ZenSpaces.ZenItem> {
            val byId = (items + node).associateBy { it.id }
            val ids = SpacesSyncEdits.union(items.map { it.id }, listOf(id))
            return SpacesSyncEdits.movedTo(ids, move.section, id, move.index).mapNotNull { byId[it] }
        }
        fun fill(folder: ZenSpaces.ZenFolder): ZenSpaces.ZenFolder {
            if (folder.id != move.folderId) return folder.copy(subfolders = folder.subfolders?.map { fill(it) })
            // A split inside a folder shows as its tabs, as a reload would.
            val tabs = when (node) {
                is ZenSpaces.ZenItem.Tab -> listOf(node.tab)
                is ZenSpaces.ZenItem.Split -> node.split.tabs
                is ZenSpaces.ZenItem.Folder -> emptyList()
            }
            val subfolder = (node as? ZenSpaces.ZenItem.Folder)?.folder
            val added = tabs.map { it.id } + listOfNotNull(subfolder?.id)
            val order = SpacesSyncEdits.union(folder.order, move.section.filter { it != id } + added)
                .toMutableList()
            order.removeAll(added)
            val anchor = move.section.filter { it != id }.getOrNull(move.index)
            order.addAll(anchor?.let { order.indexOf(it) }?.takeIf { it >= 0 } ?: order.size, added)
            return folder.copy(
                tabs = folder.tabs + tabs,
                subfolders = subfolder?.let { folder.subfolders.orEmpty() + it } ?: folder.subfolders,
                order = order,
            )
        }
        return snapshot.copy(
            spaces = stripped.map { space ->
                when {
                    space.id != move.spaceId -> space
                    move.folderId != null -> space.copy(
                        pinned = space.pinned.map {
                            if (it is ZenSpaces.ZenItem.Folder) ZenSpaces.ZenItem.Folder(fill(it.folder)) else it
                        },
                    )
                    move.pinned -> space.copy(pinned = place(space.pinned))
                    else -> space.copy(tabs = place(space.tabs))
                }
            },
            essentials = snapshot.essentials.mapValues { (_, tabs) -> tabs.filter { it.id != id } },
            fetchedAtMillis = fetchedAtMillis,
        )
    }

    fun reorderEssential(
        snapshot: ZenSpaces.ZenSnapshot,
        tabId: String,
        section: List<String>,
        targetIndex: Int,
        fetchedAtMillis: Long,
    ): ZenSpaces.ZenSnapshot = snapshot.copy(
        essentials = snapshot.essentials.mapValues { (_, tabs) ->
            val moved = tabs.firstOrNull { it.id == tabId }
            if (moved == null || tabs.map { it.id } != section) tabs
            else tabs.toMutableList().apply {
                remove(moved)
                add(targetIndex.coerceIn(0, size), moved)
            }
        },
        fetchedAtMillis = fetchedAtMillis,
    )

    /** A normal or pinned tab leaves its space and joins the essentials of the space's container. */
    fun makeEssential(
        snapshot: ZenSpaces.ZenSnapshot,
        tabId: String,
        spaceId: String,
        fetchedAtMillis: Long,
    ): ZenSpaces.ZenSnapshot {
        val space = snapshot.spaces.firstOrNull { it.id == spaceId } ?: return snapshot
        val tab = (space.tabs + space.pinned).filterIsInstance<ZenSpaces.ZenItem.Tab>()
            .firstOrNull { it.tab.id == tabId }?.tab ?: return snapshot
        val bucket = space.containerGuid?.takeIf { it.isNotEmpty() } ?: "default"
        val spaces = snapshot.spaces.map {
            if (it.id != spaceId) it
            else it.copy(pinned = it.pinned.filter { i -> i.id != tabId }, tabs = it.tabs.filter { i -> i.id != tabId })
        }
        val essentials = snapshot.essentials + (bucket to (snapshot.essentials[bucket].orEmpty() + tab))
        return snapshot.copy(spaces = spaces, essentials = essentials, fetchedAtMillis = fetchedAtMillis)
    }

    /**
     * Local cache after dragging a top-level tab to [targetIndex] inside
     * [section] (the sibling ids without the moved one): the item leaves its
     * bucket and lands where the drop shows it. Same pure edit as the write.
     */
    fun reorderTab(
        snapshot: ZenSpaces.ZenSnapshot,
        spaceId: String,
        id: String,
        section: List<String>,
        targetIndex: Int,
        fetchedAtMillis: Long,
    ): ZenSpaces.ZenSnapshot {
        if (!section.contains(id)) return snapshot
        val rest = section.filter { it != id }
        fun reorder(items: List<ZenSpaces.ZenItem>): List<ZenSpaces.ZenItem> {
            if (items.none { it.id == id }) return items
            val out = items.toMutableList()
            val item = out.first { it.id == id }
            out.removeAll { it.id == id }
            if (rest.isEmpty()) {
                out.add(item)
                return out
            }
            val anchorId = rest.getOrNull(targetIndex.coerceIn(0, rest.size))
            if (anchorId == null) {
                val at = out.indexOfFirst { it.id == rest.last() }
                out.add(if (at >= 0) at + 1 else out.size, item)
            } else {
                val at = out.indexOfFirst { it.id == anchorId }
                out.add(if (at >= 0) at else out.size, item)
            }
            return out
        }
        var changed = false
        val spaces = snapshot.spaces.map { space ->
            if (space.id != spaceId) return@map space
            val pinned = reorder(space.pinned)
            val tabs = reorder(space.tabs)
            if (pinned === space.pinned && tabs === space.tabs) {
                space
            } else {
                changed = true
                space.copy(pinned = pinned, tabs = tabs)
            }
        }
        if (!changed) return snapshot
        return snapshot.copy(spaces = spaces, fetchedAtMillis = fetchedAtMillis)
    }

    /**
     * Local cache after making a folder at the space root around [tabId]: the
     * tab row becomes the folder row, in the same place.
     */
    fun createFolder(
        snapshot: ZenSpaces.ZenSnapshot,
        spaceId: String,
        folder: ZenSpaces.ZenFolder,
        tabId: String,
        fetchedAtMillis: Long,
    ): ZenSpaces.ZenSnapshot {
        val folderItem = ZenSpaces.ZenItem.Folder(folder.copy(order = listOf(tabId)))
        var changed = false
        val spaces = snapshot.spaces.map { space ->
            if (space.id != spaceId) return@map space
            val pinned = space.pinned.toMutableList()
            val index = pinned.indexOfFirst { it is ZenSpaces.ZenItem.Tab && it.tab.id == tabId }
            if (index >= 0) pinned[index] = folderItem else pinned.add(folderItem)
            changed = true
            space.copy(pinned = pinned)
        }
        if (!changed) return snapshot
        return snapshot.copy(spaces = spaces, fetchedAtMillis = fetchedAtMillis)
    }

    /** Local cache after renaming a folder at any depth. */
    fun renameFolder(
        snapshot: ZenSpaces.ZenSnapshot,
        folderId: String,
        name: String,
        fetchedAtMillis: Long,
    ): ZenSpaces.ZenSnapshot {
        var changed = false
        fun renameOne(folder: ZenSpaces.ZenFolder): ZenSpaces.ZenFolder {
            if (folder.id == folderId) {
                changed = true
                return folder.copy(name = name)
            }
            val subs = folder.subfolders ?: return folder
            var subsChanged = false
            val newSubs = subs.map { sub ->
                val renamed = renameOne(sub)
                if (renamed !== sub) subsChanged = true
                renamed
            }
            return if (subsChanged) folder.copy(subfolders = newSubs) else folder
        }
        fun renameItems(items: List<ZenSpaces.ZenItem>): List<ZenSpaces.ZenItem> = items.map { item ->
            if (item is ZenSpaces.ZenItem.Folder) {
                val renamed = renameOne(item.folder)
                if (renamed !== item.folder) ZenSpaces.ZenItem.Folder(renamed) else item
            } else {
                item
            }
        }
        val spaces = snapshot.spaces.map { space ->
            val pinned = renameItems(space.pinned)
            val tabs = renameItems(space.tabs)
            if (pinned === space.pinned && tabs === space.tabs) space else space.copy(pinned = pinned, tabs = tabs)
        }
        if (!changed) return snapshot
        return snapshot.copy(spaces = spaces, fetchedAtMillis = fetchedAtMillis)
    }

    /** Contents of a folder as side-by-side items, in Zen's `order`. */
    private fun folderContentsItems(folder: ZenSpaces.ZenFolder): List<ZenSpaces.ZenItem> {
        val tabs = folder.tabs.associateBy { it.id }
        val subs = folder.subfolders.orEmpty().associateBy { it.id }
        val out = mutableListOf<ZenSpaces.ZenItem>()
        val seen = hashSetOf<String>()
        for (id in folder.order) {
            if (!seen.add(id)) continue
            tabs[id]?.let { out.add(ZenSpaces.ZenItem.Tab(it)) }
            subs[id]?.let { out.add(ZenSpaces.ZenItem.Folder(it)) }
        }
        folder.subfolders.orEmpty().forEach { if (seen.add(it.id)) out.add(ZenSpaces.ZenItem.Folder(it)) }
        folder.tabs.forEach { if (seen.add(it.id)) out.add(ZenSpaces.ZenItem.Tab(it)) }
        return out
    }

    /** Moves a nested folder's contents into its parent folder, in place. */
    private fun unpackSubfolders(
        parent: ZenSpaces.ZenFolder,
        folderId: String,
        matched: BooleanArray,
    ): ZenSpaces.ZenFolder {
        val subs = parent.subfolders ?: return parent
        var changed = false
        val newTabs = parent.tabs.toMutableList()
        val newSubs = mutableListOf<ZenSpaces.ZenFolder>()
        val order = parent.order.toMutableList()
        for (sub in subs) {
            if (sub.id == folderId) {
                matched[0] = true
                changed = true
                val nestedTabs = sub.tabs.associateBy { it.id }
                val nestedSubs = sub.subfolders.orEmpty().associateBy { it.id }
                val children = if (sub.order.isNotEmpty()) {
                    sub.order
                } else {
                    sub.subfolders.orEmpty().map { it.id } + sub.tabs.map { it.id }
                }
                for (id in children) {
                    nestedTabs[id]?.let { newTabs.add(it) }
                    nestedSubs[id]?.let { newSubs.add(it) }
                }
                sub.tabs.forEach { if (it.id !in children) newTabs.add(it) }
                sub.subfolders.orEmpty().forEach { if (it.id !in children) newSubs.add(it) }
                val at = order.indexOf(sub.id)
                if (at >= 0) {
                    order.removeAt(at)
                    order.addAll(at, children)
                } else {
                    order.addAll(children)
                }
            } else {
                val updated = unpackSubfolders(sub, folderId, matched)
                if (updated !== sub) changed = true
                newSubs.add(updated)
            }
        }
        if (!changed) return parent
        return parent.copy(tabs = newTabs, subfolders = newSubs, order = order)
    }

    /** Local cache after unpacking a folder: its contents take its place at the parent level. */
    fun unpackFolder(
        snapshot: ZenSpaces.ZenSnapshot,
        folderId: String,
        fetchedAtMillis: Long,
    ): ZenSpaces.ZenSnapshot {
        val matched = booleanArrayOf(false)
        fun unpackItems(items: List<ZenSpaces.ZenItem>): List<ZenSpaces.ZenItem> = items.flatMap { item ->
            when (item) {
                is ZenSpaces.ZenItem.Folder -> {
                    val folder = item.folder
                    if (folder.id == folderId) {
                        matched[0] = true
                        folderContentsItems(folder)
                    } else if (folder.subfolders != null) {
                        val updated = unpackSubfolders(folder, folderId, matched)
                        if (updated !== folder) listOf(ZenSpaces.ZenItem.Folder(updated)) else listOf(item)
                    } else {
                        listOf(item)
                    }
                }
                else -> listOf(item)
            }
        }
        val spaces = snapshot.spaces.map { space ->
            val pinned = unpackItems(space.pinned)
            val tabs = unpackItems(space.tabs)
            if (pinned == space.pinned && tabs == space.tabs) space else space.copy(pinned = pinned, tabs = tabs)
        }
        if (!matched[0]) return snapshot
        return snapshot.copy(spaces = spaces, fetchedAtMillis = fetchedAtMillis)
    }

    /** Removes a folder at any depth; null means the folder itself was removed. */
    private fun removeFolderDeep(
        folder: ZenSpaces.ZenFolder,
        folderId: String,
        matched: BooleanArray,
    ): ZenSpaces.ZenFolder? {
        if (folder.id == folderId) {
            matched[0] = true
            return null
        }
        val subs = folder.subfolders ?: return folder
        var changed = false
        val out = mutableListOf<ZenSpaces.ZenFolder>()
        for (sub in subs) {
            val next = removeFolderDeep(sub, folderId, matched)
            if (next == null) {
                changed = true
            } else {
                out.add(next)
                if (next !== sub) changed = true
            }
        }
        if (!changed) return folder
        val tabIds = folder.tabs.map { it.id }.toSet()
        val kept = out.map { it.id }.toSet()
        return folder.copy(
            subfolders = out,
            order = folder.order.filter { it in tabIds || it in kept },
        )
    }

    /** Local cache after deleting a folder and the tabs inside it. */
    fun deleteFolder(
        snapshot: ZenSpaces.ZenSnapshot,
        folderId: String,
        fetchedAtMillis: Long,
    ): ZenSpaces.ZenSnapshot {
        val matched = booleanArrayOf(false)
        fun deleteItems(items: List<ZenSpaces.ZenItem>): List<ZenSpaces.ZenItem> = items.flatMap { item ->
            when (item) {
                is ZenSpaces.ZenItem.Folder -> {
                    val kept = removeFolderDeep(item.folder, folderId, matched)
                    if (kept == null) emptyList() else listOf(ZenSpaces.ZenItem.Folder(kept))
                }
                else -> listOf(item)
            }
        }
        val spaces = snapshot.spaces.map { space ->
            val pinned = deleteItems(space.pinned)
            val tabs = deleteItems(space.tabs)
            if (pinned == space.pinned && tabs == space.tabs) space else space.copy(pinned = pinned, tabs = tabs)
        }
        if (!matched[0]) return snapshot
        return snapshot.copy(spaces = spaces, fetchedAtMillis = fetchedAtMillis)
    }

    fun removeTab(
        snapshot: ZenSpaces.ZenSnapshot,
        tabId: String,
        fetchedAtMillis: Long,
    ): ZenSpaces.ZenSnapshot = snapshot.copy(
        spaces = snapshot.spaces.map { space ->
            space.copy(
                pinned = removeFromItems(space.pinned, tabId),
                tabs = removeFromItems(space.tabs, tabId),
            )
        },
        essentials = snapshot.essentials.mapValues { (_, tabs) -> tabs.filterNot { it.id == tabId } },
        fetchedAtMillis = fetchedAtMillis,
    )

    private fun removeFromItems(
        items: List<ZenSpaces.ZenItem>,
        tabId: String,
    ): List<ZenSpaces.ZenItem> = items.flatMap { item ->
        when (item) {
            is ZenSpaces.ZenItem.Tab ->
                if (item.tab.id == tabId) emptyList() else listOf(item)
            is ZenSpaces.ZenItem.Folder -> listOf(
                ZenSpaces.ZenItem.Folder(removeTabFromFolder(item.folder, tabId)),
            )
            is ZenSpaces.ZenItem.Split -> {
                if (item.split.id == tabId) {
                    item.split.tabs.map { ZenSpaces.ZenItem.Tab(it) }
                } else {
                    val tabs = item.split.tabs.filterNot { it.id == tabId }
                    when {
                        tabs.size >= 2 -> listOf(
                            ZenSpaces.ZenItem.Split(item.split.copy(tabs = tabs)),
                        )
                        else -> tabs.map { ZenSpaces.ZenItem.Tab(it) }
                    }
                }
            }
        }
    }

    /** Removes a tab from a folder tree at any nesting depth. */
    private fun removeTabFromFolder(folder: ZenSpaces.ZenFolder, tabId: String): ZenSpaces.ZenFolder =
        folder.copy(
            tabs = folder.tabs.filterNot { it.id == tabId },
            subfolders = folder.subfolders?.map { removeTabFromFolder(it, tabId) },
        )

    fun expandSplit(
        snapshot: ZenSpaces.ZenSnapshot,
        splitId: String,
        fetchedAtMillis: Long,
    ): ZenSpaces.ZenSnapshot = snapshot.copy(
        spaces = snapshot.spaces.map { space ->
            space.copy(
                pinned = expandSplitIn(space.pinned, splitId),
                tabs = expandSplitIn(space.tabs, splitId),
            )
        },
        fetchedAtMillis = fetchedAtMillis,
    )

    private fun expandSplitIn(
        items: List<ZenSpaces.ZenItem>,
        splitId: String,
    ): List<ZenSpaces.ZenItem> = items.flatMap { item ->
        if (item is ZenSpaces.ZenItem.Split && item.split.id == splitId) {
            item.split.tabs.map { ZenSpaces.ZenItem.Tab(it) }
        } else {
            listOf(item)
        }
    }
}
