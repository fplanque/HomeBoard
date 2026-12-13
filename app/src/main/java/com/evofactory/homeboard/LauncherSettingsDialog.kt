package com.evofactory.homeboard

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Switch
import androidx.tv.material3.SwitchDefaults
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Date

private enum class SettingsTab { Launcher, Appearance, Advanced }

/**
 * HomeBoard settings: take over from the TV's home screen, customize Home layout and typography,
 * or configure diagnostics/logs.
 */
@Composable
fun LauncherSettingsDialog(
    catchHomeKey: Boolean,
    reopenAfterHome: Boolean,
    autoTurnedOff: Boolean,
    onCatchHomeKeyChange: (Boolean) -> Unit,
    onReopenAfterHomeChange: (Boolean) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    homeLayout: HomeLayoutConfig,
    onHomeLayoutChange: (HomeLayoutConfig) -> Unit,
    fontScale: FontScalePreset,
    onFontScaleChange: (FontScalePreset) -> Unit,
    fontColor: FontColorPreset,
    onFontColorChange: (FontColorPreset) -> Unit,
    blackBackground: Boolean,
    onBlackBackgroundChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val replaceHome = catchHomeKey || reopenAfterHome
    val context = LocalContext.current
    val serviceName = stringResource(R.string.home_override_label)
    val serviceOn = rememberHomeOverrideServiceOn()
    var tab by remember { mutableStateOf(SettingsTab.Launcher) }
    val advancedOption = remember { FocusRequester() }
    val toggle = remember { FocusRequester() }
    val items = remember { ListFocus() }
    val normalizedRows = remember(homeLayout.rowOrder) {
        HomeRowKind.normalizeOrder(homeLayout.rowOrder.map { it.key })
    }
    val appearanceKeys = remember(normalizedRows) {
        buildList {
            PanelSplit.entries.forEach { add("split:${it.key}") }
            for (count in MIN_VISIBLE_HOME_ROWS..MAX_VISIBLE_HOME_ROWS) add("vis:$count")
            normalizedRows.forEachIndexed { idx, kind ->
                add("row:${kind.key}")
                if (idx > 0) add("up:${kind.key}")
                if (idx < normalizedRows.lastIndex) add("down:${kind.key}")
            }
            FontScalePreset.entries.forEach { add("scale:${it.key}") }
            FontColorPreset.entries.forEach { add("color:${it.key}") }
            add("gray")
            add("black")
        }
    }
    val itemKeys = when (tab) {
        SettingsTab.Launcher -> listOf("default", "catch", "reopen", "accessibility", "export", "import")
        SettingsTab.Appearance -> appearanceKeys
        SettingsTab.Advanced -> listOf("hours-", "hours+")
    }
    var defaultHome by remember { mutableStateOf(context.defaultHome()) }
    val prefs = remember { LauncherPrefs(context) }
    var pendingOption by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun turnOn(option: () -> Unit) {
        if (prefs.homeOverrideAccepted) option() else pendingOption = { option() }
    }

    val running = HomeOverrideService.running
    val accessibilityScreen = remember { context.hasSettingsScreen(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
    val accessibility = if (accessibilityScreen) "Accessibility settings" else "Settings → Device Preferences → Accessibility"
    val status = when {
        replaceHome && !serviceOn ->
            "Home opens the TV's own home screen until you turn on “$serviceName” in $accessibility."
        replaceHome && running ->
            (if (catchHomeKey) "Home brings you here." else "The TV's own home screen brings you here when it opens.") +
                " If this launcher fails to start a few times in a row, this switches itself off."
        replaceHome ->
            "“$serviceName” is on in $accessibility, but Android isn't running it, so Home opens " +
                "the TV's own home screen. Turn it off and on again there; if it still doesn't run, restart the TV."
        autoTurnedOff -> "Switched off automatically: this launcher failed to start several times in a row."
        defaultHome.isDefault -> "Off: Home opens this launcher anyway, as the TV's default home app."
        serviceOn ->
            "Off. “$serviceName” is still on in $accessibility but does nothing; you can turn it off there."
        else -> "Off: Home opens the TV's own home screen."
    }

    TopDialog(
        title = "HomeBoard settings",
        onDismiss = onDismiss,
        width = 760.dp,
        tabs = listOf(
            DialogTab("Launcher", selected = tab == SettingsTab.Launcher) { tab = SettingsTab.Launcher },
            DialogTab("Appearance", selected = tab == SettingsTab.Appearance) { tab = SettingsTab.Appearance },
            DialogTab("Advanced", selected = tab == SettingsTab.Advanced) { tab = SettingsTab.Advanced },
        ),
        buttons = listOf(DialogButton("Restart app") { context.restartApp() }),
        contentFocus = { items.current(itemKeys) },
        hint = if (tab == SettingsTab.Appearance) {
            "OK toggles a row on or off · ↑ and ↓ change row order · Extra enabled rows wait below"
        } else {
            null
        },
    ) {
        LaunchedEffect(Unit) { toggle.requestFocus() }
        when (tab) {
            SettingsTab.Advanced -> {
                LauncherAdvancedSettings(
                    firstModifier = Modifier.focusRequester(advancedOption).then(items.row("hours-")).ringToTop(right = false),
                    lastModifier = items.row("hours+").ringToTop(left = false),
                )
            }
            SettingsTab.Appearance -> {
                AppearanceSettingsContent(
                    homeLayout = homeLayout,
                    normalizedRows = normalizedRows,
                    onHomeLayoutChange = onHomeLayoutChange,
                    fontScale = fontScale,
                    onFontScaleChange = onFontScaleChange,
                    fontColor = fontColor,
                    onFontColorChange = onFontColorChange,
                    blackBackground = blackBackground,
                    onBlackBackgroundChange = onBlackBackgroundChange,
                    items = items,
                )
            }
            SettingsTab.Launcher -> {
                DefaultHomeOption(
                    state = defaultHome,
                    onStateChange = { defaultHome = it },
                    modifier = Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp).focusRequester(toggle).then(items.row("default")).ringToTop(),
                )
                MenuDivider()
                HomeOption(
                    title = "Catch the Home button",
                    description = "Opens at once. May stop the volume from changing continuously while you hold a volume button.",
                    checked = catchHomeKey,
                    onClick = {
                        if (catchHomeKey) onCatchHomeKeyChange(false) else turnOn { onCatchHomeKeyChange(true) }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp).then(items.row("catch")).ringToTop(),
                )
                HomeOption(
                    title = "Reopen after the TV's home screen",
                    description = "Also works when leaving an app or after a restart. The TV's home screen shows first, for several seconds on some TVs.",
                    checked = reopenAfterHome,
                    onClick = {
                        if (reopenAfterHome) onReopenAfterHomeChange(false) else turnOn { onReopenAfterHomeChange(true) }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp).then(items.row("reopen")).ringToTop(),
                )
                if (replaceHome) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val ok = serviceOn && running
                        Box(Modifier.size(10.dp).background(if (ok) RunningColor else ErrorColor, CircleShape))
                        Text(
                            when {
                                !serviceOn -> "Accessibility helper: turned off"
                                running -> "Home button helper: running"
                                else -> "Home button helper: not running"
                            },
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
                Text(status, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                Button(
                    onClick = { context.openSystemSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) },
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp).then(items.row("accessibility")).ringToTop(),
                ) {
                    Text(if (accessibilityScreen) "Open Accessibility settings" else "Open TV settings")
                }
                MenuDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = onExport, modifier = items.row("export").ringToTop(right = false)) { Text("Export settings") }
                    OutlinedButton(onClick = onImport, modifier = items.row("import").ringToTop(left = false)) { Text("Import settings") }
                    Spacer(Modifier.weight(1f))
                    BuildInfo()
                }
            }
        }
    }

    pendingOption?.let { option ->
        HomeOverrideConsentDialog(
            onAccept = {
                prefs.homeOverrideAccepted = true
                pendingOption = null
                option()
            },
            onDecline = { pendingOption = null },
        )
    }
}

@Composable
private fun TopDialogScope.AppearanceSettingsContent(
    homeLayout: HomeLayoutConfig,
    normalizedRows: List<HomeRowKind>,
    onHomeLayoutChange: (HomeLayoutConfig) -> Unit,
    fontScale: FontScalePreset,
    onFontScaleChange: (FontScalePreset) -> Unit,
    fontColor: FontColorPreset,
    onFontColorChange: (FontColorPreset) -> Unit,
    blackBackground: Boolean,
    onBlackBackgroundChange: (Boolean) -> Unit,
    items: ListFocus,
) {
    // 1. Camera / Home Assistant panel split
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Camera / Home Assistant", style = MaterialTheme.typography.titleSmall)
            Text("Panel width proportions on Home", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        PanelSplit.entries.forEachIndexed { index, split ->
            val selected = homeLayout.panelSplit == split
            OutlinedButton(
                onClick = { onHomeLayoutChange(homeLayout.copy(panelSplit = split)) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = items.row("split:${split.key}")
                    .focusProperties { down = items.requester("vis:${homeLayout.clampedVisibleRows}") }
                    .ringToTop(
                        left = index == 0,
                        right = index == PanelSplit.entries.lastIndex,
                    ),
            ) {
                Text(if (selected) "✓ ${split.label}" else split.label)
            }
        }
    }

    MenuDivider()

    // 2. Number of visible rows on Home screen
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Rows on Home screen", style = MaterialTheme.typography.titleSmall)
            Text("Any extra enabled rows stay hidden below", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val counts = (MIN_VISIBLE_HOME_ROWS..MAX_VISIBLE_HOME_ROWS).toList()
        val firstRowKey = "row:${normalizedRows.first().key}"
        counts.forEachIndexed { index, count ->
            val selected = homeLayout.clampedVisibleRows == count
            OutlinedButton(
                onClick = { onHomeLayoutChange(homeLayout.copy(visibleRows = count)) },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = items.row("vis:$count")
                    .focusProperties { down = items.requester(firstRowKey) }
                    .ringToTop(
                        left = index == 0,
                        right = index == counts.lastIndex,
                    ),
            ) {
                Text(if (selected) "✓ $count" else "$count")
            }
        }
    }

    // 3. Purpose, enablement, and top-to-bottom order of each row
    Text(
        "Home rows (purpose & order)",
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 2.dp),
    )
    normalizedRows.forEachIndexed { index, kind ->
        val enabled = kind in homeLayout.enabledRows
        val canMoveUp = index > 0
        val canMoveDown = index < normalizedRows.lastIndex
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ListItem(
                selected = false,
                onClick = { onHomeLayoutChange(homeLayout.toggleRow(kind)) },
                leadingContent = { MdiIcon(kind.icon, size = 20.dp) },
                headlineContent = { Text(kind.label) },
                supportingContent = { Text(homeLayout.placementLabel(kind)) },
                trailingContent = {
                    Switch(
                        checked = enabled,
                        onCheckedChange = null,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = SwitchOnTrack,
                            checkedBorderColor = SwitchOnTrack,
                            uncheckedThumbColor = SwitchOff,
                            uncheckedTrackColor = Color.Transparent,
                            uncheckedBorderColor = SwitchOff,
                        ),
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .then(items.row("row:${kind.key}"))
                    .ringToTop(left = true, right = !canMoveUp && !canMoveDown),
            )
            OutlinedButton(
                onClick = { onHomeLayoutChange(homeLayout.moveRow(kind, -1)) },
                enabled = canMoveUp,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = (if (canMoveUp) items.row("up:${kind.key}") else Modifier)
                    .ringToTop(left = false, right = !canMoveDown),
            ) {
                Text("↑")
            }
            OutlinedButton(
                onClick = { onHomeLayoutChange(homeLayout.moveRow(kind, 1)) },
                enabled = canMoveDown,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = (if (canMoveDown) items.row("down:${kind.key}") else Modifier)
                    .ringToTop(left = false, right = true),
            ) {
                Text("↓")
            }
        }
    }

    MenuDivider()

    // 4. Font size presets
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Font size", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        FontScalePreset.entries.forEachIndexed { index, preset ->
            val selected = fontScale == preset
            OutlinedButton(
                onClick = { onFontScaleChange(preset) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = items.row("scale:${preset.key}").ringToTop(
                    left = index == 0,
                    right = index == FontScalePreset.entries.lastIndex,
                ),
            ) {
                Text(if (selected) "✓ ${preset.label}" else preset.label)
            }
        }
    }

    // 5. Font color presets (2 balanced rows of 3 so labels never clip at Extra Large font scale)
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Text("Font color", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 6.dp))
        FontColorPreset.entries.chunked(3).forEach { rowPresets ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                rowPresets.forEachIndexed { index, preset ->
                    val selected = fontColor == preset
                    OutlinedButton(
                        onClick = { onFontColorChange(preset) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .then(items.row("color:${preset.key}"))
                            .ringToTop(left = index == 0, right = index == rowPresets.lastIndex),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(10.dp).background(preset.color, CircleShape))
                            Text(if (selected) "✓ ${preset.label}" else preset.label, maxLines = 1)
                        }
                    }
                }
            }
        }
    }

    MenuDivider()

    // 6. Screen background
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Background", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { onBlackBackgroundChange(false) }, modifier = items.row("gray").ringToTop(right = false)) {
            Text(if (blackBackground) "Gray" else "✓ Gray")
        }
        OutlinedButton(onClick = { onBlackBackgroundChange(true) }, modifier = items.row("black").ringToTop(left = false)) {
            Text(if (blackBackground) "✓ Black" else "Black")
        }
    }
}

/** The version and build number, and the date and time of the build: three small lines, as tall as a button */
@Composable
private fun BuildInfo() {
    val context = LocalContext.current
    val built = remember { Date(BuildConfig.BUILD_TIME) }
    Column(horizontalAlignment = Alignment.End) {
        listOf(
            "Version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
            DateFormat.getMediumDateFormat(context).format(built),
            DateFormat.getTimeFormat(context).format(built),
        ).forEach {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The app's log: how many hours it keeps, and what they take up */
@Composable
private fun LauncherAdvancedSettings(
    firstModifier: Modifier,
    lastModifier: Modifier,
) {
    val context = LocalContext.current
    val prefs = remember { LauncherPrefs(context) }
    var hours by remember { mutableStateOf(prefs.logHoursKept) }
    var size by remember { mutableStateOf<Long?>(null) }

    fun setHours(value: Int) {
        hours = value.coerceIn(LOG_HOURS_MIN, LOG_HOURS_MAX)
        prefs.logHoursKept = hours
        AppLog.keepHours(hours)
    }

    LaunchedEffect(Unit) {
        while (true) {
            size = withContext(Dispatchers.IO) { AppLog.sizeBytes() }
            delay(LOG_SIZE_REFRESH_MS)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 12.dp, end = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Hours of log to keep", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.weight(1f))
        OutlinedButton(onClick = { setHours(hours - 1) }, modifier = firstModifier) { Text("−") }
        Text("$hours", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { setHours(hours + 1) }, modifier = lastModifier) { Text("+") }
    }
    Text(
        "Log size: ${size?.let { Formatter.formatShortFileSize(context, it) } ?: "…"}",
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(12.dp),
    )
}

/** Says what the accessibility service does, before either option that needs it is turned on. Declining leaves it off. */
@Composable
private fun HomeOverrideConsentDialog(onAccept: () -> Unit, onDecline: () -> Unit) {
    val serviceName = stringResource(R.string.home_override_label)
    val accept = remember { FocusRequester() }
    TopDialog(
        title = "Use the Accessibility service?",
        onDismiss = onDecline,
        buttons = listOf(DialogButton("Accept", primary = true, focus = accept, onClick = onAccept)),
    ) {
        Text(
            "To take over from the TV's home screen, this app uses Android's Accessibility service, “$serviceName”. " +
                "With these options on, it sees your remote's button presses and which app's window opens, " +
                "only to open this launcher when you press Home or the TV's home screen appears. " +
                "It reads nothing else on screen, and it doesn't save or send any of this anywhere.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(12.dp),
        )
        Text(
            "You'll also need to turn it on in the TV's Accessibility settings. You can turn it off at any time.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        LaunchedEffect(Unit) { accept.requestFocus() }
    }
}

/**
 * Starts the launcher over in a new process, which frees whatever it holds, e.g. stuck video decoders.
 * Killed rather than exited: exiting runs cleanup code, which a stuck thread could hold up.
 */
fun Context.restartApp() {
    startActivity(Intent.makeRestartActivityTask(ComponentName(this, MainActivity::class.java)))
    Process.killProcess(Process.myPid())
}

@Composable
fun HomeOption(title: String, description: String, checked: Boolean, onClick: () -> Unit, modifier: Modifier) {
    ListItem(
        selected = false,
        onClick = onClick,
        headlineContent = { Text(title) },
        supportingContent = { Text(description) },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = SwitchOnTrack,
                    checkedBorderColor = SwitchOnTrack,
                    uncheckedThumbColor = SwitchOff,
                    uncheckedTrackColor = Color.Transparent,
                    uncheckedBorderColor = SwitchOff,
                ),
            )
        },
        modifier = modifier,
    )
}

/** Whether the service is on in the TV's Accessibility settings; follows changes to the setting */
@Composable
private fun rememberHomeOverrideServiceOn(): Boolean {
    val context = LocalContext.current
    var on by remember { mutableStateOf(context.isHomeOverrideServiceOn()) }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                on = context.isHomeOverrideServiceOn()
            }
        }
        val setting = Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        context.contentResolver.registerContentObserver(setting, false, observer)
        on = context.isHomeOverrideServiceOn()
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return on
}

@Composable
fun HomeHelperWarning(replaceHome: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val serviceOn = rememberHomeOverrideServiceOn()
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(HELPER_START_GRACE_MS)
        settled = true
    }
    if (!replaceHome || !settled || (serviceOn && HomeOverrideService.running)) return
    TopBarWarning(
        if (serviceOn) "Helper not running" else "Helper turned off",
        onClick = onClick,
        modifier = modifier,
    )
}

private const val HELPER_START_GRACE_MS = 3_000L
private const val LOG_SIZE_REFRESH_MS = 5_000L

private val RunningColor = Color(0xFF7BD88F)
private val SwitchOnTrack = Color(0xFF5A595F)
private val SwitchOff = Color(0xFF8E8C92)
