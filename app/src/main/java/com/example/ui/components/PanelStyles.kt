package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalReducedMotion

internal val PanelShape = RoundedCornerShape(28.dp)

internal fun groupedShape(index: Int, count: Int, horizontal: Boolean = false): RoundedCornerShape {
    val start = if (index == 0) 28.dp else 4.dp
    val end = if (index == count - 1) 28.dp else 4.dp
    return if (horizontal) RoundedCornerShape(start, end, end, start)
    else RoundedCornerShape(start, start, end, end)
}

@Composable
internal fun ChoiceRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().selectableGroup().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        content = content
    )
}

@Composable
internal fun RowScope.ControlChoice(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showCheck: Boolean = true
) {
    val feedback = rememberControlFeedback()
    val colors = MaterialTheme.colorScheme
    val calm = LocalReducedMotion.current
    val corner by animateDpAsState(
        if (selected) 28.dp else 16.dp,
        if (calm) snap() else spring(dampingRatio = 0.85f, stiffness = 850f),
        label = "choiceShape"
    )
    val background by animateColorAsState(
        if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
        if (calm) snap() else tween(150), label = "choiceFill"
    )
    val foreground by animateColorAsState(
        if (selected) colors.onPrimaryContainer else colors.onSurface,
        if (calm) snap() else tween(150), label = "choiceInk"
    )
    val color = if (enabled) foreground else foreground.copy(alpha = 0.55f)
    Row(
        modifier = modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
            .clip(RoundedCornerShape(corner)).background(background)
            .selectable(selected, enabled = enabled, role = Role.RadioButton) {
                if (!selected) {
                    feedback.tick()
                    onSelect()
                }
            }.padding(horizontal = 3.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally)
    ) {
        if (selected && showCheck) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        }
        Text(
            text = label,
            color = color,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

@Composable
internal fun QuickTile(
    title: String,
    description: String,
    icon: ImageVector,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val feedback = rememberControlFeedback()
    val calm = LocalReducedMotion.current
    val colors = MaterialTheme.colorScheme
    val radius by animateDpAsState(
        if (checked) 36.dp else 20.dp,
        if (calm) snap() else spring(0.8f, 460f), label = "tileRadius"
    )
    val background by animateColorAsState(
        if (checked) colors.primary else colors.surfaceContainerHigh,
        if (calm) snap() else tween(200), label = "tileBackground"
    )
    val ink by animateColorAsState(
        if (checked) colors.onPrimary else colors.onSurface,
        if (calm) snap() else tween(200), label = "tileContent"
    )
    val scale = remember { Animatable(1f) }
    var previous by remember { mutableStateOf(checked) }
    LaunchedEffect(checked, calm) {
        val changed = previous != checked
        previous = checked
        if (!calm && changed) {
            scale.snapTo(0.6f)
            scale.animateTo(1f, spring(0.72f, 850f))
        } else scale.snapTo(1f)
    }
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 76.dp)
            .clip(RoundedCornerShape(radius)).background(background)
            .toggleable(value = checked, role = Role.Switch) {
                feedback.tick()
                onToggle(it)
            }.padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(24.dp).graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        })
        Column(Modifier.weight(1f)) {
            Text(title, color = ink, style = MaterialTheme.typography.titleMedium)
            Text(description, color = ink, style = MaterialTheme.typography.bodySmall)
        }
        Switch(
            checked = checked, onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = colors.onPrimary, checkedThumbColor = colors.primary)
        )
    }
}

/** The hit area belongs to the parent. Only the shape rotates, never the glyph. */
@Composable
internal fun StateMark(
    source: InteractionSource,
    icon: ImageVector,
    background: Color,
    foreground: Color,
    busy: Boolean = false
) {
    val pressed by source.collectIsPressedAsState()
    val calm = LocalReducedMotion.current
    val progress by animateFloatAsState(
        if (pressed && !calm) 1f else 0f,
        if (calm) snap() else spring(0.85f, 850f), label = "statePress"
    )
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(40.dp).graphicsLayer {
            val t = progress.coerceIn(0f, 1f)
            rotationZ = 45f * t
            shape = RoundedCornerShape((12f + 8f * t).dp)
            clip = true
        }.background(background))
        if (busy && !calm) {
            CircularProgressIndicator(Modifier.size(20.dp), color = foreground, strokeWidth = 2.dp)
        } else {
            Icon(icon, contentDescription = null, tint = foreground, modifier = Modifier.size(22.dp))
        }
    }
}
