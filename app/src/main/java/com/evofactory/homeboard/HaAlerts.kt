package com.evofactory.homeboard

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import kotlinx.coroutines.delay

/**
 * The Notifications tab, in two columns, a line between them: Standard, the notifications Home
 * Assistant sent this TV alone with its notify action (see [setUpPush]), kept on the TV in
 * [HaPushInbox], where OK dims one and deletes it 15 s later unless OK'd again, and holding OK
 * deletes it at once; and Persistent, Home Assistant's own list under its bell, newest first, which
 * automations add to with `persistent_notification.create`, and which are only shown: they're
 * dismissed in Home Assistant. OK marks one as read on this TV, dimmed, and OK again as unread
 * ([HaAlertReads]). Dimmed ones leave the tab's count. Greyed while it isn't connected. The (i)
 * after each column's name explains it, and how automations send, replace and remove them.
 */
@Composable
fun HaAlertsTab(connection: HaConnection, tabFocus: FocusRequester, onLogIn: () -> Unit, modifier: Modifier = Modifier) {
    if (connection.status == HaStatus.TokenRejected) {
        SettingsPrompt("Home Assistant rejected the login", "Log in again", onLogIn, modifier)
        return
    }
    val context = LocalContext.current
    val alerts = connection.notifications.values.sortedByDescending { it.createdAt ?: 0 }
    val pushed = HaPushInbox.messages
    val status = when (connection.status) {
        HaStatus.Connecting -> "Connecting to Home Assistant…"
        HaStatus.Offline -> "Home Assistant offline · retrying"
        else -> null
    }
    val connected = connection.session != null
    var info by remember { mutableStateOf<NoticeInfo?>(null) }
    // To keep the selection in the column when the selected notification goes, however it goes
    val pushFocus = remember { mutableMapOf<String, FocusRequester>() }
    var selectedPush by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val standardInfo = remember { FocusRequester() }
    LaunchedEffect(pushed) {
        val (id, index) = selectedPush ?: return@LaunchedEffect
        if (pushed.any { it.id == id }) return@LaunchedEffect
        selectedPush = null
        pushFocus.keys.retainAll(pushed.map { it.id }.toSet())
        // The one that took its place, or the one before when it was the last
        val next = pushed.getOrNull(index) ?: pushed.lastOrNull()
        runCatching { (next?.let { pushFocus[it.id] } ?: standardInfo).requestFocus() }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (status != null) {
            Text(
                status,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = EdgePadding),
            )
        }
        Row(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = EdgePadding),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            NoticeColumn(
                title = "Standard",
                error = connection.pushError,
                notices = pushed.mapIndexed { index, item ->
                    val leavingAt = HaPushInbox.leaving[item.id]
                    Notice(
                        key = item.id,
                        title = item.title,
                        time = item.received,
                        message = item.message,
                        read = leavingAt != null,
                        level = item.level,
                        leavingAt = leavingAt,
                        focus = pushFocus.getOrPut(item.id) { FocusRequester() },
                        onFocus = { selectedPush = item.id to index },
                        onClick = { HaPushInbox.toggleLeaving(context, item) },
                        onLongClick = { HaPushInbox.delete(context, item.id) },
                    )
                },
                emptyNote = "Only this TV gets these. Sent while HomeBoard isn't on screen, they're lost.",
                dimmed = !connected,
                tabFocus = tabFocus,
                infoFocus = standardInfo,
                onInfo = { info = NoticeInfo.Standard },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            // As between the Music tab's columns on the iPad
            Box(Modifier.width(1.dp).fillMaxHeight().padding(bottom = EdgePadding).background(HigherSurface))
            NoticeColumn(
                title = "Persistent",
                error = null,
                notices = alerts.map { alert ->
                    Notice(
                        key = alert.id,
                        title = alert.title,
                        time = alert.createdAt,
                        message = alert.message,
                        read = HaAlertReads.isRead(alert),
                        onClick = { HaAlertReads.toggle(context, alert) },
                    )
                },
                // Only once Home Assistant has said there are none
                emptyNote = "Every user and device sees these, until they're dismissed in Home Assistant."
                    .takeIf { connected },
                dimmed = !connected,
                tabFocus = tabFocus,
                infoFocus = remember { FocusRequester() },
                onInfo = { info = NoticeInfo.Persistent },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
    when (info) {
        NoticeInfo.Standard -> StandardNotificationsInfo(connection.pushTarget) { info = null }
        NoticeInfo.Persistent -> PersistentNotificationsInfo { info = null }
        null -> {}
    }
}

private enum class NoticeInfo { Standard, Persistent }

/**
 * A notification as a column shows it. [focus] if it needs selecting from elsewhere, [onFocus] when the
 * remote lands on it, [onLongClick] if holding OK does something, [leavingAt] when it's deleted if OK'd away.
 */
private class Notice(
    val key: String,
    val title: String?,
    val time: Long?,
    val message: String,
    val read: Boolean,
    // Persistent notifications have none
    val level: HaAlertLevel = HaAlertLevel.Unknown,
    val leavingAt: Long? = null,
    val focus: FocusRequester? = null,
    val onFocus: () -> Unit = {},
    val onClick: () -> Unit,
    val onLongClick: (() -> Unit)? = null,
)

/**
 * A column of the Notifications tab: its [title] and an (i) that [onInfo]s, whose box names the
 * action that sends there, then its [notices], scrolling on their own, Up from the first going to the (i),
 * and from there to the tab. Empty, it says "None" with the [emptyNote] (nothing while it's null), or
 * the [error] when there is one.
 */
@Composable
private fun NoticeColumn(
    title: String,
    error: String?,
    notices: List<Notice>,
    emptyNote: String?,
    dimmed: Boolean,
    tabFocus: FocusRequester,
    infoFocus: FocusRequester,
    onInfo: () -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            Surface(
                onClick = onInfo,
                modifier = Modifier.size(32.dp).focusRequester(infoFocus).focusProperties { up = tabFocus },
                shape = ClickableSurfaceDefaults.shape(CircleShape),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = colors.onSurfaceVariant,
                    focusedContainerColor = colors.onSurface,
                    focusedContentColor = colors.inverseOnSurface,
                ),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    MdiIcon("mdi:information-outline", size = 20.dp, color = LocalContentColor.current)
                }
            }
        }
        if (error != null && notices.isNotEmpty()) {
            Text(error, style = MaterialTheme.typography.bodySmall, color = ErrorColor, modifier = Modifier.padding(top = 4.dp))
        }
        when {
            notices.isNotEmpty() -> LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 12.dp).alpha(if (dimmed) 0.5f else 1f),
                contentPadding = PaddingValues(bottom = EdgePadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(notices, key = { _, notice -> notice.key }) { index, notice ->
                    NoticeCard(
                        notice,
                        Modifier
                            .then(notice.focus?.let { Modifier.focusRequester(it) } ?: Modifier)
                            .onFocusChanged { if (it.isFocused) notice.onFocus() }
                            .selectableTile(infoFocus.takeIf { index == 0 }, notice.onClick, notice.onLongClick),
                    )
                }
            }
            error != null -> ColumnMessage(Modifier.weight(1f)) {
                MdiIcon("mdi:alert-circle-outline", size = 48.dp, color = ErrorColor)
                Text(error, style = MaterialTheme.typography.titleSmall, color = ErrorColor, textAlign = TextAlign.Center)
            }
            emptyNote != null -> ColumnMessage(Modifier.weight(1f)) {
                MdiIcon("mdi:check-circle-outline", size = 48.dp, color = GoodColor)
                Text("None", style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
                Text(
                    emptyNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 360.dp),
                )
            }
        }
    }
}

/** Centred in what's left of a column, above the bottom margin */
@Composable
private fun ColumnMessage(modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth().padding(bottom = EdgePadding), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            content()
        }
    }
}

@Composable
private fun NoticeCard(notice: Notice, modifier: Modifier) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    // Ms left while it's OK'd away: a countdown in place of the time, over a bar that runs out
    val left by produceState<Long?>(null, notice.leavingAt) {
        val at = notice.leavingAt ?: run { value = null; return@produceState }
        while (true) {
            value = (at - System.currentTimeMillis()).coerceAtLeast(0)
            if (value == 0L) break
            delay(100)
        }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            // Inside the selection's outline, which stays bright
            .alpha(if (notice.read) 0.4f else 1f)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceVariant)
            .drawWithContent {
                drawContent()
                left?.let { ms ->
                    val height = 3.dp.toPx()
                    drawRect(
                        colors.onSurfaceVariant,
                        topLeft = Offset(0f, size.height - height),
                        size = Size(size.width * ms / HaPushInbox.LEAVE_DELAY_MS, height),
                    )
                }
            }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(10.dp).background(notice.level.dotColor, CircleShape))
                Text(notice.title ?: "Home Assistant", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            }
            val ms = left
            if (ms != null) {
                Text("Deleting in ${(ms + 999) / 1000} s", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            } else {
                notice.time?.let { millis ->
                    val flags = DateUtils.FORMAT_SHOW_TIME or
                        if (DateUtils.isToday(millis)) 0 else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
                    Text(DateUtils.formatDateTime(context, millis, flags), style = MaterialTheme.typography.labelMedium, color = FaintText)
                }
            }
        }
        val text = plainText(notice.message)
        if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    }
}

/** The dot before a notification's title */
private val HaAlertLevel.dotColor: Color
    get() = when (this) {
        HaAlertLevel.Unknown -> Color(0xFF8E8C92)
        HaAlertLevel.Passive -> GoodColor
        HaAlertLevel.Active -> SwitchOn
        HaAlertLevel.TimeSensitive -> ErrorColor
        HaAlertLevel.Critical -> Color(0xFFB07AD9)
    }

/** What standard notifications are, and how an automation sends, replaces and deletes them */
@Composable
private fun StandardNotificationsInfo(action: String?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val target = action ?: haNotifyAction(haDeviceName(context, ""))
    NoticeInfoDialog("Standard notifications", onDismiss) {
        InfoParagraph(
            if (action == null) {
                "Sent to this TV only. Once connected, HomeBoard registers with Home Assistant as a mobile app device, which gives it its own action, named after the device name in the Home Assistant dialog's Device tab, e.g.:"
            } else {
                "Sent to this TV only. HomeBoard registered with Home Assistant as a mobile app device, which gave it its own action, named after the device name in the Home Assistant dialog's Device tab:"
            },
        )
        InfoCode("action: $target\ndata:\n  title: Washing machine\n  message: The wash is done\n  data:\n    tag: washer")
        InfoParagraph("Home Assistant doesn't keep them: this TV does. One sent while HomeBoard isn't on screen is lost, and the automation's action fails.")
        InfoParagraph("interruption-level is optional, as for Home Assistant's iPhone app: passive (green dot, no chime), active (blue, chime), time-sensitive (red) or critical (purple). Those two, and notifications without a level (grey), count in the tab's number until OK'd:")
        InfoCode("action: $target\ndata:\n  title: Garage door open\n  message: Open for 15 minutes\n  data:\n    push:\n      interruption-level: time-sensitive")
        InfoParagraph("tag is optional. A new one with the same tag replaces the one before, and this deletes it:")
        InfoCode("action: $target\ndata:\n  message: clear_notification\n  data:\n    tag: washer")
        InfoParagraph("OK dims one and deletes it 15 s later, unless OK'd again. Holding OK deletes it at once.")
    }
}

/** What persistent notifications are, and how an automation sends, replaces and dismisses them */
@Composable
private fun PersistentNotificationsInfo(onDismiss: () -> Unit) {
    NoticeInfoDialog("Persistent notifications", onDismiss) {
        InfoParagraph("Home Assistant's own list, under the bell in its sidebar. Every user and device sees the same ones until they're dismissed in Home Assistant, which dismisses them for everyone. Home Assistant adds some itself, e.g. a new device found or a failed login.")
        InfoParagraph("To replace or dismiss one later, give it an id. With persistent_notification.create, it's notification_id:")
        InfoCode("action: persistent_notification.create\ndata:\n  title: Kitchen AQ\n  message: Kitchen air quality is poor\n  notification_id: kitchen_aq")
        InfoParagraph("With notify.persistent_notification, it goes under data: (tag does nothing there):")
        InfoCode("action: notify.persistent_notification\ndata:\n  title: Kitchen AQ\n  message: Kitchen air quality is poor\n  data:\n    notification_id: kitchen_aq")
        InfoParagraph("Then this dismisses it, everywhere:")
        InfoCode("action: persistent_notification.dismiss\ndata:\n  notification_id: kitchen_aq")
        InfoParagraph("Sent again with the same id, it replaces the one before, and shows as unread again. Without an id, Home Assistant makes up a random one, and no automation can dismiss it. OK marks one as read on this TV only.")
    }
}

/** Each paragraph and example can be selected, so the remote scrolls through them */
@Composable
private fun NoticeInfoDialog(title: String, onDismiss: () -> Unit, content: @Composable TopDialogScope.() -> Unit) {
    val close = remember { FocusRequester() }
    TopDialog(title = title, onDismiss = onDismiss, width = 720.dp, closeFocus = close) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            content()
        }
        LaunchedEffect(Unit) { runCatching { close.requestFocus() } }
    }
}

@Composable
private fun TopDialogScope.InfoParagraph(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().ringToTop().selectableTile(null).padding(8.dp),
    )
}

/** YAML as an automation would have it */
@Composable
private fun TopDialogScope.InfoCode(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .ringToTop()
            .selectableTile(null)
            .background(RaisedSurface, RoundedCornerShape(12.dp))
            .padding(12.dp),
    )
}

/**
 * Persistent notifications marked as read on this TV, kept in its preferences. One is known by its
 * id and the time it was created: automations often reuse an id, and a new one under it is unread again.
 */
object HaAlertReads {
    private const val KEY = "ha_read_alerts"
    // Ids that Home Assistant dismissed are never asked about again: only the latest are kept
    private const val KEPT = 200

    private var keys by mutableStateOf<List<String>>(emptyList())
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        keys = context.getSharedPreferences("launcher", Context.MODE_PRIVATE).getString(KEY, null)
            ?.split('\n')?.filter { it.isNotEmpty() } ?: emptyList()
    }

    private fun key(alert: HaNotification) = "${alert.id}@${alert.createdAt ?: ""}"

    fun isRead(alert: HaNotification) = key(alert) in keys

    /** The persistent [alerts] not read, for the tab's count */
    fun unreadCount(alerts: Collection<HaNotification>) = alerts.count { !isRead(it) }

    fun toggle(context: Context, alert: HaNotification) = toggle(context, key(alert))

    private fun toggle(context: Context, key: String) {
        load(context)
        keys = if (key in keys) keys - key else (keys + key).takeLast(KEPT)
        context.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().putString(KEY, keys.joinToString("\n")).apply()
        AppLog.i("HaAlerts", "${if (key in keys) "Read" else "Unread"}: $key")
    }
}

private val MarkdownLink = Regex("""\[([^\]]*)]\([^)]*\)""")
private val MarkdownEmphasis = Regex("""(\*\*|__|\*|`)(.+?)\1""")
private val MarkdownHeading = Regex("""(?m)^#+\s*""")

/** The Markdown that alerts use most, as plain text: links keep their text, no emphasis or heading marks */
internal fun plainText(markdown: String): String = markdown
    .replace(MarkdownLink, "$1")
    .replace(MarkdownEmphasis, "$2")
    .replace(MarkdownHeading, "")
    .trim()
