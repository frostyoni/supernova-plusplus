package com.supernova.launcher.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.UserHandle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

// One notification line for the item popup menu: title/text plus the tap
// intent. The popup shows PREVIEWS_SHOWN of an app's, newest first, and a
// swiped one's place goes to the next.
data class NotificationPreview(
    // StatusBarNotification.key: which lines the open popup has shown.
    val key: String,
    val title: String,
    val text: String,
    val contentIntent: PendingIntent?,
    val postTime: Long,
    // For a swipe in the popup to clear it (#424); null when the app
    // marked it ongoing or not clearable, as the shade won't clear it.
    val clearKey: String? = null
)

// One badged notification, flattened for the feed's glance card. Read-only:
// the launcher never dismisses or replies from here.
data class NotificationGlance(
    val appKey: String,
    val title: String,
    val text: String,
    val contentIntent: PendingIntent?,
    val postTime: Long
)

// What a Dynamic badge shows for an app: its newest badged notification's
// sender (a chat's MessagingStyle person), else its large icon (a contact
// photo, album art), else its conversation shortcut, else its small icon on
// the notification's color. Two faces are equal when they are the same
// notification at the same post time, so a refresh that re-reads unchanged
// notifications redraws nothing.
data class BadgeFace(
    val id: String,
    val postTime: Long,
    val packageName: String,
    val user: UserHandle,
    val picture: Icon?,
    val shortcutId: String?,
    val smallIcon: Icon?,
    val color: Int
) {
    override fun equals(other: Any?): Boolean =
        other is BadgeFace && other.id == id && other.postTime == postTime

    override fun hashCode(): Int = id.hashCode() * 31 + postTime.hashCode()
}

// Every app's badge count, and what its Dynamic badge shows, keyed
// "$userHash/$packageName"; and the same for each shortcut a notification
// names.
data class BadgeState(
    val counts: Map<String, Int> = emptyMap(),
    val faces: Map<String, BadgeFace> = emptyMap(),
    val shortcutCounts: Map<BadgeTarget, Int> = emptyMap(),
    val shortcutFaces: Map<BadgeTarget, BadgeFace> = emptyMap()
) {
    fun count(target: BadgeTarget): Int =
        (if (target.shortcutId == null) counts[target.appKey] else shortcutCounts[target]) ?: 0

    fun face(target: BadgeTarget): BadgeFace? =
        if (target.shortcutId == null) faces[target.appKey] else shortcutFaces[target]

    // A folder's count. Each shortcut counts once, and not at all beside its
    // own app, whose count already has its notifications (#388).
    data class FolderBadge(val count: Int, val sources: Int)

    fun folderBadge(targets: List<BadgeTarget>): FolderBadge {
        val (apps, shortcuts) = targets.partition { it.shortcutId == null }
        val appKeys = apps.mapTo(HashSet()) { it.appKey }
        val entries = apps.distinct() + shortcuts.distinct().filter { it.appKey !in appKeys }
        val contributing = entries.map { it to count(it) }.filter { it.second > 0 }
        return FolderBadge(contributing.sumOf { it.second }, contributing.size)
    }

    fun sum(targets: List<BadgeTarget>): Int = folderBadge(targets).count
}

// Notification dots are entirely the launcher's job on Android: the platform
// exposes nothing unless we host a listener ourselves.
class SupernovaNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        connected = true
        live = java.lang.ref.WeakReference(this)
        scheduleRefresh()
    }

    override fun onListenerDisconnected() {
        connected = false
        live = null
        dirty = false
        handler.removeCallbacks(refreshRunnable)
        state.value = BadgeState()
        seen = emptyList()
        previews = emptyMap()
        synchronized(faceCache) { faceCache.clear() }
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        pendingRanking = null
        scheduleRefresh()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        pendingRanking = null
        scheduleRefresh()
    }

    // Whether a notification may badge lives in its ranking, and the system
    // "App icon badges" switch or a channel's badge toggle changes only that:
    // no post or removal follows, so without this the counts kept the old
    // verdict until the next notification arrived.
    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) {
        pendingRanking = rankingMap
        scheduleRefresh()
    }

    // Each refresh reads every active notification back over binder, so a
    // burst of posts (a group and its children, a sync) is read once, a
    // moment after it settles, instead of once per notification. On a thread
    // of its own: on the main thread a stream of updates (a download, a
    // timer) took its time from the launcher's frames and touches.
    private val handler = android.os.Handler(refreshThread.looper)
    private val refreshRunnable = Runnable { refresh() }
    @Volatile private var dirty = false
    @Volatile private var pendingRanking: RankingMap? = null

    // A notification's face can be parsed from its extras and icons, which
    // touches every badged app's messaging style on each refresh. Keep what
    // was parsed for the notification at its post time: a burst of other
    // apps' updates must not re-read it.
    private data class FaceEntry(val postTime: Long, val face: BadgeFace)
    private val faceCache = HashMap<String, FaceEntry>()

    private fun scheduleRefresh() {
        if (!isUiVisible()) {
            // Notification work only matters when a Supernova screen is
            // visible; read the backlog once when the UI comes back.
            dirty = true
            pendingRanking = null
            return
        }
        handler.removeCallbacks(refreshRunnable)
        handler.postDelayed(refreshRunnable, REFRESH_DELAY_MS)
    }

    private fun refresh() {
        if (!isUiVisible()) {
            dirty = true
            pendingRanking = null
            return
        }
        dirty = false
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        val ranking = pendingRanking?.also { pendingRanking = null }
            ?: runCatching { currentRanking }.getOrNull()
        val scratch = NotificationListenerService.Ranking()
        val candidates = ArrayList<BadgeCounting.Candidate>(active.size)
        val seenNow = ArrayList<BadgeReport.Seen>(active.size)
        for (index in active.indices) {
            val sbn = active[index]
            val ranked = ranking?.getRanking(sbn.key, scratch) == true
            val candidate = candidateOf(sbn, ranked, scratch)
            candidates += candidate
            seenNow += BadgeReport.Seen(
                packageName = sbn.packageName,
                userId = sbn.user.hashCode(),
                candidate = candidate,
                counted = false,
                ranked = ranked,
                dndHidesBadge = ranked &&
                    (scratch.suppressedVisualEffects and NotificationManager.Policy.SUPPRESSED_EFFECT_BADGE) != 0
            )
        }
        val counted = BadgeCounting.badged(candidates).toHashSet()
        val badged = active.filterIndexed { index, _ -> candidates[index] in counted }
        seen = seenNow.mapIndexed { index, item ->
            item.copy(counted = candidates[index] in counted)
        }
        refreshedAt = android.os.SystemClock.elapsedRealtime()
        val cachedFaces = synchronized(faceCache) { HashMap(faceCache) }
        val computedFaces = HashMap<String, BadgeFace>()
        // Counts and faces land together, so one redraw sees both.
        state.value = BadgeState(
            counts = BadgeCounting.counts(candidates),
            faces = badged
                .groupBy(::appKey)
                .mapValues { (_, group) ->
                    faceFor(group.maxBy { it.postTime }, cachedFaces, computedFaces)
                },
            shortcutCounts = BadgeCounting.shortcutCounts(candidates),
            shortcutFaces = badged
                .filter { it.notification.shortcutId != null }
                .groupBy { BadgeTarget(appKey(it), it.notification.shortcutId) }
                .mapValues { (_, group) ->
                    faceFor(group.maxBy { it.postTime }, cachedFaces, computedFaces)
                }
        )
        val activeKeys = active.mapTo(HashSet(active.size)) { it.key }
        synchronized(faceCache) {
            faceCache.keys.retainAll(activeKeys)
            computedFaces.forEach { (key, face) -> faceCache[key] = FaceEntry(face.postTime, face) }
        }
        previews = previewsOf(badged)
    }

    // Every badged notification's title/text per app, newest first, for
    // the popup menu's preview lines: it shows two, and a swiped one's
    // place goes to the next, so each notification behind the badge can
    // be cleared there. Rebuilt wholesale so removals never leak.
    // The same notifications as the badge: the preview shows the content
    // of an app "with a badge".
    private fun previewsOf(badged: List<StatusBarNotification>): Map<String, List<NotificationPreview>> =
        badged
            .groupBy(::appKey)
            .mapValues { (_, group) ->
                group.sortedByDescending { it.postTime }
                    .mapNotNull(::previewOf)
            }
            .filterValues { it.isNotEmpty() }

    private fun isUiVisible(): Boolean =
        (application as? com.supernova.launcher.SupernovaApp)?.uiVisible == true

    private fun appKey(sbn: StatusBarNotification): String = "${sbn.user.hashCode()}/${sbn.packageName}"

    private fun candidateOf(
        sbn: StatusBarNotification,
        ranked: Boolean,
        scratch: NotificationListenerService.Ranking
    ): BadgeCounting.Candidate {
        val notification = sbn.notification
        val extras = notification.extras
        val canShowBadge = !ranked || scratch.canShowBadge()
        return BadgeCounting.Candidate(
            appKey = appKey(sbn),
            number = notification.number,
            isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            canShowBadge = canShowBadge,
            ongoing = sbn.isOngoing,
            defaultChannel = notification.channelId == NotificationChannel.DEFAULT_CHANNEL_ID,
            hasContent = !extras.getCharSequence(Notification.EXTRA_TITLE).isNullOrBlank() ||
                !extras.getCharSequence(Notification.EXTRA_TEXT).isNullOrBlank(),
            groupKey = sbn.groupKey.orEmpty(),
            shortcutId = notification.shortcutId
        )
    }

    private fun faceFor(
        sbn: StatusBarNotification,
        cachedFaces: Map<String, FaceEntry>,
        computedFaces: MutableMap<String, BadgeFace>
    ): BadgeFace {
        val cached = cachedFaces[sbn.key]
        if (cached != null && cached.postTime == sbn.postTime) return cached.face
        return computedFaces.getOrPut(sbn.key) { faceOf(sbn) }
    }

    private fun faceOf(sbn: StatusBarNotification): BadgeFace {
        val notification = sbn.notification
        // The last message's sender: in a group chat that's who wrote, where
        // the large icon is often the group's picture.
        val sender = runCatching {
            NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
                ?.messages?.lastOrNull()?.person?.icon?.toIcon(this)
        }.getOrNull()
        return BadgeFace(
            id = sbn.key,
            postTime = sbn.postTime,
            packageName = sbn.packageName,
            user = sbn.user,
            picture = sender ?: notification.getLargeIcon(),
            shortcutId = notification.shortcutId,
            smallIcon = notification.smallIcon,
            color = notification.color
        )
    }

    private fun previewOf(sbn: StatusBarNotification): NotificationPreview? {
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return null
        return NotificationPreview(
            key = sbn.key,
            title = title,
            text = text,
            contentIntent = sbn.notification.contentIntent,
            postTime = sbn.postTime,
            clearKey = sbn.key.takeIf { sbn.isClearable }
        )
    }

    companion object {
        // How many notification lines the popup shows at once.
        const val PREVIEWS_SHOWN = 2
        private const val REFRESH_DELAY_MS = 100L

        @Volatile
        private var connected = false

        // What the latest refresh read, for the badge report (#344).
        @Volatile
        private var seen: List<BadgeReport.Seen> = emptyList()

        @Volatile
        private var refreshedAt = 0L

        @Volatile
        private var rebindAsked = false

        // The connected service, for clearing a notification from the popup.
        @Volatile
        private var live: java.lang.ref.WeakReference<SupernovaNotificationListener>? = null

        // Clears one notification, as a swipe in the shade does (#424).
        fun clear(key: String): Boolean {
            val service = live?.get() ?: return false
            return com.supernova.launcher.runLogged("clear notification") { service.cancelNotification(key) }.isSuccess
        }

        // Called when a Supernova screen comes to the foreground. If the
        // listener skipped events while the UI was hidden, read the current
        // set once now instead of waking the process for every notification
        // in the background.
        @Suppress("ReturnCount")
        fun refreshForUi(context: Context) {
            val app = context.applicationContext as? com.supernova.launcher.SupernovaApp ?: return
            if (!app.uiVisible) return
            val service = live?.get() ?: return
            if (!service.dirty) return
            service.handler.removeCallbacks(service.refreshRunnable)
            service.handler.post(service.refreshRunnable)
        }

        // Access granted but no connection: some systems drop the binding
        // after an update or a kill and never bring it back on their own.
        // Asked once a process, on a launcher start.
        fun rebindIfDropped(context: Context) {
            if (connected || rebindAsked || !isEnabled(context)) return
            rebindAsked = true
            com.supernova.launcher.runLogged("rebind notification listener") {
                requestRebind(ComponentName(context, SupernovaNotificationListener::class.java))
            }
            com.supernova.launcher.Diagnostics.note(
                "badges: listener not connected",
                "access on, no connection at launcher start; rebind asked"
            )
        }

        // Why each app's notifications badge or not, for the crash log.
        fun report(context: Context): String = BadgeReport.format(
            enabled = isEnabled(context),
            connected = connected,
            systemBadging = Settings.Secure.getInt(context.contentResolver, "notification_badging", -1),
            refreshedAgoMs = if (refreshedAt == 0L) -1 else android.os.SystemClock.elapsedRealtime() - refreshedAt,
            seen = seen
        )

        // One for the process: the system may rebind the service.
        private val refreshThread by lazy {
            android.os.HandlerThread("notification-badges").apply { start() }
        }

        private val state = MutableStateFlow(BadgeState())
        val badgeState: StateFlow<BadgeState> = state

        @Volatile
        private var previews: Map<String, List<NotificationPreview>> = emptyMap()

        fun isEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ).orEmpty()
            val expected = ComponentName(context, SupernovaNotificationListener::class.java)
            return flat.split(':').any {
                ComponentName.unflattenFromString(it)?.packageName == expected.packageName
            }
        }

        fun countFor(packageName: String, userHash: Int): Int =
            state.value.counts["$userHash/$packageName"] ?: 0

        fun previewsFor(packageName: String, userHash: Int): List<NotificationPreview> =
            previews["$userHash/$packageName"].orEmpty()

        // The newest badged notifications across apps, newest first. Only the
        // ones kept for the badge previews - the same privacy boundary: an app
        // with no badge contributes nothing.
        fun glance(): List<NotificationGlance> =
            previews.entries
                .flatMap { (key, list) ->
                    list.map { NotificationGlance(key, it.title, it.text, it.contentIntent, it.postTime) }
                }
                .sortedByDescending { it.postTime }
                .take(GLANCE_LIMIT)

        private const val GLANCE_LIMIT = 6
    }
}
