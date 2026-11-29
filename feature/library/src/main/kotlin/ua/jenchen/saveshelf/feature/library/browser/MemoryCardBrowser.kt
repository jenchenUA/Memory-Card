package ua.jenchen.saveshelf.feature.library.browser

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.runtime.State
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ua.jenchen.saveshelf.core.model.LibraryEntry
import ua.jenchen.saveshelf.core.model.SyncStatus
import ua.jenchen.saveshelf.feature.library.ConsoleShelf
import ua.jenchen.saveshelf.feature.library.R
import ua.jenchen.saveshelf.feature.library.cardName
import ua.jenchen.saveshelf.feature.library.display.BrowserLayout
import ua.jenchen.saveshelf.feature.library.displayName
import ua.jenchen.saveshelf.feature.library.formatBytes
import ua.jenchen.saveshelf.feature.library.formatTime
import ua.jenchen.saveshelf.feature.library.media.MediaIcon
import ua.jenchen.saveshelf.feature.library.media.media
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Colours of the browser: deep blue space, cool light text. Our own palette, not a console's UI. */
object CardPalette {
    val SkyTop = Color(0xFF070B22)
    val SkyMid = Color(0xFF16245A)
    val SkyBottom = Color(0xFF0A0F2C)
    val Glow = Color(0xFF6E9BFF)
    val Text = Color(0xFFE8EEFF)
    val TextDim = Color(0xFF9AA8D6)
    val Section = Color(0xFF8FB4FF)
}

/**
 * The library as a memory card browser (design §10, reworked): saves float as 3D-ish media on a
 * deep-blue backdrop, grouped by console; the focused/selected one sways wider and glows, and its
 * details show in the panel at the top. Works with touch and with a gamepad / D-pad (focus = select).
 */
@Composable
fun MemoryCardBrowser(
    shelves: List<ConsoleShelf>,
    selectedId: String?,
    onSelect: (LibraryEntry) -> Unit,
    onOpen: (LibraryEntry) -> Unit,
    modifier: Modifier = Modifier,
    /** SIDE: details and [side] in a column on the left; GRID_ONLY: they are on the second screen. */
    layout: BrowserLayout = BrowserLayout.STACKED,
    side: @Composable ColumnScope.() -> Unit = {},
    /** Full-width items above the shelves (Drive card, sync summary…). */
    headerItems: List<@Composable () -> Unit> = emptyList(),
) {
    val entries = remember(shelves) { shelves.flatMap { s -> s.games.flatMap { it.entries } } }
    val selected = entries.firstOrNull { it.key == selectedId } ?: entries.firstOrNull()
    val phase = rememberInfiniteTransition(label = "float").animateFloat(
        0f, 1f, infiniteRepeatable(tween(9_000, easing = LinearEasing), RepeatMode.Restart), label = "phase",
    )
    val gridState = rememberLazyGridState()
    val gridFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val shelfEntries = remember(shelves) { shelves.map { s -> s.games.flatMap { it.entries } } }
    // Grid item index of every save: header items, then per shelf one title row and its saves.
    val gridIndex = remember(shelfEntries, headerItems.size) {
        buildMap {
            var i = headerItems.size
            shelfEntries.forEach { list -> i++; list.forEach { put(it.key, i++) } }
        }
    }

    /** Scrolls only when the save is not already comfortably visible. */
    suspend fun reveal(key: String, animate: Boolean) {
        val target = gridIndex[key] ?: return
        val info = gridState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == target }
        val fullyVisible = item != null && item.offset.y >= info.viewportStartOffset && item.offset.y + item.size.height <= info.viewportEndOffset
        if (fullyVisible) return
        val offset = -(info.viewportSize.height / 4)
        if (animate) gridState.animateScrollToItem(target, offset) else gridState.scrollToItem(target, offset)
    }

    // Gamepad (Odin3): the grid itself takes focus and moves the selection; start on the selected save.
    var started by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(selected != null) {
        if (!started && selected != null) {
            delay(150)
            reveal(selected.key, animate = false)
            runCatching { gridFocus.requestFocus() }
            started = true
        }
    }

    val grid: @Composable (Modifier) -> Unit = { gridModifier ->
        BoxWithConstraints(gridModifier) {
            // Same rule as GridCells.Adaptive(118.dp) with 6.dp spacing and 16.dp side padding.
            val columns = maxOf(1, ((maxWidth - 32.dp + 6.dp) / (118.dp + 6.dp)).toInt())
            val nav = remember(shelfEntries, columns) { GridNav(shelfEntries.map { it.size }, columns) }
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = 118.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .focusRequester(gridFocus)
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val current = selected ?: return@onPreviewKeyEvent false
                        val dir = when (event.key) {
                            Key.DirectionLeft -> GridNav.Dir.LEFT
                            Key.DirectionRight -> GridNav.Dir.RIGHT
                            Key.DirectionUp -> GridNav.Dir.UP
                            Key.DirectionDown -> GridNav.Dir.DOWN
                            Key.DirectionCenter, Key.Enter, Key.ButtonA -> { onOpen(current); return@onPreviewKeyEvent true }
                            else -> return@onPreviewKeyEvent false
                        }
                        val next = nav.move(entries.indexOf(current), dir)?.let(entries::getOrNull)
                            ?: return@onPreviewKeyEvent false // off the edge: let focus leave the grid
                        onSelect(next)
                        scope.launch { reveal(next.key, animate = true) }
                        true
                    }
                    .focusable(),
            ) {
                headerItems.forEach { content -> item(span = { GridItemSpan(maxLineSpan) }) { content() } }
                var index = 0
                shelves.forEachIndexed { s, shelf ->
                    val list = shelfEntries[s]
                    item(key = "h-${shelf.console}", span = { GridItemSpan(maxLineSpan) }) {
                        SectionHeader(shelf.console.displayName(), list.size)
                    }
                    val start = index
                    val severalPerGame = shelf.games.filter { it.entries.size > 1 }.flatMap { g -> g.entries.map { it.key } }.toSet()
                    items(list, key = { it.key }) { entry ->
                        SaveTile(
                            entry = entry,
                            variant = if (entry.key in severalPerGame) variantOf(entry) else null,
                            selected = entry.key == selected?.key,
                            phase = phase,
                            offset = (start + list.indexOf(entry)) * 0.13f,
                            onSelect = { onSelect(entry) },
                            onOpen = { onOpen(entry) },
                        )
                    }
                    index += list.size
                }
            }
        }
    }

    when (layout) {
        BrowserLayout.SIDE -> Row(modifier) {
            Column(Modifier.width(340.dp).fillMaxHeight().padding(start = 24.dp, end = 8.dp, top = 8.dp, bottom = 16.dp)) {
                SaveInfo(selected, Modifier.fillMaxWidth(), stacked = true)
                Spacer(Modifier.weight(1f))
                side()
            }
            grid(Modifier.weight(1f).fillMaxHeight())
        }
        BrowserLayout.STACKED -> Column(modifier) {
            SaveInfo(selected, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), stacked = false)
            grid(Modifier.fillMaxSize())
        }
        BrowserLayout.GRID_ONLY -> grid(modifier)
    }
}

@Composable
internal fun SaveInfo(entry: LibraryEntry?, modifier: Modifier, stacked: Boolean) {
    AnimatedContent(entry, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(180)) }, label = "info", modifier = modifier) { e ->
        Column(Modifier.heightIn(min = 72.dp), verticalArrangement = Arrangement.spacedBy(if (stacked) 4.dp else 0.dp)) {
            if (e == null) return@Column
            Text(
                e.game.title,
                color = CardPalette.Text,
                fontSize = if (stacked) 26.sp else 22.sp,
                lineHeight = if (stacked) 30.sp else 26.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = if (stacked) 3 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            val card = e.cardName()
            val slot = if (card != null) stringResource(R.string.card_slot, card) else e.unit.slotLabel ?: e.unit.relativePath.substringAfterLast('/').substringBeforeLast('.')
                .takeIf { it != e.game.title }
            val where = listOfNotNull(e.game.console.displayName(), e.unit.emulatorId, e.game.region)
            // A game on a memory card: its own size and date, not the whole card's.
            val what = e.cardSave?.let { listOf(formatBytes(it.sizeBytes), formatTime(it.modified)) }
                ?: listOf(formatBytes(e.unit.sizeBytes), formatTime(e.unit.lastModified))
            if (stacked) {
                Spacer(Modifier.height(4.dp))
                Text(where.joinToString("  ·  "), color = CardPalette.TextDim, fontSize = 14.sp)
                slot?.let { Text(it, color = CardPalette.TextDim, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                Text(what.joinToString("  ·  "), color = CardPalette.TextDim, fontSize = 14.sp)
                Text(statusText(e), color = CardPalette.Section, fontSize = 14.sp)
            } else {
                Text(
                    (where + listOfNotNull(slot)).joinToString("  ·  "),
                    color = CardPalette.TextDim,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text((what + statusText(e)).joinToString("  ·  "), color = CardPalette.TextDim, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, count: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title.uppercase(), color = CardPalette.Section, fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 2.sp)
        Text("  $count", color = CardPalette.TextDim, fontSize = 12.sp)
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier.weight(1f).height(1.dp)
                .background(Brush.horizontalGradient(listOf(CardPalette.Section.copy(alpha = 0.5f), Color.Transparent))),
        )
    }
}

@Composable
private fun SaveTile(
    entry: LibraryEntry,
    variant: String?,
    selected: Boolean,
    phase: State<Float>,
    offset: Float,
    onSelect: () -> Unit,
    onOpen: () -> Unit,
) {
    val emphasis by animateFloatAsState(if (selected) 1f else 0f, tween(260), label = "emphasis")
    val faded = !entry.unit.presentLocally
    Column(
        Modifier
            // Touch only: the grid handles the D-pad, so tiles never take focus themselves.
            .focusProperties { canFocus = false }
            .combinedClickable(onClick = { if (selected) onOpen() else onSelect() }, onLongClick = onOpen)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(width = 104.dp, height = 100.dp), contentAlignment = Alignment.Center) {
            // Soft glow under the selected medium.
            Box(
                Modifier.matchParentSize().drawBehind {
                    if (emphasis > 0f) {
                        drawOval(
                            Brush.radialGradient(
                                listOf(CardPalette.Glow.copy(alpha = 0.45f * emphasis), Color.Transparent),
                                center = Offset(size.width / 2, size.height * 0.9f),
                                radius = size.width * 0.55f,
                            ),
                            topLeft = Offset(0f, size.height * 0.7f),
                            size = Size(size.width, size.height * 0.4f),
                        )
                    }
                },
            )
            val kind = entry.game.console.media()
            // Fit the medium into an 80×84 dp box: wide ones by width, tall ones (keep cases) by height.
            val (w, h) = if (kind.aspect >= 1f) 80.dp to (80.dp / kind.aspect) else (84.dp * kind.aspect) to 84.dp
            MediaIcon(
                kind = kind,
                title = entry.game.title,
                seed = entry.game.gameKey,
                artUrl = entry.game.artUrl,
                modifier = Modifier
                    .size(w, h)
                    .graphicsLayer {
                        // Read the shared phase only here: the layer redraws, nothing recomposes.
                        val t = (phase.value + offset) * 2f * PI.toFloat()
                        val sway = 14f + 26f * emphasis
                        rotationY = sin(t) * sway
                        translationY = sin(t * 2f) * (2f + 3f * emphasis) * density
                        val s = 1f + 0.16f * emphasis
                        scaleX = s
                        scaleY = s
                        cameraDistance = 14f * density
                        alpha = if (faded) 0.35f else 1f
                    },
            )
            StatusBadge(entry, Modifier.align(Alignment.TopEnd))
        }
        Text(
            entry.game.title,
            color = if (selected) CardPalette.Text else CardPalette.TextDim,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        if (variant != null) {
            Text(
                variant,
                color = CardPalette.TextDim.copy(alpha = 0.8f),
                fontSize = 9.sp,
                lineHeight = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

/**
 * What tells several saves of one game apart: the slot, or the file name's tags
 * ("Mother 3 (Japan) [T-En … v1.3a]" → "(Japan) [T-En … v1.3a]").
 */
internal fun variantOf(entry: LibraryEntry): String {
    entry.cardName()?.let { return it } // the same game on two cards
    entry.unit.slotLabel?.let { return it }
    val stem = entry.unit.relativePath.substringAfterLast('/').substringBeforeLast('.')
    val tags = stem.indexOfFirst { it == '(' || it == '[' }
    return if (tags > 0) stem.substring(tags).trim() else stem
}

/**
 * The sync state as a small round badge. Vector icons, not text glyphs: a font places "✓" or "!" by
 * its own metrics, so they sat off-centre in the circle; an icon is drawn in the middle of its box.
 */
@Composable
private fun BoxScope.StatusBadge(entry: LibraryEntry, modifier: Modifier) {
    val (icon, color) = when {
        !entry.unit.presentLocally -> Icons.Rounded.Close to Color(0xFF6B7280)
        else -> when (entry.unit.status) {
            SyncStatus.SYNCED -> Icons.Rounded.Check to Color(0xFF34C77B)
            SyncStatus.LOCAL_AHEAD -> Icons.Rounded.ArrowUpward to Color(0xFF4C8DFF)
            SyncStatus.REMOTE_AHEAD -> Icons.Rounded.ArrowDownward to Color(0xFFF2B33D)
            SyncStatus.CONFLICT -> Icons.Rounded.PriorityHigh to Color(0xFFFF5C5C)
            SyncStatus.CLOUD_ONLY -> Icons.Rounded.Cloud to Color(0xFF8FB4FF)
            SyncStatus.UNSYNCED -> Icons.Rounded.Block to Color(0xFF7C86A8)
            SyncStatus.LOCAL_ONLY -> return
        }
    }
    Box(
        modifier.padding(4.dp).size(20.dp).background(color, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp)) }
}

@Composable
private fun statusText(e: LibraryEntry): String {
    val id = if (!e.unit.presentLocally) {
        R.string.status_missing
    } else {
        when (e.unit.status) {
            SyncStatus.SYNCED -> R.string.status_synced
            SyncStatus.LOCAL_AHEAD -> R.string.status_local_ahead
            SyncStatus.REMOTE_AHEAD -> R.string.status_remote_ahead
            SyncStatus.CONFLICT -> R.string.status_conflict
            SyncStatus.CLOUD_ONLY -> R.string.status_cloud_only
            SyncStatus.LOCAL_ONLY -> R.string.status_local_only
            SyncStatus.UNSYNCED -> R.string.status_unsynced
        }
    }
    return stringResource(id)
}

/** Deep-blue backdrop with two slowly drifting light clouds and a faint star field. */
@Composable
fun MemoryCardBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val drift = rememberInfiniteTransition(label = "sky").animateFloat(
        0f, 1f, infiniteRepeatable(tween(24_000, easing = LinearEasing), RepeatMode.Reverse), label = "drift",
    )
    val stars = remember { List(70) { Triple(Random.nextFloat(), Random.nextFloat(), 0.15f + Random.nextFloat() * 0.5f) } }
    Box(
        modifier.drawBehind {
            drawRect(Brush.verticalGradient(listOf(CardPalette.SkyTop, CardPalette.SkyMid, CardPalette.SkyBottom)))
            val d = drift.value
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0x553D6BFF), Color.Transparent),
                    center = Offset(size.width * (0.2f + 0.3f * d), size.height * 0.3f),
                    radius = size.maxDimension * 0.45f,
                ),
                radius = size.maxDimension * 0.45f,
                center = Offset(size.width * (0.2f + 0.3f * d), size.height * 0.3f),
            )
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0x3367E0FF), Color.Transparent),
                    center = Offset(size.width * (0.85f - 0.25f * d), size.height * 0.75f),
                    radius = size.maxDimension * 0.4f,
                ),
                radius = size.maxDimension * 0.4f,
                center = Offset(size.width * (0.85f - 0.25f * d), size.height * 0.75f),
            )
            stars.forEach { (x, y, a) ->
                drawCircle(Color.White.copy(alpha = a), radius = 1.2f * density, center = Offset(x * size.width, y * size.height))
            }
        },
        content = content,
    )
}
