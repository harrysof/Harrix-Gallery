package com.harrix.gallery.compose

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import com.harrix.gallery.R

@Immutable
data class HomeMenuAction(
    val id: Int,
    val title: String,
    val iconRes: Int,
    val enabled: Boolean = true,
)

@Immutable
data class HomeTopBarMenuState(
    val showSearch: Boolean = true,
    val directActions: List<HomeMenuAction> = emptyList(),
    val overflowActions: List<HomeMenuAction> = emptyList(),
)

@Composable
fun HomeTopBarContent(
    colors: HarrixColors,
    collapseFraction: Float,
    isSelectionMode: Boolean,
    selectionCount: Int,
    selectionAllSelected: Boolean,
    selectionCanSelectAll: Boolean,
    isSearchOpen: Boolean,
    query: String,
    hint: String,
    menuState: HomeTopBarMenuState,
    focusRequestKey: Int,
    onQueryChange: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onSelectionClose: () -> Unit,
    onSelectionToggleAll: () -> Unit,
    onAction: (Int) -> Unit,
    onMoreAction: (Int) -> Unit,
) {
    if (isSelectionMode) {
        SelectionTopHeader(
            colors = colors,
            count = selectionCount,
            allSelected = selectionAllSelected,
            canSelectAll = selectionCanSelectAll,
            onClose = onSelectionClose,
            onToggleAll = onSelectionToggleAll,
        )
        return
    }

    val collapse = collapseFraction.coerceIn(0f, 1f)
    val topPadding = lerp(12.dp, 6.dp, collapse)
    val bottomPadding = lerp(12.dp, 8.dp, collapse)
    val titleRowHeight = lerp(72.dp, 48.dp, collapse)
    val titleGap = lerp(8.dp, 6.dp, collapse)
    val titleSize = (32f + (20f - 32f) * collapse).sp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topPadding, bottom = bottomPadding),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(titleRowHeight)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.home_title),
                color = colors.text,
                fontSize = titleSize,
                lineHeight = (titleSize.value * 1.12f).sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.6f + 0.3f * collapse).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                menuState.directActions.forEach { action ->
                    RoundTopBarButton(
                        colors = colors,
                        iconRes = action.iconRes,
                        contentDescription = action.title,
                        enabled = action.enabled,
                        onClick = { onAction(action.id) },
                    )
                }
                if (menuState.overflowActions.isNotEmpty()) {
                    OverflowButton(
                        colors = colors,
                        actions = menuState.overflowActions,
                        onAction = onMoreAction,
                    )
                }
            }
        }

        if (menuState.showSearch) {
            Spacer(modifier = Modifier.height(titleGap))
            SearchPill(
                colors = colors,
                isSearchOpen = isSearchOpen,
                query = query,
                hint = hint,
                focusRequestKey = focusRequestKey,
                onQueryChange = onQueryChange,
                onOpenSearch = onOpenSearch,
                onCloseSearch = onCloseSearch,
            )
        }
    }
}

@Composable
private fun SelectionTopHeader(
    colors: HarrixColors,
    count: Int,
    allSelected: Boolean,
    canSelectAll: Boolean,
    onClose: () -> Unit,
    onToggleAll: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)
            .height(64.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundTopBarButton(
            colors = colors,
            iconRes = R.drawable.ic_cross_vector,
            contentDescription = stringResource(org.fossify.commons.R.string.close),
            onClick = onClose,
        )
        Text(
            text = pluralStringResource(R.plurals.selection_count, count, count),
            color = colors.text,
            fontSize = 24.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        )
        if (canSelectAll) {
            Box(
                modifier = Modifier
                    .height(40.dp)
                    .clip(CircleShape)
                    .background(colors.actionFill)
                    .border(1.dp, colors.border, CircleShape)
                    .clickable(role = Role.Button, onClick = onToggleAll)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(
                        if (allSelected) R.string.selection_deselect_all else R.string.selection_select_all
                    ),
                    color = colors.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = ManropeFamily,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun RoundTopBarButton(
    colors: HarrixColors,
    iconRes: Int,
    contentDescription: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(colors.actionFill)
            .border(1.dp, colors.border, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            colorFilter = ColorFilter.tint(if (enabled) colors.text else colors.text.copy(alpha = 0.38f)),
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun OverflowButton(
    colors: HarrixColors,
    actions: List<HomeMenuAction>,
    onAction: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        RoundTopBarButton(
            colors = colors,
            iconRes = R.drawable.ic_three_dots_vector,
            contentDescription = stringResource(R.string.more),
            onClick = { expanded = true },
        )
        val menuShape = RoundedCornerShape(24.dp)
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = colors.surfaceHigh.copy(alpha = 0.92f),
            shape = menuShape,
            modifier = Modifier
                .widthIn(min = 240.dp)
                .border(1.dp, colors.border, menuShape),
        ) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = action.title,
                            color = if (action.enabled) colors.text else colors.text.copy(alpha = 0.38f),
                            fontFamily = ManropeFamily,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    },
                    enabled = action.enabled,
                    onClick = {
                        expanded = false
                        onAction(action.id)
                    },
                )
            }
        }
    }
}

@Composable
private fun SearchPill(
    colors: HarrixColors,
    isSearchOpen: Boolean,
    query: String,
    hint: String,
    focusRequestKey: Int,
    onQueryChange: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
) {
    val shape = RoundedCornerShape(28.dp)
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val layoutDirection = LocalLayoutDirection.current

    LaunchedEffect(focusRequestKey, isSearchOpen) {
        if (isSearchOpen) {
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
        } else {
            focusManager.clearFocus(force = true)
            keyboard?.hide()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(56.dp)
            .clip(shape)
            .background(colors.searchFill)
            .border(1.dp, colors.border, shape),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = if (isSearchOpen) 4.dp else 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isSearchOpen) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onCloseSearch),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_arrow_left_vector),
                        contentDescription = stringResource(org.fossify.commons.R.string.back),
                        colorFilter = ColorFilter.tint(colors.text),
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer {
                                scaleX = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
                            },
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onOpenSearch),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_search_vector),
                        contentDescription = stringResource(org.fossify.commons.R.string.search),
                        colorFilter = ColorFilter.tint(colors.text.copy(alpha = 0.70f)),
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
            }

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = hint,
                        color = colors.text.copy(alpha = 0.58f),
                        fontSize = 15.sp,
                        fontFamily = ManropeFamily,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = colors.text,
                        fontSize = 15.sp,
                        fontFamily = ManropeFamily,
                        fontWeight = FontWeight.Normal,
                    ),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { state ->
                            if (state.isFocused && !isSearchOpen) {
                                onOpenSearch()
                            }
                        },
                )
            }

            if (query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { onQueryChange("") },
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_cross_vector),
                        contentDescription = stringResource(R.string.clear_search),
                        colorFilter = ColorFilter.tint(colors.text),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
