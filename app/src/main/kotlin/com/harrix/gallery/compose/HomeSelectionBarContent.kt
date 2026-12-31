package com.harrix.gallery.compose

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.harrix.gallery.R

@Immutable
data class SelectionActionUi(
    val id: Int,
    val title: String,
    val iconRes: Int,
    val enabled: Boolean = true,
)

@Immutable
data class SelectionMenuActionUi(
    val id: Int,
    val title: String,
    val enabled: Boolean = true,
    val children: List<SelectionMenuActionUi> = emptyList(),
)

@Immutable
data class HomeSelectionBarUiState(
    val actions: List<SelectionActionUi> = emptyList(),
    val moreActions: List<SelectionMenuActionUi> = emptyList(),
    val showMore: Boolean = false,
)

@Composable
fun HomeSelectionBarContent(
    colors: HarrixColors,
    state: HomeSelectionBarUiState,
    onAction: (Int) -> Unit,
    onMoreAction: (Int) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 16.dp),
    ) {
        val shape = RoundedCornerShape(32.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = 14.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.35f),
                    spotColor = Color.Black.copy(alpha = 0.45f),
                )
                .clip(shape)
                .background(colors.selectionFill)
                .border(1.dp, colors.border, shape),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                state.actions.forEach { action ->
                    SelectionActionItem(
                        colors = colors,
                        title = action.title,
                        iconRes = action.iconRes,
                        enabled = action.enabled,
                        onClick = { onAction(action.id) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (state.showMore) {
                    MoreActionItem(
                        colors = colors,
                        moreActions = state.moreActions,
                        onMoreAction = onMoreAction,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun MoreActionItem(
    colors: HarrixColors,
    moreActions: List<SelectionMenuActionUi>,
    onMoreAction: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier.fillMaxHeight()) {
        SelectionActionItem(
            colors = colors,
            title = stringResource(R.string.more),
            iconRes = R.drawable.ic_three_dots_vector,
            enabled = true,
            onClick = { expanded = true },
            modifier = Modifier.fillMaxSize(),
        )
        val shape = RoundedCornerShape(24.dp)
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = colors.selectionFill,
            shape = shape,
            modifier = Modifier
                .widthIn(min = 232.dp, max = 340.dp)
                .border(1.dp, colors.border, shape),
        ) {
            moreActions.forEach { entry ->
                if (entry.children.isNotEmpty()) {
                    Text(
                        text = entry.title,
                        color = colors.textMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = ManropeFamily,
                        letterSpacing = 0.6.sp,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
                    )
                    entry.children.forEach { child ->
                        MoreMenuRow(
                            colors = colors,
                            entry = child,
                            indent = 12.dp,
                            onClick = {
                                expanded = false
                                onMoreAction(child.id)
                            },
                        )
                    }
                } else {
                    MoreMenuRow(
                        colors = colors,
                        entry = entry,
                        indent = 0.dp,
                        onClick = {
                            expanded = false
                            onMoreAction(entry.id)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun MoreMenuRow(
    colors: HarrixColors,
    entry: SelectionMenuActionUi,
    indent: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Text(
                text = entry.title,
                color = if (entry.enabled) colors.text else colors.text.copy(alpha = 0.38f),
                fontFamily = ManropeFamily,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = indent),
            )
        },
        enabled = entry.enabled,
        onClick = onClick,
    )
}

@Composable
private fun SelectionActionItem(
    colors: HarrixColors,
    title: String,
    iconRes: Int,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentAlpha = if (enabled) 1f else 0.38f
    Box(
        modifier = modifier
            .fillMaxHeight()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(26.dp))
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = title, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(
                painter = painterResource(iconRes),
                contentDescription = null,
                colorFilter = ColorFilter.tint(colors.text.copy(alpha = contentAlpha)),
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = title,
                color = colors.text.copy(alpha = contentAlpha),
                fontSize = 10.5.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = ManropeFamily,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
            )
        }
    }
}
