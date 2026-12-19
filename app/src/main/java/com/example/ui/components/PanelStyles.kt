package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal val PanelShape = RoundedCornerShape(28.dp)

internal fun groupedShape(index: Int, count: Int, horizontal: Boolean = false): RoundedCornerShape {
    val start = if (index == 0) 22.dp else 5.dp
    val end = if (index == count - 1) 22.dp else 5.dp
    return if (horizontal) RoundedCornerShape(start, end, end, start)
    else RoundedCornerShape(start, start, end, end)
}

@Composable
internal fun PillSelector(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = colors.surfaceContainerHigh,
        contentColor = colors.onSurfaceVariant
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup().padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

@Composable
internal fun RowScope.PillOption(
    selected: Boolean,
    tag: String,
    onSelect: () -> Unit,
    content: @Composable RowScope.() -> Unit
) {
    val haptic = rememberControlFeedback()
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .weight(1f)
            .height(48.dp)
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.Tab) {
                haptic.tap()
                onSelect()
            }
            .testTag(tag),
        shape = CircleShape,
        color = if (selected) colors.primary else Color.Transparent,
        contentColor = if (selected) colors.onPrimary else LocalContentColor.current
    ) {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}
