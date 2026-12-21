package app.screenlink.android.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.screenlink.android.ui.motion.rememberReducedMotionEnabled
import app.screenlink.android.ui.theme.ScreenLinkColors as C

private val categoryIcons = listOf(
    Icons.Rounded.History, Icons.Rounded.SentimentSatisfiedAlt, Icons.Rounded.PanTool,
    Icons.Rounded.Tune, Icons.Rounded.Pets, Icons.Rounded.Restaurant, Icons.Rounded.DirectionsCar,
    Icons.Rounded.SportsSoccer, Icons.Rounded.Lightbulb, Icons.Rounded.Tag, Icons.Rounded.Flag
)

@Composable
internal fun PickerIconAction(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    IconButton(onClick = onClick, interactionSource = interaction,
        modifier = modifier.size(48.dp).then(if (focused) Modifier.border(2.dp, C.FocusRing, CircleShape) else Modifier)) {
        Icon(icon, label, modifier = Modifier.size(22.dp), tint = C.IconSecondary)
    }
}

@Composable
internal fun PickerToolbar(
    stickers: Boolean, searching: Boolean, query: String, onQuery: (String) -> Unit,
    onSearch: (Boolean) -> Unit, onTab: (Boolean) -> Unit, onDismiss: () -> Unit
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (searching) {
            val requester = remember { FocusRequester() }
            PickerIconAction(Icons.AutoMirrored.Rounded.ArrowBack, "Voltar às categorias", {
                keyboard?.hide(); focus.clearFocus(); onSearch(false)
            })
            BasicTextField(value = query, onValueChange = onQuery,
                modifier = Modifier.weight(1f).focusRequester(requester).testTag("picker-search-field")
                    .semantics { contentDescription = "Buscar emoji" },
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = C.TextPrimary),
                singleLine = true, cursorBrush = SolidColor(C.TextPrimary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                decorationBox = { field ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .background(C.ControlGraphite, CircleShape)
                        .border(1.dp, C.ControlBorder, CircleShape).padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) Text("Buscar emoji", style = MaterialTheme.typography.bodyMedium, color = C.TextSecondary)
                            field()
                        }
                        if (query.isNotEmpty()) PickerIconAction(Icons.Rounded.Clear, "Limpar busca", { onQuery("") })
                    }
                })
            LaunchedEffect(Unit) { requester.requestFocus(); keyboard?.show() }
        } else {
            if (!stickers) PickerIconAction(Icons.Rounded.Search, "Buscar emoji", { onSearch(true) })
            else Spacer(Modifier.size(48.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val reduced = rememberReducedMotionEnabled()
                val position = animateFloatAsState(if (stickers) 1f else 0f,
                    animationSpec = if (reduced) snap() else spring(dampingRatio = .92f, stiffness = 540f),
                    label = "pickerTab")
                Row(Modifier.widthIn(max = 132.dp).fillMaxWidth().height(48.dp)
                    .clip(CircleShape).background(C.ControlDockSurface)
                    .border(1.dp, C.ControlBorder, CircleShape).selectableGroup().drawBehind {
                        val inset = 3.dp.toPx()
                        val span = (size.width - 2 * inset) / 2
                        val x = if (layoutDirection == LayoutDirection.Rtl) 1f - position.value else position.value
                        val h = size.height - 2 * inset
                        drawRoundRect(C.ControlGraphiteActive, Offset(inset + span * x, inset),
                            Size(span, h), CornerRadius(h / 2))
                    }) {
                    for (tab in listOf(false, true)) {
                        val interaction = remember(tab) { MutableInteractionSource() }
                        val focused by interaction.collectIsFocusedAsState()
                        Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                            .selectable(selected = tab == stickers, role = Role.Tab, interactionSource = interaction,
                                indication = androidx.compose.foundation.LocalIndication.current, onClick = { onTab(tab) })
                            .then(if (focused) Modifier.border(2.dp, C.FocusRing, CircleShape) else Modifier),
                            contentAlignment = Alignment.Center) {
                            Icon(if (tab) Icons.AutoMirrored.Rounded.StickyNote2 else Icons.Rounded.SentimentSatisfiedAlt,
                                if (tab) "Figurinhas" else "Emojis",
                                tint = if (stickers == tab) C.IconPrimary else C.IconSecondary, modifier = Modifier.size(23.dp))
                        }
                    }
                }
            }
        }
        PickerIconAction(Icons.Rounded.Close, "Fechar", onDismiss)
    }
}

@Composable
internal fun PickerHeading(label: String) {
    Text(label, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).semantics { heading() },
        style = MaterialTheme.typography.labelLarge, color = C.TextSecondary)
}

@Composable
internal fun PickerCategories(groups: List<String>, selected: Int?, onSelect: (Int) -> Unit) {
    LazyRow(Modifier.fillMaxWidth().background(C.ControlDockSurface).selectableGroup(),
        contentPadding = PaddingValues(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        items(groups.size + 1) { i ->
            val isSelected = selected == i - 1
            val label = if (i == 0) "Recentes" else groups[i - 1]
            val interaction = remember(i) { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            Box(Modifier.size(48.dp).clip(CircleShape).selectable(selected = isSelected, role = Role.Tab,
                interactionSource = interaction, indication = androidx.compose.foundation.LocalIndication.current,
                onClick = { onSelect(i - 1) })
                .then(if (focused) Modifier.border(2.dp, C.FocusRing, CircleShape) else Modifier),
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(34.dp).then(if (isSelected) Modifier.background(C.ControlGraphiteActive, CircleShape) else Modifier),
                    contentAlignment = Alignment.Center) {
                    Icon(categoryIcons[i], label, tint = if (isSelected) C.IconPrimary else C.IconSecondary,
                        modifier = Modifier.size(21.dp))
                }
            }
        }
    }
}
