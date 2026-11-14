package com.evofactory.homeboard

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

// Wider, the lines get too long to read across the room
private val AlertMaxWidth = 960.dp

/**
 * The Alerts tab: Home Assistant's notifications, the list under its bell, newest first.
 * Automations add them with `persistent_notification.create`, and Home Assistant adds its own.
 * Only shown: they're dismissed in Home Assistant. Greyed while it isn't connected. OK marks one as
 * read on this TV, dimmed and left out of the tab's count, and OK again as unread ([HaAlertReads]).
 */
@Composable
fun HaAlertsTab(connection: HaConnection, tabFocus: FocusRequester, onLogIn: () -> Unit, modifier: Modifier = Modifier) {
    if (connection.status == HaStatus.TokenRejected) {
        SettingsPrompt("Home Assistant rejected the login", "Log in again", onLogIn, modifier)
        return
    }
    val alerts = connection.notifications.values.sortedByDescending { it.createdAt ?: 0 }
    val status = when (connection.status) {
        HaStatus.Connecting -> "Connecting to Home Assistant…"
        HaStatus.Offline -> "Home Assistant offline · retrying"
        else -> null
    }
    val context = LocalContext.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val message = status ?: "No alerts. Automations add them with Home Assistant's persistent_notification.create action."
            .takeIf { alerts.isEmpty() }
        if (message != null) {
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = EdgePadding),
            )
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().alpha(if (connection.session != null) 1f else 0.5f),
            contentPadding = PaddingValues(start = EdgePadding, end = EdgePadding, bottom = EdgePadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(alerts, key = { _, alert -> alert.id }) { index, alert ->
                val read = HaAlertReads.isRead(alert)
                AlertCard(
                    alert,
                    read,
                    Modifier.selectableTile(up = tabFocus.takeIf { index == 0 }) { HaAlertReads.toggle(context, alert) },
                )
            }
        }
    }
}

@Composable
private fun AlertCard(alert: HaNotification, read: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .widthIn(max = AlertMaxWidth)
            .fillMaxWidth()
            // Inside the selection's outline, which stays bright
            .alpha(if (read) 0.4f else 1f)
            .background(colors.surfaceVariant, RoundedCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                alert.title ?: "Home Assistant",
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                modifier = Modifier.weight(1f),
            )
            alert.createdAt?.let { millis ->
                val flags = DateUtils.FORMAT_SHOW_TIME or
                    if (DateUtils.isToday(millis)) 0 else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
                Text(DateUtils.formatDateTime(context, millis, flags), style = MaterialTheme.typography.labelMedium, color = FaintText)
            }
        }
        val text = plainText(alert.message)
        if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    }
}

/**
 * Alerts marked as read on this TV, kept in its preferences. An alert is known by its id and the
 * time it was created: automations often reuse an id, and a new alert under it is unread again.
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

    fun unreadCount(alerts: Collection<HaNotification>) = alerts.count { !isRead(it) }

    fun toggle(context: Context, alert: HaNotification) {
        load(context)
        val key = key(alert)
        keys = if (key in keys) keys - key else (keys + key).takeLast(KEPT)
        context.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().putString(KEY, keys.joinToString("\n")).apply()
        AppLog.i("HaAlerts", "${if (key in keys) "Read" else "Unread"}: ${alert.id}")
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
