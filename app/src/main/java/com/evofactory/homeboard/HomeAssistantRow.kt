package com.evofactory.homeboard

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

private val ActiveStates = setOf("on", "open", "opening", "unlocked", "playing", "heat", "cool", "heat_cool", "active", "home")

/**
 * Horizontal Home screen row showing the user's selected Home Assistant entities and actions as
 * 16:9 cards matching the height and scroll behavior of the Apps, Continue Watching, and Clips rows.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeAssistantRow(
    connection: HaConnection,
    homeAssistantSet: Boolean,
    entityIds: List<String>,
    rowFocus: FocusRequester,
    firstCardFocus: FocusRequester,
    upFocus: (slot: Int) -> FocusRequester,
    downFocus: FocusRequester,
    onActiveChange: (Boolean) -> Unit,
    onSetUp: () -> Unit,
    onOpenAssistantTab: () -> Unit,
    onLeave: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    ScrollBackOnHomePress(listState)
    val metrics = LocalHomeRowMetrics.current
    var focusedKey by remember { mutableStateOf<String?>(null) }

    val active = focusedKey != null
    LaunchedEffect(active) { onActiveChange(active) }

    if (!homeAssistantSet || entityIds.isEmpty()) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val cardWidth = metrics.tileWidth(maxWidth)
            LazyRow(
                state = listState,
                modifier = Modifier
                    .focusRequester(rowFocus)
                    .focusRestorer()
                    .onPreviewKeyEvent { event ->
                        if (event.key != Key.Back && event.key != Key.Escape) return@onPreviewKeyEvent false
                        if (event.type == KeyEventType.KeyUp) onLeave()
                        true
                    },
                contentPadding = PaddingValues(horizontal = EdgePadding, vertical = metrics.tileGrowRoom),
                horizontalArrangement = Arrangement.spacedBy(metrics.tileSpacing),
            ) {
                item(key = "ha-setup") {
                    HaSetupRowCard(
                        width = cardWidth,
                        label = if (!homeAssistantSet) "Set up Home Assistant" else "Choose entities",
                        onClick = onSetUp,
                        modifier = Modifier
                            .focusRequester(firstCardFocus)
                            .focusProperties {
                                up = upFocus(0)
                                down = downFocus
                                left = FocusRequester.Cancel
                                right = FocusRequester.Cancel
                            }
                            .onFocusChanged { state ->
                                if (state.hasFocus) focusedKey = "ha-setup"
                                else if (focusedKey == "ha-setup") focusedKey = null
                            },
                    )
                }
            }
        }
        return
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val cardWidth = metrics.tileWidth(maxWidth)
        val firstPositionPx = with(LocalDensity.current) {
            (EdgePadding + (cardWidth + metrics.tileSpacing) * metrics.focusSlot).toPx()
        }
        val lastPositionPx = with(LocalDensity.current) {
            (EdgePadding + (cardWidth + metrics.tileSpacing) * metrics.lastFocusSlot).toPx()
        }
        val scrollSpec = remember(firstPositionPx, lastPositionPx) { scrollOutsideOf(firstPositionPx, lastPositionPx) }

        CompositionLocalProvider(LocalBringIntoViewSpec provides scrollSpec) {
            LazyRow(
                state = listState,
                modifier = Modifier
                    .focusRequester(rowFocus)
                    .focusRestorer()
                    .onPreviewKeyEvent { event ->
                        if (event.key != Key.Back && event.key != Key.Escape) return@onPreviewKeyEvent false
                        if (event.type == KeyEventType.KeyUp) onLeave()
                        true
                    },
                contentPadding = PaddingValues(horizontal = EdgePadding, vertical = metrics.tileGrowRoom),
                horizontalArrangement = Arrangement.spacedBy(metrics.tileSpacing),
            ) {
                itemsIndexed(entityIds, key = { _, id -> id }) { index, id ->
                    val entity = connection.entities[id]
                    val running = connection.runningAction == id
                    HaEntityRowCard(
                        id = id,
                        entity = entity,
                        running = running,
                        width = cardWidth,
                        onClick = {
                            when {
                                isHaAction(id) -> connection.runAction(id, scope, context)
                                isHaToggle(id) -> connection.toggle(id, scope, context)
                                else -> onOpenAssistantTab()
                            }
                        },
                        modifier = Modifier
                            .then(if (index == 0) Modifier.focusRequester(firstCardFocus) else Modifier)
                            .focusProperties {
                                up = upFocus(listState.slotOnScreen(id))
                                down = downFocus
                                if (index == 0) left = FocusRequester.Cancel
                                if (index == entityIds.lastIndex) right = FocusRequester.Cancel
                            }
                            .onFocusChanged { state ->
                                if (state.hasFocus) focusedKey = id
                                else if (focusedKey == id) focusedKey = null
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun HaEntityRowCard(
    id: String,
    entity: HaEntity?,
    running: Boolean,
    width: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val domain = id.substringBefore('.')
    val fallbackIcon = defaultHaIcon(domain, entity?.deviceClass, entity?.state.orEmpty())
    val iconName = entity?.icon ?: fallbackIcon
    val isActive = entity?.state?.lowercase() in ActiveStates || running
    val title = entity?.name ?: id.substringAfter('.').replace('_', ' ').replaceFirstChar { it.uppercase() }
    val valueText = when {
        running -> "Running…"
        isHaAction(id) -> entity?.area ?: "Run"
        entity != null -> entity.reading
        else -> "—"
    }

    Card(
        onClick = onClick,
        colors = CardDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = modifier
            .width(width)
            .aspectRatio(16f / 9f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MdiIcon(
                    iconName,
                    fallback = fallbackIcon,
                    size = 20.dp,
                    color = if (isActive) SwitchOn else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (isActive) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(SwitchOn, CircleShape),
                    )
                } else if (entity != null && !entity.area.isNullOrBlank() && !isHaAction(id)) {
                    Text(
                        entity.area,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                valueText,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = if (isActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HaSetupRowCard(
    width: Dp,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = modifier
            .width(width)
            .aspectRatio(16f / 9f),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            MdiIcon("mdi:home-assistant", size = 24.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}
