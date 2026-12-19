package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.viewmodel.ControlTab
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One owner for tap, scrub and page settling. Fractional pages are previews, never commands. */
internal class ControlNavigation(
    val pager: PagerState,
    private val scope: CoroutineScope,
    private val feedback: ControlFeedback
) {
    private var transition: Job? = null
    private val entrance = Animatable(1f)
    private var direction = 1f
    private var origin = 0
    private var lastTick = 0
    var scrubbing by mutableStateOf(false)
        private set
    var destination by mutableStateOf<Int?>(null)
        private set

    val pageModifier = Modifier.graphicsLayer {
        val progress = entrance.value.coerceIn(0f, 1f)
        alpha = progress
        translationX = direction * (1f - progress) * 48.dp.toPx()
        scaleX = 0.96f + 0.04f * progress
        scaleY = scaleX
    }

    fun scrub(position: Float, reduceMotion: Boolean) {
        if (!scrubbing) {
            transition?.cancel()
            destination = null
            origin = pager.settledPage
            lastTick = origin
            scrubbing = true
            scope.launch { entrance.snapTo(1f) }
        }
        val page = position.roundToInt()
        if (lastTick != page) {
            feedback.tick()
            lastTick = page
        }
        // Lazy layout coalesces successive requests before the next measure pass.
        pager.requestScrollToPage(page, if (reduceMotion) 0f else position - page)
    }

    fun endScrub(cancelled: Boolean, reduceMotion: Boolean) {
        if (!scrubbing) return
        val target = if (cancelled) origin else lastTick
        scrubbing = false
        navigate(target, reduceMotion || cancelled, fromDrag = true)
    }

    fun navigate(target: Int, reduceMotion: Boolean, fromDrag: Boolean = false) {
        transition?.cancel()
        if (!fromDrag) feedback.tap()
        destination = target
        transition = scope.launch(start = CoroutineStart.LAZY) {
            try {
                entrance.snapTo(1f)
                val distance = target - pager.currentPage
                when {
                    reduceMotion -> pager.scrollToPage(target)
                    abs(distance) <= 1 -> pager.animateScrollToPage(
                        target, animationSpec = spring(dampingRatio = 1f, stiffness = 650f)
                    )
                    else -> {
                        direction = if (distance > 0) 1f else -1f
                        entrance.snapTo(0f)
                        pager.scrollToPage(target)
                        entrance.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 500f))
                    }
                }
            } finally {
                if (transition == coroutineContext[Job]) destination = null
            }
        }
        transition?.start()
    }
}

private data class DockItem(val label: String, val icon: ImageVector)

private val dockItems = mapOf(
    ControlTab.DRIVE to DockItem("行走", Icons.Rounded.Gamepad),
    ControlTab.GIMBAL to DockItem("云台", Icons.Rounded.RotateRight),
    ControlTab.LIFT to DockItem("升降", Icons.Rounded.Height),
    ControlTab.DIAGNOSTICS to DockItem("诊断", Icons.Rounded.Tune)
)

@Composable
internal fun ControlDock(
    navigation: ControlNavigation,
    reduceMotion: Boolean,
    activeTab: ControlTab?
) {
    val pager = navigation.pager
    val count = pager.pageCount
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val feedback = rememberControlFeedback()
    val swiping by pager.interactionSource.collectIsDraggedAsState()
    val selected = navigation.destination ?: pager.currentPage
    val direct = swiping || navigation.scrubbing
    val start = remember(pager) { Animatable(selected.toFloat()) }
    val end = remember(pager) { Animatable(selected + 1f) }

    LaunchedEffect(swiping) {
        if (swiping) {
            var previous = pager.currentPage
            snapshotFlow { pager.currentPage }.collect {
                if (it != previous) feedback.tick()
                previous = it
            }
        }
    }

    // The leading edge moves first. During direct manipulation both edges follow the finger.
    LaunchedEffect(selected, direct, reduceMotion) {
        if (reduceMotion || direct) {
            start.snapTo(selected.toFloat())
            end.snapTo(selected + 1f)
        } else {
            val forward = selected > start.value
            val lead = spring<Float>(1f, Spring.StiffnessMediumLow)
            val trail = spring<Float>(0.68f, Spring.StiffnessLow)
            launch { start.animateTo(selected.toFloat(), if (forward) trail else lead) }
            launch { end.animateTo(selected + 1f, if (forward) lead else trail) }
        }
    }

    val colors = MaterialTheme.colorScheme
    val paint = remember { Paint() }
    BoxWithConstraints(Modifier.widthIn(max = 400.dp).fillMaxWidth()) {
        val compact = maxWidth < 352.dp
        val showLabels = (maxWidth - 8.dp) / count >=
            32.dp + 32.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        Surface(
            shape = CircleShape,
            color = colors.surfaceContainer,
            contentColor = colors.onSurfaceVariant,
            shadowElevation = 3.dp,
            modifier = Modifier.fillMaxWidth().testTag("control_dock")
                .pointerInput(navigation, rtl, reduceMotion) {
                    val inset = 4.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(false, PointerEventPass.Initial)
                        var cancelled = true
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.singleOrNull()
                                if (change == null || change.id != down.id || change.isConsumed) {
                                    event.changes.forEach { it.consume() }
                                    break
                                }
                                val pos = change.position
                                val delta = pos - down.position
                                if (pos.y < -size.height || pos.y > size.height * 2f) {
                                    change.consume()
                                    break
                                }
                                if (navigation.scrubbing || abs(delta.x) > viewConfiguration.touchSlop) {
                                    change.consume()
                                    val x = if (rtl) size.width - pos.x else pos.x
                                    val slot = (x - inset) * count / (size.width - 2 * inset) - 0.5f
                                    navigation.scrub(slot.coerceIn(0f, count - 1f), reduceMotion)
                                }
                                if (!change.pressed) {
                                    cancelled = false
                                    break
                                }
                            }
                        } finally {
                            navigation.endScrub(cancelled, reduceMotion)
                        }
                    }
                }
        ) {
            Row(
                modifier = Modifier.padding(4.dp).clip(CircleShape).selectableGroup()
                    .drawWithContent {
                        val unit = size.width / count
                        val position = pager.currentPage + pager.currentPageOffsetFraction
                        val track = direct && !reduceMotion
                        val left = if (track) position else start.value
                        val right = if (track) position + 1f else end.value
                        val origin = Offset((if (rtl) count - right else left) * unit, 0f)
                        val extent = Size((right - left).coerceAtLeast(0f) * unit, size.height)
                        val corner = CornerRadius(size.height / 2)
                        drawRoundRect(colors.secondaryContainer, origin, extent, corner)
                        // Isolate the ink from the opaque toolbar on both software and GPU canvases.
                        val canvas = drawContext.canvas
                        canvas.saveLayer(Rect(Offset.Zero, size), paint)
                        drawContent()
                        drawRoundRect(colors.onSecondaryContainer, origin, extent, corner, blendMode = BlendMode.SrcIn)
                        canvas.restore()
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                ControlTab.entries.forEach { tab ->
                    val item = dockItems.getValue(tab)
                    val chosen = selected == tab.ordinal
                    Row(
                        Modifier.weight(1f).height(if (compact) 48.dp else 52.dp).clip(CircleShape)
                            .semantics(mergeDescendants = true) { contentDescription = item.label }
                            .selectable(selected = chosen, role = Role.Tab) {
                                navigation.navigate(tab.ordinal, reduceMotion)
                            }
                            .testTag("cockpit_tab_${tab.name.lowercase()}"),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DockIcon(tab, item, chosen, reduceMotion)
                        if (showLabels) {
                            val label: @Composable () -> Unit = {
                                Text(
                                    item.label,
                                    modifier = Modifier.clearAndSetSemantics { }.padding(start = if (compact) 4.dp else 8.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1
                                )
                            }
                            if (reduceMotion) {
                                if (chosen) label()
                            } else {
                                AnimatedVisibility(
                                    visible = chosen,
                                    enter = expandHorizontally(expandFrom = Alignment.Start) + fadeIn(tween(140)),
                                    exit = shrinkHorizontally(shrinkTowards = Alignment.Start) + fadeOut(tween(100))
                                ) { label() }
                            }
                        }
                        if (tab == activeTab) {
                            Box(Modifier.size(6.dp).background(colors.onSurfaceVariant, CircleShape)
                                .semantics { contentDescription = "运行中" })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DockIcon(
    tab: ControlTab,
    item: DockItem,
    selected: Boolean,
    reduceMotion: Boolean
) {
    val progress = remember { Animatable(1f) }
    var previous by remember { mutableStateOf(selected) }
    LaunchedEffect(selected, reduceMotion) {
        val play = selected && !previous && !reduceMotion
        previous = selected
        if (play) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(340))
        } else progress.snapTo(1f)
    }
    Icon(
        item.icon,
        contentDescription = null,
        modifier = Modifier.size(22.dp).graphicsLayer {
            val wave = sin(PI * progress.value).toFloat()
            when (tab) {
                ControlTab.DRIVE -> {
                    scaleX = 1f + 0.18f * wave
                    scaleY = scaleX
                }
                ControlTab.GIMBAL -> rotationZ = -70f * wave
                ControlTab.LIFT -> translationY = -4.dp.toPx() * wave
                ControlTab.DIAGNOSTICS -> rotationZ = 14f * sin(2 * PI * progress.value).toFloat()
            }
        }
    )
}
