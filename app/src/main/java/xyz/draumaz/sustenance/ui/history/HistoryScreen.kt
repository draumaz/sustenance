package xyz.draumaz.sustenance.ui.history

import androidx.compose.ui.graphics.compositeOver
import xyz.draumaz.sustenance.ui.theme.legibleAgainst
import androidx.compose.foundation.layout.FlowRow
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.ui.components.ReadableGutter
import xyz.draumaz.sustenance.data.HealthConnectManager
import xyz.draumaz.sustenance.data.HistoryItem
import xyz.draumaz.sustenance.data.SettingsRepository
import kotlinx.coroutines.launch
import androidx.compose.ui.text.style.TextOverflow
import xyz.draumaz.sustenance.ui.components.NutrientIconList
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    manager: HealthConnectManager,
    settingsRepo: SettingsRepository,
    bottomInset: androidx.compose.ui.unit.Dp = 0.dp,
    query: String = "",
    predictiveBackProgress: Float = 0f,
    onItemSelected: (HistoryItem) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val scope = rememberCoroutineScope()
    var rawHistory by remember { mutableStateOf<List<HistoryItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(value = true) }
    
    val pinnedNames by settingsRepo.pinnedHistoryItems.collectAsStateWithLifecycle(initialValue = emptySet())

    val history = remember(rawHistory, pinnedNames, query) {
        val needle = query.trim()
        rawHistory.asSequence().filter { item ->
            needle.isEmpty() || item.nutrients.foodItem.contains(needle, ignoreCase = true)
        }.map { item ->
            item.copy(isPinned = pinnedNames.contains(item.nutrients.foodItem))
        }.sortedWith(
            compareByDescending<HistoryItem> { it.isPinned }
                .thenByDescending { it.timestamp }
        ).toList()
    }

    val (pinned, unpinned) = remember(history) {
        history.partition { it.isPinned }
    }

    val timeFmt = remember { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT) }
    val zone = remember { ZoneId.systemDefault() }

    LaunchedEffect(Unit) {
        rawHistory = manager.readHistory()
        isLoading = false
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = 1f - predictiveBackProgress
            },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.history)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent
                )
            )
        }
    ) { inner ->
        Box(modifier = Modifier.fillMaxSize().padding(inner)) {
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else if (history.isEmpty()) {
                val searching = query.isNotBlank() && rawHistory.isNotEmpty()
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        if (searching) Icons.Rounded.SearchOff else Icons.Rounded.History,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        stringResource(if (searching) R.string.no_history_matches else R.string.no_history),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                ReadableGutter { gutter ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp + gutter,
                        top = 16.dp,
                        end = 16.dp + gutter,
                        bottom = 16.dp + bottomInset
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (pinned.isNotEmpty()) {
                        item(key = "pinned_card") {
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem()
                            ) {
                                Column(modifier = Modifier.animateContentSize()) {
                                    pinned.forEachIndexed { index, item ->
                                        HistoryRow(
                                            item = item,
                                            timeText = timeFmt.format(item.timestamp.atZone(zone)),
                                            showBackground = false,
                                            onClick = { onItemSelected(item) },
                                            onLongClick = {
                                                scope.launch {
                                                    settingsRepo.togglePinnedHistoryItem(item.nutrients.foodItem)
                                                }
                                            },
                                        )
                                        if (index < pinned.lastIndex) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(horizontal = 16.dp),
                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    items(unpinned, key = { it.nutrients.foodItem }) { item ->
                        HistoryRow(
                            item = item,
                            timeText = timeFmt.format(item.timestamp.atZone(zone)),
                            modifier = Modifier.animateItem(),
                            onClick = { onItemSelected(item) },
                            onLongClick = {
                                scope.launch {
                                    settingsRepo.togglePinnedHistoryItem(item.nutrients.foodItem)
                                }
                            }
                        )
                    }
                }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryRow(
    item: HistoryItem,
    timeText: String,
    modifier: Modifier = Modifier,
    showBackground: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val view = LocalView.current
    val colors = MaterialTheme.colorScheme
    val ink = (item.accentColor ?: colors.primary).legibleAgainst(
        item.accentColor?.copy(alpha = 0.25f)?.compositeOver(colors.surfaceContainer) ?: colors.surfaceContainerLow,
        colors.onSurface,
    )
    val content = @Composable {
        Box(modifier = Modifier.padding(12.dp)) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.nutrients.foodItem,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${item.nutrients.calories.toInt()} ${stringResource(R.string.unit_kcal)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ink,
                        fontWeight = FontWeight.Black
                    )
                    if (item.isPinned) {
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            Icons.Rounded.PushPin,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = ink
                        )
                    }
                }
                
                Spacer(Modifier.height(4.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "${item.nutrients.servingSize} • $timeText",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                    NutrientIconList(item.nutrients)
                }
            }
        }
    }

    if (showBackground) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = item.accentColor?.copy(alpha = 0.25f) ?: MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        onClick()
                    },
                    onLongClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        onLongClick()
                    }
                )
        ) {
            content()
        }
    } else {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        onClick()
                    },
                    onLongClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        onLongClick()
                    }
                )
        ) {
            content()
        }
    }
}
