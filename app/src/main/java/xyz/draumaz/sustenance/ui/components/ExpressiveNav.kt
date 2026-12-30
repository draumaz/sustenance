@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package xyz.draumaz.sustenance.ui.components

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.RowScope
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.ImeAction
import xyz.draumaz.sustenance.util.FoodDetails
import xyz.draumaz.sustenance.util.FoodNutrients
import androidx.compose.ui.geometry.Rect
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.History
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.delay
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.data.Metric
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Stable
class PredictiveBackState {
    var edge by mutableStateOf<Int?>(null)
    var progress by mutableFloatStateOf(0f)
    var isSwipeActive by mutableStateOf(value = false)
}

// The pill's geometry, from Kestrel's FloatingNav (MIT; see the notice on [KestrelNavButton]).
internal val LoggingWidth = 320.dp
private val NavHeight = 64.dp
private val NavShape = RoundedCornerShape(32.dp)
private val NavItemSpacing = 6.dp
private val NavShadow = 14.dp
// Elevation level 3, for the batch info box above the bar.
private val ToolbarElevation = 6.dp
private val ToolbarScreenOffset = 20.dp

// How far a toolbar item squishes while held. Released, the fast spatial spring overshoots back.
private const val PressedScale = 0.88f

@Composable
fun ExpressiveNavigationBar(
    navController: NavHostController,
    destinations: List<xyz.draumaz.sustenance.ui.Dest>,
    predictiveBackState: PredictiveBackState,
    dateOffset: Int = 0,
    /** Net Carb mode, so an open carbs detail labels the pill "Net carbs" as its title does. */
    netCarbs: Boolean = false,
    canLog: Boolean = false,
    hasSuggestion: Boolean = false,
    labelPreview: FoodNutrients? = null,
    onDismissLabel: () -> Unit = {},
    onLabelBounds: (Rect) -> Unit = {},
    onDetailsBounds: (Rect) -> Unit = {},
    isCameraMode: Boolean = false,
    isBatchMode: Boolean = false,
    capturedBitmaps: List<Bitmap> = emptyList(),
    foodDetails: FoodDetails = FoodDetails(),
    onFoodDetailsChange: (FoodDetails) -> Unit = {},
    onSelectGallery: () -> Unit = {},
    onToggleTorch: () -> Unit = {},
    onCapture: () -> Unit = {},
    onCaptureBatch: () -> Unit = {},
    onFinishBatch: () -> Unit = {},
    isHistorySelected: Boolean = false,
    onHistoryClick: () -> Unit = {},
    historyQuery: String = "",
    onHistoryQueryChange: (String) -> Unit = {},
    onNavigate: (xyz.draumaz.sustenance.ui.Dest) -> Unit,
    onLogClick: () -> Unit = {},
) {
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val currentRoute = currentDestination?.route

    val isOnDetail = currentRoute?.startsWith("detail/") == true
    val previousRoute = navController.previousBackStackEntry?.destination?.route
    // A detail opened from Insights keeps Insights highlighted; otherwise it belongs to Today.
    val detailFromInsights = isOnDetail && previousRoute == xyz.draumaz.sustenance.ui.Dest.INSIGHTS.route
    val detailMetric = if (isOnDetail) {
        navBackStackEntry?.arguments?.getString("metricKey")?.let { Metric.fromKey(it) }
    } else null

    val batchCount = capturedBitmaps.size

    // In batch mode the bar rides above the keyboard (tracking it frame by frame) so the info
    // box stays visible while typing. Everywhere else the keyboard simply covers the bar.
    val bottomInsets = if (isCameraMode && isBatchMode) {
        WindowInsets.ime.union(WindowInsets.navigationBars)
    } else {
        WindowInsets.navigationBars
    }

    // While a predictive back swipe is past halfway, preview the selection moving to the
    // destination being returned to.
    fun previewSelected(isSelected: Boolean, isCurrent: Boolean, isPrevious: Boolean): Boolean =
        when {
            !predictiveBackState.isSwipeActive -> isSelected
            isPrevious -> predictiveBackState.progress > 0.5f
            isCurrent -> predictiveBackState.progress <= 0.5f
            else -> isSelected
        }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(bottomInsets)
            .padding(bottom = ToolbarScreenOffset),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // The batch's photos and info box belong to the viewfinder, so History hides them.
        if (isCameraMode && !isHistorySelected && capturedBitmaps.isNotEmpty()) {
            val lastPhotos = remember(capturedBitmaps) { capturedBitmaps.takeLast(8) }
            val photoShape = MaterialTheme.shapes.medium
            Row(
                modifier = Modifier.padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy((-16).dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                lastPhotos.forEachIndexed { index, bitmap ->
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier
                            .size(56.dp)
                            .graphicsLayer {
                                rotationZ = (index - (lastPhotos.size / 2f)) * 7f
                                shadowElevation = 12f
                                shape = photoShape
                                clip = true
                            }
                            .background(MaterialTheme.colorScheme.surface)
                            .border(2.dp, MaterialTheme.colorScheme.surfaceVariant, photoShape),
                        contentScale = ContentScale.Crop
                    )
                }
            }
        }

        // One box serves both: switching between the viewfinder and History keeps it in place
        // and crossfades its contents, instead of shrinking one into the pill and growing another.
        ToolbarTextBox(
            onBounds = onDetailsBounds,
            field = when {
                isHistorySelected -> ToolbarField("history_search") {
                    HistorySearch(historyQuery, onHistoryQueryChange)
                }
                isCameraMode && labelPreview != null -> ToolbarField("nutrition_preview") {
                    CompactNutritionFacts(labelPreview, onDismissLabel, onLabelBounds)
                }
                isCameraMode && isBatchMode -> ToolbarField("batch_info") {
                    FoodDetailFields(foodDetails, onFoodDetailsChange)
                }
                else -> null
            },
        )

        // Kestrel's floating pill, lifted by a soft shadow over the tiles and photos under it.
        // On Android 17 QPR2 it's frosted glass instead, like the Today and Insights cards (and
        // Nickel's and Lexeme's scallops): the cards scrolling under it blur through a wash of its
        // usual colour, and the shadow goes, since it would smudge through a see-through surface.
        // Dragging a finger along it moves the selection from tab to tab; the camera's actions
        // sit in the same pill but aren't drag targets.
        val cs = MaterialTheme.colorScheme
        val dark = cs.surface.luminance() < 0.5f
        val haptic = LocalHapticFeedback.current
        val dragTargets = remember { NavDragTargets() }
        if (isCameraMode) dragTargets.clear()
        val navContainer = if (dark) cs.surfaceContainerHigh else cs.surfaceContainer
        Surface(
            modifier = Modifier
                .height(NavHeight)
                .then(
                    if (GlassSupported) {
                        Modifier.glass(shape = NavShape, tint = navContainer.copy(alpha = GlassDefaults.CardTint))
                    } else {
                        Modifier.shadow(NavShadow, NavShape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
                    }
                )
                .animateContentSize(ExpressiveSprings.defaultSpatial(), alignment = Alignment.Center),
            shape = NavShape,
            color = glassOr(navContainer),
        ) {
            Row(
                modifier = Modifier
                    // Same place in the chain as the drag detector, so item spans and touch
                    // positions share one coordinate space (outside the padding).
                    .then(if (isCameraMode) Modifier.width(LoggingWidth) else Modifier)
                    .onPlaced { dragTargets.row = it }
                    .pointerInput(Unit) {
                        // Only switch once the finger is inside another tab, so a tab growing
                        // under it can't bounce the selection back.
                        fun pick(x: Float) {
                            val target = dragTargets.at(x) ?: return
                            if (!target.selected) {
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                dragTargets.markSelected(target)
                                target.select()
                            }
                        }
                        detectHorizontalDragGestures(
                            onDragStart = { pick(it.x) },
                            onHorizontalDrag = { change, _ -> pick(change.position.x) },
                        )
                    }
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(NavItemSpacing),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isCameraMode) {
                    if ((batchCount == 0) && !isBatchMode) {
                        ToolbarAction(
                            label = stringResource(R.string.history),
                            icon = Icons.Rounded.History,
                            emphasized = isHistorySelected,
                        ) { if (!isHistorySelected) onHistoryClick() }
                        ToolbarAction(
                            label = stringResource(if (hasSuggestion) R.string.scan_review else R.string.analyze),
                            icon = when {
                                isHistorySelected -> Icons.Rounded.Add
                                hasSuggestion -> Icons.AutoMirrored.Rounded.FactCheck
                                else -> Icons.Rounded.FileUpload
                            },
                            emphasized = !isHistorySelected,
                            onLongHold = onToggleTorch,
                        ) { if (isHistorySelected) { onHistoryClick(); onLogClick() } else { onCapture() } }
                    }

                    if (isBatchMode) {
                        // The gallery lives in the viewfinder (beside the flashlight) in batch mode.
                        ToolbarAction(
                            label = stringResource(R.string.history),
                            icon = Icons.Rounded.History,
                            emphasized = isHistorySelected,
                        ) { if (!isHistorySelected) onHistoryClick() }
                        // From History, Add returns to the viewfinder (keeping the batch) instead
                        // of shooting a photo the user can't see.
                        ToolbarAction(
                            label = stringResource(R.string.add_label),
                            icon = Icons.Rounded.CameraAlt,
                            emphasized = !isHistorySelected && !hasSuggestion,
                            onLongHold = onToggleTorch,
                        ) { if (isHistorySelected) onHistoryClick() else onCaptureBatch() }
                        ToolbarAction(
                            label = if (hasSuggestion) stringResource(R.string.scan_review)
                                else pluralStringResource(R.plurals.analyze_photos, batchCount, batchCount),
                            icon = if (hasSuggestion) Icons.AutoMirrored.Rounded.FactCheck else Icons.Rounded.FileUpload,
                            emphasized = hasSuggestion && !isHistorySelected,
                            onLongHold = onToggleTorch,
                            onClick = onFinishBatch
                        )
                    } else {
                        ToolbarAction(
                            label = stringResource(R.string.add_label),
                            icon = Icons.Rounded.CameraAlt,
                            emphasized = false,
                            onLongHold = onToggleTorch,
                        ) { if (isHistorySelected) { onHistoryClick() }; onCaptureBatch() }
                    }
                } else {
                    val renderItem = @Composable { dest: xyz.draumaz.sustenance.ui.Dest ->
                        val ownsDetail = detailFromInsights && dest == xyz.draumaz.sustenance.ui.Dest.INSIGHTS
                        val isSelected = ownsDetail || currentDestination?.hierarchy?.any {
                            it.route == dest.route || it.route?.startsWith("${dest.route}?") == true
                        } == true

                        // Like Today, the tab that owns an open detail takes on its metric.
                        val ownedMetric = if (ownsDetail) detailMetric else null
                        val selected = previewSelected(
                            isSelected = isSelected,
                            isCurrent = ownsDetail || currentRoute == dest.route,
                            isPrevious = previousRoute == dest.route,
                        )
                        KestrelNavButton(
                            label = ownedMetric?.title(netCarbs) ?: stringResource(dest.labelRes),
                            icon = ownedMetric?.icon ?: dest.icon,
                            selected = selected,
                            modifier = (if (selected) Modifier.weight(1f, fill = false) else Modifier)
                                .onPlaced(dragTargets.track(dest.route, selected) { onNavigate(dest) }),
                            onClick = { onNavigate(dest) }
                        )
                    }

                    val others = destinations.filter { it.route != "today" }
                    val todayDest = destinations.first { it.route == "today" }

                    // Summary (first item usually)
                    others.take(1).forEach { renderItem(it) }

                    // Today (Home) item - transforms into the detail metric, a past date, or Log
                    val isTodaySelected = (currentDestination?.hierarchy?.any { it.route == "today" } == true)
                    val isLog = (dateOffset == 0) && canLog && isTodaySelected && !isOnDetail
                    val todayOwnsDetail = isOnDetail && !detailFromInsights
                    val targetMetric = if (todayOwnsDetail) detailMetric else null

                    val labelText = when {
                        targetMetric != null -> targetMetric.title(netCarbs)
                        isLog -> stringResource(R.string.log)
                        dateOffset == 0 -> stringResource(todayDest.labelRes)
                        dateOffset == 1 -> stringResource(R.string.yesterday)
                        else -> LocalDate.now().minusDays(dateOffset.toLong())
                            .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
                    }

                    fun isTodayRoute(route: String?) =
                        route == "today" || (todayOwnsDetail && route?.startsWith("detail/") == true)

                    val todaySelected = previewSelected(
                        isSelected = isTodaySelected || todayOwnsDetail,
                        isCurrent = isTodayRoute(currentRoute),
                        isPrevious = isTodayRoute(previousRoute),
                    )
                    KestrelNavButton(
                        label = labelText,
                        icon = when {
                            targetMetric != null -> targetMetric.icon
                            isLog -> Icons.Rounded.Add
                            else -> todayDest.icon
                        },
                        selected = todaySelected,
                        // Dragging onto Today only ever navigates: Log (the camera) needs a tap.
                        modifier = (if (todaySelected) Modifier.weight(1f, fill = false) else Modifier)
                            .onPlaced(dragTargets.track(todayDest.route, todaySelected) { onNavigate(todayDest) }),
                        onLongHold = if (isLog) {
                            { onSelectGallery(); onLogClick() }
                        } else null,
                        onClick = {
                            if (isLog) onLogClick() else onNavigate(todayDest)
                        },
                    )

                    // Settings and others
                    others.drop(1).forEach { renderItem(it) }
                }
            }
        }
    }
}

/**
 * Where each destination sits in the pill, so a drag along it can land on one. Spans are in the
 * Row's outer coordinates, which is where the drag detector reads touches.
 */
private class NavDragTargets {
    class Target(var span: ClosedFloatingPointRange<Float>?, var selected: Boolean, var select: () -> Unit)

    var row: LayoutCoordinates? = null
    private val targets = mutableMapOf<String, Target>()

    fun at(x: Float): Target? = targets.values.firstOrNull { it.span?.contains(x) == true }

    fun clear() = targets.clear()

    /**
     * Takes the selection over before the bar recomposes with it. Move events keep arriving in
     * between, and a second select() is not harmless: from a detail, navigating to its owning
     * tab pops the back stack, and a repeat would pop past the tab.
     */
    fun markSelected(target: Target) {
        targets.values.forEach { it.selected = it === target }
    }

    /** Registers [key]'s item; the returned `onPlaced` callback records its span. */
    fun track(key: String, selected: Boolean, select: () -> Unit): (LayoutCoordinates) -> Unit {
        val target = targets.getOrPut(key) { Target(null, selected, select) }
        target.selected = selected
        target.select = select
        return { c ->
            row?.takeIf { it.isAttached }?.localPositionOf(c, Offset.Zero)?.x?.let { x ->
                target.span = x..(x + c.size.width)
            }
        }
    }
}

/*
 * KestrelNavButton is adapted from Kestrel's NavButton (feature/home/HomeScreen.kt):
 *
 * Copyright (c) 2026 draumaz
 * Copyright (c) 2026 Benny Barak
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of this software
 * and associated documentation files (the "Software"), to deal in the Software without
 * restriction, including without limitation the rights to use, copy, modify, merge, publish,
 * distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the
 * Software is furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all copies or
 * substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING
 * BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
 * NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM,
 * DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */

/**
 * A destination in the floating pill, Kestrel style: an icon button whose selected state
 * expands into a filled primary pill with its label. Taps keep Sustenance's tap haptic and
 * optional long-hold action, and press in like the toolbar's actions.
 */
@Composable
private fun KestrelNavButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onLongHold: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val (interactionSource, handleClick) = rememberLongHoldClick(onClick, onLongHold)
    val cs = MaterialTheme.colorScheme
    val contentColor by animateColorAsState(if (selected) cs.onPrimary else cs.onSurfaceVariant, ExpressiveSprings.defaultEffects(), label = "navFg")
    val pillColor by animateColorAsState(if (selected) cs.primary else cs.primary.copy(alpha = 0f), ExpressiveSprings.defaultEffects(), label = "navBg")
    Row(
        modifier
            // Pressed in while held, springing back out on release.
            .pressScale(interactionSource)
            .height(48.dp)
            .clip(CircleShape)
            .background(pillColor)
            // A tab, for screen readers: "Insights, tab, selected".
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = ripple(),
                role = Role.Tab,
                onClick = handleClick,
            )
            // The selected pill grows to fit its label with a little bounce.
            .animateContentSize(ExpressiveSprings.defaultSpatial(), alignment = Alignment.Center)
            .padding(horizontal = if (selected) 18.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The label is announced instead whenever it's visible.
        Icon(icon, if (selected) null else label, Modifier.size(24.dp), tint = contentColor)
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelLargeEmphasized, color = contentColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** One camera action expands to show its label. Its neighbours keep their tap targets. */
@Composable
private fun RowScope.ToolbarAction(
    label: String,
    icon: ImageVector,
    emphasized: Boolean,
    onLongHold: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val (interactionSource, handleClick) = rememberLongHoldClick(onClick, onLongHold)

    // Transfer the available width between actions without moving the outer edges
    // of the pill. Keep each icon centred as the active action springs open.
    val share by animateFloatAsState(
        if (emphasized) 3.5f else 1f, ExpressiveSprings.defaultSpatial(), label = "action share"
    )
    val cs = MaterialTheme.colorScheme
    val fill by animateColorAsState(
        if (emphasized) cs.primary else cs.primary.copy(alpha = 0f),
        ExpressiveSprings.defaultEffects(), label = "action fill",
    )
    val ink by animateColorAsState(
        if (emphasized) cs.onPrimary else cs.onSurfaceVariant,
        ExpressiveSprings.defaultEffects(), label = "action ink",
    )
    Row(
        Modifier.weight(share).height(48.dp).pressScale(interactionSource)
            .clip(CircleShape).background(fill)
            .clickable(interactionSource, ripple(), role = Role.Button, onClick = handleClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, if (emphasized) null else label, Modifier.size(24.dp), tint = ink)
        AnimatedVisibility(
            visible = emphasized,
            enter = fadeIn(ExpressiveSprings.defaultEffects()) +
                scaleIn(ExpressiveSprings.fastSpatial(), initialScale = 0.8f),
            exit = fadeOut(ExpressiveSprings.fastEffects()),
        ) {
            Text(label, Modifier.padding(start = 8.dp), maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = ink,
                style = MaterialTheme.typography.labelLargeEmphasized)
        }
    }
}

/**
 * Squishes the component while it's held and springs it back on release. Uses the fast spatial
 * spec, so the release overshoots slightly. The scale is read in the draw phase only.
 */
@Composable
internal fun Modifier.pressScale(interactionSource: InteractionSource): Modifier {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) PressedScale else 1f,
        animationSpec = ExpressiveSprings.fastSpatial(),
        label = "press_scale",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Adds tap haptics and an optional long-press action to components that only expose onClick.
 * Returns the
 * interaction source to pass to the component and the click handler to use, which ignores the
 * release that ends a long press.
 */
@Composable
private fun rememberLongHoldClick(
    onClick: () -> Unit,
    onLongHold: (() -> Unit)?,
): Pair<MutableInteractionSource, () -> Unit> {
    val haptic = LocalHapticFeedback.current
    val longPressTimeout = LocalViewConfiguration.current.longPressTimeoutMillis
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var didLongHold by remember { mutableStateOf(false) }
    val currentOnLongHold by rememberUpdatedState(onLongHold)

    LaunchedEffect(isPressed) {
        if (!isPressed) return@LaunchedEffect
        didLongHold = false
        val longHold = currentOnLongHold ?: return@LaunchedEffect
        delay(longPressTimeout)
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        didLongHold = true
        longHold()
    }

    return interactionSource to {
        if (didLongHold) {
            didLongHold = false
        } else {
            haptic.performHapticFeedback(HapticFeedbackType.KeyboardTap)
            onClick()
        }
    }
}

private class ToolbarField(val key: String, val content: @Composable () -> Unit)

@Composable
private fun FoodDetailFields(details: FoodDetails, onChange: (FoodDetails) -> Unit) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FoodDetailField(Modifier.weight(1f), R.string.food_detail_name, details.name) {
                onChange(details.copy(name = it))
            }
            FoodDetailField(Modifier.weight(1f), R.string.food_detail_brand, details.brand) {
                onChange(details.copy(brand = it))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FoodDetailField(Modifier.weight(1f), R.string.food_detail_portion, details.portion) {
                onChange(details.copy(portion = it))
            }
            FoodDetailField(Modifier.weight(1f), R.string.food_detail_notes, details.notes, ImeAction.Done) {
                onChange(details.copy(notes = it))
            }
        }
    }
}

@Composable
private fun FoodDetailField(
    modifier: Modifier,
    label: Int,
    value: String,
    action: ImeAction = ImeAction.Next,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        label = { Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        textStyle = MaterialTheme.typography.bodyMedium,
        shape = MaterialTheme.shapes.medium,
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = action),
    )
}

@Composable
private fun HistorySearch(query: String, onChange: (String) -> Unit) {
    Box(
        modifier = Modifier.heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 16.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (query.isEmpty()) {
            Text(
                text = stringResource(R.string.search_history),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        BasicTextField(
            value = query,
            onValueChange = onChange,
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            singleLine = true,
        )
    }
}

@Composable
private fun ToolbarTextBox(field: ToolbarField?, onBounds: (Rect) -> Unit) {
    // Keeps the last field on screen while the box animates out.
    val lastField = remember { arrayOfNulls<ToolbarField>(1) }
    if (field != null) lastField[0] = field

    AnimatedVisibility(
        visible = field != null,
        enter = expandVertically(ExpressiveSprings.defaultSpatial(), expandFrom = Alignment.Bottom) +
            scaleIn(ExpressiveSprings.defaultSpatial(), initialScale = 0.8f, transformOrigin = TransformOrigin(0.5f, 1f)) +
            fadeIn(ExpressiveSprings.defaultEffects()),
        exit = shrinkVertically(ExpressiveSprings.defaultSpatial(), shrinkTowards = Alignment.Bottom) +
            scaleOut(ExpressiveSprings.defaultSpatial(), targetScale = 0.8f, transformOrigin = TransformOrigin(0.5f, 1f)) +
            fadeOut(ExpressiveSprings.defaultEffects()),
        label = "toolbar_text_box"
    ) {
        Surface(
            modifier = Modifier
                .padding(bottom = 8.dp)
                .width(LoggingWidth)
                .onGloballyPositioned { onBounds(it.boundsInRoot()) },
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer,
            shadowElevation = ToolbarElevation
        ) {
            AnimatedContent(
                targetState = field ?: lastField[0] ?: return@Surface,
                contentKey = { it.key },
                transitionSpec = {
                    (fadeIn(ExpressiveSprings.defaultEffects()) togetherWith
                        fadeOut(ExpressiveSprings.defaultEffects()))
                        .using(SizeTransform { _, _ -> ExpressiveSprings.defaultSpatial() })
                },
                label = "toolbar_text_box_content"
            ) { shown ->
                shown.content()
            }
        }
    }
}
