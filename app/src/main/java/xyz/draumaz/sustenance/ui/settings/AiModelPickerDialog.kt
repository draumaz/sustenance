package xyz.draumaz.sustenance.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.IconButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.util.AiModel
import xyz.draumaz.sustenance.util.AiModelCatalog
import xyz.draumaz.sustenance.util.AiModelSort
import xyz.draumaz.sustenance.util.AiProviders
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

/** Debounce edits and discard the old list immediately when the server or key changes. */
@Composable
internal fun rememberServerModels(
    catalog: AiModelCatalog,
    baseUrl: String,
    apiKey: String,
    reload: Int,
): AiModelCatalogState {
    val failure = stringResource(R.string.self_hosted_models_failed)
    var state by remember(baseUrl, apiKey, reload) {
        mutableStateOf<AiModelCatalogState>(AiModelCatalogState.Loading)
    }
    LaunchedEffect(baseUrl, apiKey, reload) {
        delay(600)
        state = try {
            AiModelCatalogState.Loaded(catalog.fetchServerModels(baseUrl, apiKey))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            AiModelCatalogState.Error(failure)
        }
    }
    return state
}

/** The cloud picker uses OpenRouter's vision catalog. Self-hosted IDs stay on the user's server. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AiModelPickerDialog(
    provider: AiProviders.Provider,
    initialModel: String,
    catalog: AiModelCatalog,
    serverModels: AiModelCatalogState?,
    onReloadServer: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var modelInput by rememberSaveable(provider.id) { mutableStateOf(initialModel) }
    var modelError by rememberSaveable(provider.id) { mutableStateOf<String?>(null) }
    var filterName by rememberSaveable(provider.id) { mutableStateOf(AiModelFilter.Popular.name) }
    val filter = AiModelFilter.entries.firstOrNull { it.name == filterName } ?: AiModelFilter.Popular
    val selfHosted = provider.id == AiProviders.PROVIDER_SELF_HOSTED
    var cloudModels by remember { mutableStateOf<AiModelCatalogState>(AiModelCatalogState.Loading) }
    val catalogState = if (selfHosted) checkNotNull(serverModels) else cloudModels
    var catalogReload by remember { mutableIntStateOf(0) }
    var priceState by remember { mutableStateOf<AiModelPriceState>(AiModelPriceState.Empty) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Hoisted: the save helper and the LaunchedEffect catch blocks below aren't composable.
    val requiredModelMessage = stringResource(R.string.ai_picker_model_required)
    val loadFailedMessage = stringResource(R.string.ai_picker_load_failed)
    val priceUnavailableMessage = stringResource(R.string.ai_picker_price_unavailable)

    fun saveAndDismiss() {
        val selected = modelInput.trim()
        if (selected.isBlank()) {
            modelError = requiredModelMessage
            return
        }
        onDismiss()
        onSave(selected)
    }

    LaunchedEffect(provider.id, filter, catalogReload) {
        if (selfHosted) return@LaunchedEffect
        cloudModels = AiModelCatalogState.Loading
        val sort = if (filter == AiModelFilter.Price) {
            AiModelSort.PRICE_LOW_TO_HIGH
        } else {
            AiModelSort.POPULAR
        }
        cloudModels = try {
            val models = catalog.fetchModels(provider, sort)
                // Photo logging needs vision; a text-only model would fail every capture.
                .filter(AiModel::acceptsImages)
            AiModelCatalogState.Loaded(
                if (filter == AiModelFilter.Free) models.filter(AiModel::isFree) else models,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            AiModelCatalogState.Error(error.message ?: loadFailedMessage)
        }
    }

    // Resolve the price of whatever is typed: straight from the loaded catalog when it's there,
    // otherwise a single-model lookup, debounced so typing an ID doesn't fire a request per key.
    LaunchedEffect(provider.id, modelInput, catalogState) {
        if (selfHosted) return@LaunchedEffect
        val requestedModel = modelInput.trim()
        if (requestedModel.isEmpty()) {
            priceState = AiModelPriceState.Empty
            return@LaunchedEffect
        }
        val resolvedModel = (priceState as? AiModelPriceState.Resolved)?.model
        if (resolvedModel?.requestId == requestedModel) return@LaunchedEffect
        val catalogModel = (catalogState as? AiModelCatalogState.Loaded)
            ?.models
            ?.firstOrNull { it.requestId == requestedModel }
        if (catalogModel != null) {
            priceState = AiModelPriceState.Resolved(catalogModel)
            return@LaunchedEffect
        }
        priceState = AiModelPriceState.Loading
        delay(400)
        priceState = try {
            AiModelPriceState.Resolved(catalog.resolveModel(provider, requestedModel))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            AiModelPriceState.Error(error.message ?: priceUnavailableMessage)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .padding(bottom = 16.dp),
        ) {
            Text(
                text = stringResource(R.string.ai_picker_title),
                modifier = Modifier.padding(start = 24.dp, top = 4.dp, end = 24.dp),
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
            )
            Text(
                text = stringResource(if (selfHosted) R.string.self_hosted_models_hint else R.string.ai_picker_subtitle),
                modifier = Modifier.padding(start = 24.dp, top = 2.dp, end = 24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
            )
            OutlinedTextField(
                value = modelInput,
                onValueChange = {
                    modelInput = it
                    modelError = null
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize()
                    .padding(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 8.dp),
                label = { Text(stringResource(R.string.ai_picker_model_label)) },
                isError = modelError != null,
                supportingText = modelError?.let { message -> { Text(message) } },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, fontSize = 14.sp),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { saveAndDismiss() }),
            )
            if (!selfHosted) AiModelPricePanel(priceState)

            val count = (catalogState as? AiModelCatalogState.Loaded)?.models?.size
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, top = 4.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = count?.let { pluralStringResource(R.plurals.ai_picker_count, it, it) }
                        ?: stringResource(R.string.ai_picker_suggestions),
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
                if (selfHosted && catalogState is AiModelCatalogState.Loaded) {
                    IconButton(onClick = onReloadServer) {
                        Icon(Icons.Rounded.Refresh, stringResource(R.string.self_hosted_models_refresh))
                    }
                }
            }
            if (!selfHosted) FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AiModelFilter.entries.forEach { option ->
                    FilterChip(
                        selected = filter == option,
                        onClick = { filterName = option.name },
                        label = {
                            Text(
                                when (option) {
                                    AiModelFilter.Popular -> stringResource(R.string.ai_picker_sort_popular)
                                    AiModelFilter.Free -> stringResource(R.string.ai_picker_sort_free)
                                    AiModelFilter.Price -> stringResource(R.string.ai_picker_sort_price)
                                },
                            )
                        },
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                when (val state = catalogState) {
                    AiModelCatalogState.Loading -> item(key = "loading") {
                        Column(
                            Modifier.fillMaxWidth().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator()
                            Text(
                                stringResource(R.string.ai_picker_loading),
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }
                    }
                    is AiModelCatalogState.Error -> item(key = "error") {
                        Column(
                            Modifier.fillMaxWidth().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(state.message)
                            OutlinedButton(onClick = { if (selfHosted) onReloadServer() else catalogReload++ }) {
                                Text(stringResource(R.string.ai_picker_retry))
                            }
                        }
                    }
                    is AiModelCatalogState.Loaded -> {
                        if (state.models.isEmpty()) {
                            item(key = "empty") {
                                Text(
                                    stringResource(R.string.ai_picker_empty),
                                    Modifier.padding(24.dp),
                                )
                            }
                        }
                        items(state.models, key = { it.openRouterId }, contentType = { "model" }) { model ->
                            AiModelRow(
                                model = model,
                                selfHosted = selfHosted,
                                selected = model.requestId == modelInput.trim(),
                                onClick = {
                                    if (!selfHosted) priceState = AiModelPriceState.Resolved(model)
                                    modelInput = model.requestId
                                    modelError = null
                                },
                            )
                        }
                    }
                }
            }

            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.ai_picker_cancel))
                }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { saveAndDismiss() }) {
                    Text(stringResource(R.string.ai_picker_save))
                }
            }
        }
    }
}

private enum class AiModelFilter { Popular, Free, Price }

internal sealed interface AiModelCatalogState {
    data object Loading : AiModelCatalogState
    data class Loaded(val models: List<AiModel>) : AiModelCatalogState
    data class Error(val message: String) : AiModelCatalogState
}

private sealed interface AiModelPriceState {
    data object Empty : AiModelPriceState
    data object Loading : AiModelPriceState
    data class Resolved(val model: AiModel) : AiModelPriceState
    data class Error(val message: String) : AiModelPriceState
}

@Composable
private fun AiModelPricePanel(state: AiModelPriceState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            .heightIn(min = 52.dp)
            .padding(horizontal = 28.dp),
    ) {
        Text(
            text = stringResource(R.string.ai_picker_price_label),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            letterSpacing = 0.08.sp,
        )
        Crossfade(targetState = state, label = "model price") { price ->
            when (price) {
                AiModelPriceState.Empty -> Text(
                    text = stringResource(R.string.ai_picker_price_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                )
                AiModelPriceState.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        text = stringResource(R.string.ai_picker_price_loading),
                        modifier = Modifier.padding(start = 8.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                    )
                }
                is AiModelPriceState.Error -> Text(
                    text = price.message,
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 13.sp,
                )
                is AiModelPriceState.Resolved -> FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        modifier = Modifier.alignByBaseline(),
                        text = "${price.model.formattedInputPrice()} / ${price.model.formattedOutputPrice()}",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                    )
                    Text(
                        text = stringResource(R.string.ai_picker_price_per_million),
                        modifier = Modifier.alignByBaseline(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun AiModelRow(
    model: AiModel,
    selfHosted: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val rowShape = RoundedCornerShape(18.dp)
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .heightIn(min = if (selfHosted) 56.dp else 76.dp)
            .then(
                if (selected) {
                    Modifier.border(BorderStroke(2.dp, MaterialTheme.colorScheme.primary), rowShape)
                } else {
                    Modifier.border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)), rowShape)
                },
            )
            .clickable(onClick = onClick),
        shape = rowShape,
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 12.dp, end = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = model.displayName(),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!selfHosted || model.name != model.requestId) Text(
                    text = model.requestId,
                    modifier = Modifier.padding(top = 2.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                if (!selfHosted) FlowRow(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (model.isFree) {
                        AiModelMetadataChip(
                            text = stringResource(R.string.ai_picker_free_badge),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    } else {
                        AiModelMetadataChip(
                            text = stringResource(
                                R.string.ai_picker_price_chip,
                                model.formattedInputPrice(),
                                model.formattedOutputPrice(),
                            ),
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                    model.formatContext()?.let { context ->
                        AiModelMetadataChip(
                            text = stringResource(R.string.ai_picker_context_chip, context),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            AnimatedVisibility(selected) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AiModelMetadataChip(
    text: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
) {
    Text(
        text = text,
        modifier = Modifier
            .background(containerColor, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = contentColor,
        fontWeight = FontWeight.Bold,
        fontSize = 10.sp,
    )
}