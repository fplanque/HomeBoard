package com.evofactory.homeboard

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import java.text.Normalizer
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

// Notifications sent to this TV alone: it registers with Home Assistant's Mobile App integration,
// which gives it the action notify.mobile_app_<device name>, and receives what automations send
// with it over the WebSocket ("local push"). Nothing is queued: sent while the TV isn't connected,
// the automation's action fails.

private const val TAG = "HaPush"
private const val REGISTRATIONS = "/api/mobile_app/registrations"

/**
 * A name as Home Assistant makes it into an id: lowercase, accents removed, every run of other
 * characters than a-z and 0-9 one "_", none at either end. "HomeBoard Kitchen TV" → "homeboard_kitchen_tv".
 */
fun haSlug(name: String): String =
    Normalizer.normalize(name.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .replace(Regex("[^a-z0-9]+"), "_")
        .trim('_')

/** The action automations send to a device named [name] with */
fun haNotifyAction(name: String) = "notify.mobile_app_${haSlug(name)}"

/** The device name when none is chosen: the TV's own name (Settings → Device name), after "HomeBoard" */
fun haDefaultDeviceName(context: Context): String {
    val system = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        ?.trim().orEmpty().ifEmpty { Build.MODEL }
    return if (system.contains("homeboard", ignoreCase = true)) system else "HomeBoard $system"
}

/** The device name to register with: the one chosen, else the default */
fun haDeviceName(context: Context, chosen: String): String = chosen.trim().ifEmpty { haDefaultDeviceName(context) }

/** This TV's notify action on the Home Assistant at [serverUrl], from the saved registration; null if not registered there */
fun haPushTarget(prefs: LauncherPrefs, serverUrl: String): String? =
    if (prefs.haPushWebhookId.isNotEmpty() && prefs.haPushServer == serverUrl && prefs.haPushName.isNotEmpty()) {
        haNotifyAction(prefs.haPushName)
    } else {
        null
    }

/** Registering, renaming or listening failed; logged when created */
private class HaPushException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    init {
        AppLog.w(TAG, message, cause)
    }
}

/**
 * Opens this TV's notification channel, after the connection's other subscriptions: registers the
 * TV with the Mobile App integration first if it isn't yet, and renames it there when [name]
 * changed. Never registers twice for the same Home Assistant: Home Assistant would give a second
 * webhook tied to nothing. Publishes [HaConnection.pushTarget], [HaConnection.pushError] and
 * [HaConnection.pushConnected]. Doesn't throw: the rest of the connection carries on whatever happens.
 */
internal suspend fun HaSession.setUpPush(connection: HaConnection, prefs: LauncherPrefs, context: Context, name: String) {
    connection.pushError = null
    connection.pushConnected = false
    var webhookId = prefs.haPushWebhookId.takeIf { it.isNotEmpty() && prefs.haPushServer == baseUrl }
    if (webhookId != null) {
        try {
            openPushChannel(webhookId, context)
        } catch (e: HaException) {
            when (e.code) {
                // Its entry was deleted in Home Assistant, or another user logged in
                "not_found", "unauthorized" -> {
                    AppLog.w(TAG, "Home Assistant no longer takes this TV's registration (${e.code}: ${e.message}): registering again")
                    prefs.forgetHaPush()
                    webhookId = null
                }
                else -> {
                    connection.pushError = "Couldn't open this TV's notification channel in Home Assistant: ${e.message}"
                    AppLog.w(TAG, connection.pushError!!)
                    return
                }
            }
        }
    }
    if (webhookId != null && prefs.haPushName != name) {
        try {
            when (val code = updateRegistration(webhookId, name)) {
                in 200..299 -> {
                    AppLog.i(TAG, "Renamed \"${prefs.haPushName}\" to \"$name\": ${haNotifyAction(name)}")
                    prefs.haPushName = name
                }
                // Its entry was deleted in Home Assistant since the channel opened
                410 -> {
                    AppLog.w(TAG, "Home Assistant no longer has this TV's registration (HTTP 410 on renaming): registering again")
                    prefs.forgetHaPush()
                    webhookId = null
                }
                else -> connection.pushError = renameFailed(prefs.haPushName, "HTTP $code").also { AppLog.w(TAG, it) }
            }
        } catch (e: IOException) {
            connection.pushError = renameFailed(prefs.haPushName, e.message ?: e.javaClass.simpleName).also { AppLog.w(TAG, it, e) }
        }
    }
    if (webhookId == null) {
        try {
            webhookId = register(name)
        } catch (e: HaPushException) {
            connection.pushError = e.message
            return
        }
        prefs.haPushWebhookId = webhookId
        prefs.haPushServer = baseUrl
        prefs.haPushName = name
        AppLog.i(TAG, "Registered as \"$name\": ${haNotifyAction(name)}")
        connection.pushTarget = haNotifyAction(name)
        try {
            openPushChannel(webhookId, context)
        } catch (e: HaException) {
            connection.pushError = "Registered with Home Assistant, but couldn't open the notification channel: ${e.message}"
            AppLog.w(TAG, connection.pushError!!)
            return
        }
    }
    connection.pushTarget = haPushTarget(prefs, baseUrl)
    connection.pushConnected = true
}

private fun renameFailed(oldName: String, why: String) =
    "Home Assistant didn't take the new device name ($why): automations still send with ${haNotifyAction(oldName)}"

private suspend fun HaSession.openPushChannel(webhookId: String, context: Context) {
    val appContext = context.applicationContext
    subscribe("mobile_app/push_notification_channel", { put("webhook_id", webhookId) }) { event ->
        HaPushInbox.receive(appContext, event)
    }
    AppLog.i(TAG, "Channel open")
}

/** Registers this TV as [name]; returns its webhook id */
private suspend fun HaSession.register(name: String): String {
    val body = JSONObject()
        .put("app_id", "com.evofactory.homeboard")
        .put("app_name", "HomeBoard")
        .put("app_version", appVersion())
        .put("device_name", name)
        .put("manufacturer", Build.MANUFACTURER)
        .put("model", Build.MODEL)
        .put("os_name", "Android")
        .put("os_version", Build.VERSION.RELEASE)
        // A new one each time: Home Assistant ties a registration to it
        .put("device_id", UUID.randomUUID().toString())
        .put("supports_encryption", false)
        .put("app_data", JSONObject().put("push_websocket_channel", true))
    val (code, text) = try {
        postJson("$baseUrl$REGISTRATIONS", body, accessToken)
    } catch (e: IOException) {
        throw HaPushException("Couldn't register this TV with Home Assistant: ${describeFailure(baseUrl, e, null)}", e)
    }
    when {
        code == 404 -> throw HaPushException(
            "Home Assistant has no Mobile App integration (HTTP 404 on $REGISTRATIONS): " +
                "add default_config: or mobile_app: to its configuration.yaml",
        )
        code !in 200..299 -> throw HaPushException(
            "Home Assistant refused to register this TV (HTTP $code)" + (replyMessage(text)?.let { ": $it" } ?: ""),
        )
    }
    val webhookId = try {
        JSONObject(text).optString("webhook_id")
    } catch (_: JSONException) {
        ""
    }
    return webhookId.ifEmpty {
        throw HaPushException("Home Assistant's answer to registering this TV (HTTP $code) had no webhook_id: ${text.take(200)}")
    }
}

/** Gives Home Assistant the TV's new device name; returns the HTTP status */
private suspend fun HaSession.updateRegistration(webhookId: String, name: String): Int {
    val data = JSONObject()
        .put("app_version", appVersion())
        .put("device_name", name)
        .put("manufacturer", Build.MANUFACTURER)
        .put("model", Build.MODEL)
        .put("os_version", Build.VERSION.RELEASE)
    // The webhook id is the credential: no token
    return postJson("$baseUrl/api/webhook/$webhookId", JSONObject().put("type", "update_registration").put("data", data), null).first
}

private fun appVersion() = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

/** Home Assistant's message in an error reply: its JSON "message", or the text itself, short */
private fun replyMessage(text: String): String? {
    val message = try {
        JSONObject(text).optString("message")
    } catch (_: JSONException) {
        text
    }
    return message.trim().take(200).ifEmpty { null }
}

private suspend fun postJson(url: String, body: JSONObject, token: String?): Pair<Int, String> = withContext(Dispatchers.IO) {
    val request = Request.Builder()
        .url(url)
        .post(body.toString().toRequestBody("application/json".toMediaType()))
        .apply { if (token != null) header("Authorization", "Bearer $token") }
        .build()
    httpClient.newCall(request).execute().use { it.code to it.body.string() }
}

/** A notification Home Assistant sent this TV alone. [tag] is the automation's, to replace or clear it. */
/**
 * How much a notification asks for attention, from the iPhone companion app's key, so one
 * automation can send the same to phones and HomeBoard: `data: push: interruption-level:`.
 * [counts]: in the tab's count until read; [chimes]: plays the chime on arriving.
 */
enum class HaAlertLevel(val key: String?, val counts: Boolean, val chimes: Boolean) {
    // None given, or one this app doesn't know; also every persistent notification
    Unknown(null, counts = true, chimes = true),
    Passive("passive", counts = false, chimes = false),
    Active("active", counts = false, chimes = true),
    TimeSensitive("time-sensitive", counts = true, chimes = true),
    Critical("critical", counts = true, chimes = true),
    ;

    companion object {
        fun of(key: String?): HaAlertLevel = entries.firstOrNull { it.key != null && it.key == key?.lowercase(Locale.ROOT) } ?: Unknown
    }
}

class HaPushMessage(
    val id: String,
    val title: String?,
    val message: String,
    val received: Long,
    val tag: String?,
    val level: HaAlertLevel = HaAlertLevel.Unknown,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("message", message)
        .put("received", received)
        .apply {
            if (title != null) put("title", title)
            if (tag != null) put("tag", tag)
            if (level.key != null) put("level", level.key)
        }

    companion object {
        fun fromJson(json: JSONObject) = HaPushMessage(
            id = json.optString("id"),
            title = json.text("title"),
            message = json.optString("message"),
            received = json.optLong("received"),
            tag = json.text("tag"),
            level = HaAlertLevel.of(json.text("level")),
        )
    }
}

/** The value at [key] as text (a tag can be a number); null if missing, null or empty */
private fun JSONObject.text(key: String): String? = if (isNull(key)) null else opt(key)?.toString()?.ifEmpty { null }

// Commands for Home Assistant's companion apps, which mean nothing here
private val CompanionCommands = setOf("request_location_update", "remove_channel", "update_sensors")

/**
 * The notifications Home Assistant sent this TV, newest first, kept on the TV (they're nowhere
 * else): at most [KEPT]. A notification with the tag of one already here replaces it, unread again;
 * "clear_notification" with a tag removes those with it.
 */
object HaPushInbox {
    private const val KEPT = 100

    var messages by mutableStateOf<List<HaPushMessage>>(emptyList())
        private set
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val json = LauncherPrefs(context).haPushMessages ?: return
        messages = try {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(HaPushMessage::fromJson) }
        } catch (e: JSONException) {
            AppLog.w(TAG, "Couldn't read the saved notifications, starting with none", e)
            emptyList()
        }
    }

    /** One event of the notification channel: {"message", "title"?, "data"?} */
    fun receive(context: Context, event: JSONObject) {
        load(context)
        val message = event.optString("message")
        val tag = event.optJSONObject("data")?.text("tag")
        when {
            message == "clear_notification" -> {
                if (tag == null) {
                    AppLog.w(TAG, "clear_notification without a tag: nothing to clear")
                    return
                }
                AppLog.i(TAG, "Clear: tag $tag")
                save(context, messages.filter { it.tag != tag })
            }
            message in CompanionCommands || message.startsWith("command_") ->
                AppLog.i(TAG, "Ignored companion app command: $message")
            else -> {
                val title = event.text("title")
                val levelKey = event.optJSONObject("data")?.optJSONObject("push")?.text("interruption-level")
                val level = HaAlertLevel.of(levelKey)
                if (levelKey != null && level == HaAlertLevel.Unknown) AppLog.w(TAG, "Unknown interruption-level \"$levelKey\": shown as unknown")
                AppLog.i(TAG, "Notification: ${title ?: "(no title)"}${tag?.let { " · tag $it" } ?: ""} · ${level.name}")
                val item = HaPushMessage(UUID.randomUUID().toString(), title, message, System.currentTimeMillis(), tag, level)
                save(context, (listOf(item) + messages.filter { tag == null || it.tag != tag }).take(KEPT))
                if (level.chimes) NotificationSound.play(context)
            }
        }
    }

    /** OK'd away: when each is deleted (wall-clock ms), unless OK'd again before. Not saved: after a restart they're back. */
    val leaving = mutableStateMapOf<String, Long>()
    const val LEAVE_DELAY_MS = 15_000L
    private val main = Handler(Looper.getMainLooper())

    /** Those not OK'd away whose level counts, for the tab's count */
    val unread get() = messages.count { it.id !in leaving && it.level.counts }

    /** OK: deleted in 15 s, or kept when it was already going */
    fun toggleLeaving(context: Context, message: HaPushMessage) {
        val id = message.id
        if (leaving.remove(id) != null) {
            AppLog.i(TAG, "Kept: ${message.title ?: "(no title)"}")
            return
        }
        val deadline = System.currentTimeMillis() + LEAVE_DELAY_MS
        leaving[id] = deadline
        AppLog.i(TAG, "Deleting in ${LEAVE_DELAY_MS / 1000} s: ${message.title ?: "(no title)"}")
        val app = context.applicationContext
        main.postDelayed({ if (leaving[id] == deadline) delete(app, id) }, LEAVE_DELAY_MS)
    }

    fun delete(context: Context, id: String) {
        load(context)
        leaving.remove(id)
        AppLog.i(TAG, "Deleted: $id")
        save(context, messages.filter { it.id != id })
    }

    private fun save(context: Context, list: List<HaPushMessage>) {
        // One replaced by its tag, or cleared, is gone, and its timer with it
        leaving.keys.retainAll(list.map { it.id }.toSet())
        messages = list
        LauncherPrefs(context).haPushMessages = JSONArray(list.map { it.toJson() }).toString()
    }
}

/**
 * The chime for a new notification, standard or persistent, at the TV's volume (media usage: some
 * TVs keep the notification volume at 0). It takes no audio focus, so it plays over a camera's sound
 * without stopping it. Several within 2 s chime once.
 */
object NotificationSound {
    private var lastPlayed = 0L

    // Held until each has played: a MediaPlayer nothing refers to can be garbage collected while it
    // prepares, and then plays nothing, without an error. No chime was ever heard on a TV (2026-11-30).
    private val playing = mutableSetOf<MediaPlayer>()

    fun play(context: Context) {
        synchronized(this) {
            val now = SystemClock.elapsedRealtime()
            if (lastPlayed != 0L && now - lastPlayed < 2_000) return
            lastPlayed = now
        }
        val player = MediaPlayer()
        synchronized(playing) { playing += player }
        fun done(mp: MediaPlayer) {
            mp.release()
            synchronized(playing) { playing -= mp }
        }
        try {
            context.applicationContext.resources.openRawResourceFd(R.raw.notification).use { file ->
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                player.setDataSource(file.fileDescriptor, file.startOffset, file.length)
            }
            player.setOnPreparedListener {
                AppLog.i(TAG, "Notification chime playing")
                it.start()
            }
            player.setOnCompletionListener { done(it) }
            player.setOnErrorListener { mp, what, extra ->
                AppLog.w(TAG, "The notification chime failed to play: MediaPlayer error $what, extra $extra")
                done(mp)
                true
            }
            player.prepareAsync()
        } catch (e: Exception) {
            AppLog.w(TAG, "Can't play the notification chime", e)
            done(player)
        }
    }
}
