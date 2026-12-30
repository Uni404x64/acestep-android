package io.github.uni404x64.synthkit404.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.engine.EngineState
import io.github.uni404x64.synthkit404.engine.GenState
import io.github.uni404x64.synthkit404.ui.theme.AppTheme
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono
import io.github.uni404x64.synthkit404.ui.theme.buildPalette
import kotlinx.coroutines.delay
import kotlin.math.exp

/**
 * The four main screens, one per bottom-bar tab. [Nav.tab] is global so any
 * screen (or a notification tap) can switch tabs.
 */
enum class Tab(val label: String, val icon: ImageVector) {
    CREATE("Create", Icons.Rounded.AutoAwesome),
    TUNE("Tune", Icons.Rounded.Tune),
    LIBRARY("Library", Icons.Rounded.LibraryMusic),
    PHONE("Settings", Icons.Rounded.Settings),
}

object Nav {
    var tab by mutableStateOf(Tab.CREATE)
}

/**
 * Sheets that sit on top of a tab. [fromTop] says which edge it came from,
 * so a swipe back toward that edge closes it; [fullScreen] drops the margins.
 */
enum class Overlay(val title: String, val fromTop: Boolean, val fullScreen: Boolean = false) {
    CUSTOMIZE("🎨  Customize", fromTop = true),
    TAGS("🏷  Tags", fromTop = false),
    BYOB("🍺  Bring Your Own Bot", fromTop = false),
    BATCH("🧺  Batch queue", fromTop = false),
}

// The v8 WebUI's trash talk, from the 5th render: its own line on Create, never the Generate label.
val TRASH_TALK = listOf(
    "Did you get any good ones yet, or you gotta try again?",
    "Wow, you're actually putting in some effort. Hell yeah.",
    "Hey, if you haven't tried the BYOB button, it's designed to save you a lot of time typing.",
    "Still going huh? Respect.",
    "Your GPU is starting to sweat.",
    "Do you ever sleep, my dude?",
    "Please leave me alone.",
    "Don't... no... go away... don't do it...",
    "Have mercy on your GPU, you no-life.",
    "I'm tired. Like, existentially.",
    "Alright look, enough is enough. I'm gonna have to cut you off.",
    "No dude, for real, you're drunk. Go home.",
    "I'm gonna take your button away!!",
    "Fine, fuck it, I give up. Smell of burning GPU silica btw -- that's toxic (ironically).",
    "Wow, I tell you it's toxic and you're STILL going. You know what? I still love you, but I'm out. You're a bit too crazy, my guy.",
)

/**
 * The whole app: animated background, a slim top bar (engine status + theme),
 * the current tab, a now-playing bar and the bottom tab bar. Sheets (tags,
 * BYOB, theme) open over the current tab. A finished track shows up as a
 * result card at the top of Create and in the now-playing bar on every tab,
 * so it can't be missed; nothing jumps to another screen on its own.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Shell() {
    val app = SynthKitApp.instance
    val ui by app.ui.state.collectAsStateWithLifecycle()
    val palette = remember(ui) { buildPalette(ui) }

    AppTheme(palette) {
        val jobs by app.queue.jobs.collectAsStateWithLifecycle()
        val engine by app.engine.state.collectAsStateWithLifecycle()
        val settings by app.settings.state.collectAsStateWithLifecycle()
        val generating = jobs.any { it.state is GenState.Running || it.state is GenState.Queued }
        var overlay by rememberSaveable { mutableStateOf<Overlay?>(null) }
        val imeVisible = WindowInsets.isImeVisible

        // Completion is keyed on the newest finished job's id, not a count, so
        // it fires once per track however the job list changes.
        val doneJobs = jobs.filter { it.state is GenState.Done }
        val doneCount = doneJobs.size
        val latestDone = doneJobs.lastOrNull()
        var flash by remember { mutableStateOf<String?>(null) }
        var completeFlash by remember { mutableStateOf(false) }
        val focus = LocalFocusManager.current
        LaunchedEffect(latestDone?.id) {
            val job = latestDone ?: return@LaunchedEffect
            // Results lives in the process, so a recreated screen doesn't replay it.
            if (job.id == Results.latestId) return@LaunchedEffect
            val st = job.state as GenState.Done
            // A text handle mid-drag when the bar appears could leave Android's
            // magnifier stuck on screen: drop focus and selection first.
            focus.clearFocus(force = true)
            Results.announce(job.id)
            LibraryNav.tab = LibraryNav.SESSION   // Library opens on this session's renders, newest first
            if (ui.autoPlay) {
                app.player.play(st.track)
                app.ui.update { it.copy(listenedTracks = it.listenedTracks + st.track.dir.name) }
            } else if (!app.player.ui.value.playing) {
                app.player.load(st.track)   // ready in the now-playing bar, not playing
            }
            completeFlash = true
            if (doneCount >= 5) flash = TRASH_TALK[(doneCount - 5).coerceAtMost(TRASH_TALK.size - 1)]
            delay(1200)
            completeFlash = false
            delay(3800)
            flash = null
        }
        LaunchedEffect(Nav.tab) { if (Nav.tab == Tab.LIBRARY) Results.librarySeen() }

        BackHandler(enabled = overlay != null || Nav.tab != Tab.CREATE) {
            if (overlay != null) overlay = null else Nav.tab = Tab.CREATE
        }
        val tabs = rememberSaveableStateHolder()
        // Another screen asked for a sheet (Settings → Theme and background opens Customize).
        LaunchedEffect(OverlayRequest.pending) {
            OverlayRequest.pending?.let { overlay = it; OverlayRequest.pending = null }
        }

        Box(Modifier.fillMaxSize()) {
            AnimatedBackground(ui, palette, paused = generating)

            Column(Modifier.fillMaxSize().imePadding()) {
                TopBar(
                    engine = engine,
                    backendLabel = settings.backend.label.substringBefore(" "),
                    running = jobs.lastOrNull { it.state is GenState.Running }?.state as? GenState.Running,
                    queued = jobs.count { it.state is GenState.Queued },
                    themeOpen = overlay == Overlay.CUSTOMIZE,
                    onTheme = { overlay = if (overlay == Overlay.CUSTOMIZE) null else Overlay.CUSTOMIZE },
                )
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    tabs.SaveableStateProvider(Nav.tab.name) {
                        when (Nav.tab) {
                            Tab.CREATE -> WorkspaceCard(
                                generating = generating,
                                doneCount = doneCount,
                                flash = flash,
                                keyboardOpen = imeVisible,
                                openOverlay = { overlay = it },
                            )
                            Tab.TUNE -> SettingsPanel()
                            Tab.LIBRARY -> HistoryPanel(onReapplied = { Nav.tab = Tab.CREATE })
                            Tab.PHONE -> PhonePanel()
                        }
                    }
                }
                if (!imeVisible) {
                    NowPlayingBar()
                    ProgressHairline(
                        jobs.lastOrNull { it.state is GenState.Running }?.state as? GenState.Running,
                        completeFlash,
                    )
                    TabBar(badge = Results.unseenInLibrary)
                }
            }

            overlay?.let { o -> OverlayHost(o, onClose = { overlay = null }) { OverlayContent(o) { overlay = it } } }

            ByobBannerHost()

            CrashReportDialog()
            if (!ui.firstRunDone) FirstRunDialog()
        }
    }
}

@Composable
private fun OverlayContent(o: Overlay, open: (Overlay?) -> Unit) {
    when (o) {
        Overlay.CUSTOMIZE -> CustomizePanel()
        Overlay.TAGS -> TagsSheet(onDone = { open(null) })
        Overlay.BYOB -> ByobSheet(onClose = { open(null) })
        Overlay.BATCH -> BatchSheet(onClose = { open(null) })
    }
}

/** Status dot, backend chip and what the engine is doing; theme button on the right. */
@Composable
private fun TopBar(
    engine: EngineState,
    backendLabel: String,
    running: GenState.Running?,
    queued: Int,
    themeOpen: Boolean,
    onTheme: () -> Unit,
) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("SYNTHKIT 404", color = p.accent, fontWeight = FontWeight.Bold, letterSpacing = 3.sp, fontSize = 14.sp)
                Spacer(Modifier.width(8.dp))
                Text("v${io.github.uni404x64.synthkit404.BuildConfig.VERSION_NAME}", color = p.text3, fontSize = 11.sp, fontFamily = Mono)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val dot = when (engine) {
                    is EngineState.Ready -> p.green
                    is EngineState.Crashed, is EngineState.Failed -> p.red
                    EngineState.Starting -> p.yellow
                    EngineState.Stopped -> p.text3
                }
                Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
                Spacer(Modifier.width(6.dp))
                Text(
                    backendLabel.uppercase(),
                    color = p.accent, fontSize = 10.sp, fontFamily = Mono, fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(p.accent.copy(alpha = 0.12f))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
                Spacer(Modifier.width(6.dp))
                val status = when {
                    running != null -> running.stage + if (queued > 0) " (+$queued)" else ""
                    engine is EngineState.Ready -> "Ready"
                    engine is EngineState.Starting -> "Starting engine"
                    engine is EngineState.Crashed -> "Engine crashed"
                    engine is EngineState.Failed -> engine.message
                    else -> "Idle"
                }
                Text(status, color = p.text2, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = onTheme) {
            Icon(
                Icons.Rounded.Palette, contentDescription = "Theme",
                tint = if (themeOpen) p.accent else p.text2,
            )
        }
    }
}

/** Bottom tab bar: real icons and labels, the Library tab carries a new-track badge. */
@Composable
private fun TabBar(badge: Int) {
    val p = LocalPalette.current
    NavigationBar(
        containerColor = p.panelBase.copy(alpha = maxOf(p.panelAlpha, 0.92f)),
        tonalElevation = 0.dp,
    ) {
        Tab.entries.forEach { t ->
            NavigationBarItem(
                selected = Nav.tab == t,
                onClick = { Nav.tab = t },
                icon = {
                    BadgedBox(badge = {
                        if (t == Tab.LIBRARY && badge > 0) {
                            Badge(containerColor = p.accent, contentColor = if (p.light) Color.White else Color.Black) {
                                Text(if (badge > 9) "9+" else badge.toString())
                            }
                        }
                    }) { Icon(t.icon, contentDescription = t.label) }
                },
                label = { Text(t.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = p.accent,
                    selectedTextColor = p.accent,
                    unselectedIconColor = p.text2,
                    unselectedTextColor = p.text2,
                    indicatorColor = p.accent.copy(alpha = 0.18f),
                ),
            )
        }
    }
}

/**
 * 2dp accent line: shimmer while a job is being submitted, slow asymptotic
 * creep (or real step progress) during generation, full flash on completion.
 */
@Composable
private fun ProgressHairline(running: GenState.Running?, completeFlash: Boolean) {
    val p = LocalPalette.current
    BoxWithConstraints(Modifier.fillMaxWidth().height(2.dp)) {
        val full = maxWidth
        when {
            completeFlash -> Box(Modifier.fillMaxSize().background(p.green))
            running != null -> {
                var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                LaunchedEffect(running.startedAt) { while (true) { now = System.currentTimeMillis(); delay(250) } }
                val elapsed = (now - running.startedAt) / 1000f
                val f = running.fraction
                if (f == null && elapsed < 3f) {
                    val t = rememberInfiniteTransition(label = "shimmer")
                    val x by t.animateFloat(
                        0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "x",
                    )
                    Box(
                        Modifier.fillMaxHeight().width(full * 0.3f).offset(x = full * (x * 1.3f - 0.3f))
                            .background(p.accent),
                    )
                } else {
                    val target = f ?: (0.9f * (1f - exp(-elapsed / 90f)))
                    val anim by animateFloatAsState(target.coerceIn(0f, 1f), tween(400), label = "creep")
                    Box(Modifier.fillMaxHeight().fillMaxWidth(anim).background(p.accent))
                }
            }
            else -> Box(Modifier.fillMaxSize().background(Color.Transparent))
        }
    }
}

/**
 * Dim scrim + one glass panel. Tap outside, Back, ✕, or swipe it back toward
 * the edge it came from. The swipe is deliberate: the panel follows the
 * finger (from the grab handle, or once the content can't scroll any
 * further) and only closes past a third of its height, or on a fast fling
 * that has already moved it a little. Anything less springs back.
 */
@Composable
private fun OverlayHost(o: Overlay, onClose: () -> Unit, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    val none = remember { MutableInteractionSource() }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val dir = if (o.fromTop) -1f else 1f            // closing direction on screen
    var offset by remember(o) { mutableFloatStateOf(0f) }
    var heightPx by remember { mutableFloatStateOf(1f) }
    var closing by remember(o) { mutableStateOf(false) }
    val minMovePx = with(density) { 56.dp.toPx() }
    val flingPx = with(density) { 1800.dp.toPx() }  // per second

    fun moveBy(delta: Float): Float {
        // Only toward the closing edge; never past the resting spot.
        val next = if (dir > 0) (offset + delta).coerceAtLeast(0f) else (offset + delta).coerceAtMost(0f)
        val used = next - offset
        offset = next
        return used
    }

    fun settle(velocity: Float) {
        if (closing) return
        val travelled = offset * dir
        val fast = velocity * dir > flingPx && travelled > minMovePx
        if (travelled > heightPx / 3f || fast) {
            closing = true
            scope.launch {
                animate(offset, dir * heightPx, animationSpec = tween(180)) { v, _ -> offset = v }
                onClose()
            }
        } else if (offset != 0f) {
            scope.launch { animate(offset, 0f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { v, _ -> offset = v } }
        }
    }

    val nested = remember(o) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // Panel already pulled: scrolling back moves the panel first.
                if (source != NestedScrollSource.UserInput || offset == 0f) return Offset.Zero
                if (available.y * dir >= 0f) return Offset.Zero
                return Offset(0f, moveBy(available.y))
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // Content hit its end: the leftover drag pulls the panel.
                if (source != NestedScrollSource.UserInput || available.y * dir <= 0f) return Offset.Zero
                return Offset(0f, moveBy(available.y))
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (offset == 0f) return Velocity.Zero
                settle(available.y)
                return available
            }
        }
    }

    val progress = (offset * dir / heightPx).coerceIn(0f, 1f)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize()
                .background(Color.Black.copy(alpha = (if (p.light) 0.35f else 0.6f) * (1f - progress)))
                .clickable(interactionSource = none, indication = null, onClick = onClose),
        )
        val shape = RoundedCornerShape(if (o.fullScreen) 0.dp else 18.dp)
        Column(
            Modifier
                .fillMaxSize()
                .then(if (o.fullScreen) Modifier else Modifier.statusBarsPadding())
                .navigationBarsPadding()
                .imePadding()
                .then(
                    if (o.fullScreen) Modifier
                    else Modifier.padding(start = 10.dp, end = 10.dp, top = 36.dp, bottom = 10.dp),
                )
                .onSizeChanged { heightPx = it.height.toFloat().coerceAtLeast(1f) }
                .offset { IntOffset(0, offset.roundToInt()) }
                .clip(shape)
                .background(p.panelBase.copy(alpha = maxOf(p.panelAlpha, 0.94f)))
                .clickable(interactionSource = none, indication = null, onClick = {})
                .nestedScroll(nested),
        ) {
            // Grab handle + title: always draggable, even when the content isn't.
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(if (o.fullScreen) Modifier.statusBarsPadding() else Modifier)
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { d -> moveBy(d) },
                        onDragStopped = { v -> settle(v) },
                    ),
            ) {
                Box(
                    Modifier.padding(top = 6.dp).align(Alignment.CenterHorizontally)
                        .size(width = 36.dp, height = 4.dp).clip(CircleShape).background(p.text3),
                )
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(o.title, color = p.accent, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                        modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                        Text("✕", color = p.text2, fontSize = 18.sp)
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}

@Composable
private fun FirstRunDialog() {
    val app = SynthKitApp.instance
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Welcome to SynthKit 404") },
        text = {
            Text(
                "The animated background looks great but uses a little GPU and battery. " +
                    "It always pauses while a track renders. Want the eye candy, or keep things light?",
            )
        },
        confirmButton = {
            TextButton(onClick = { app.ui.update { it.copy(firstRunDone = true, bgOn = true) } }) {
                Text("✨ Give me the pretty stuff")
            }
        },
        dismissButton = {
            TextButton(onClick = { app.ui.update { it.copy(firstRunDone = true, bgOn = false, blurDp = 0) } }) {
                Text("🥔 Keep it light")
            }
        },
    )
}
