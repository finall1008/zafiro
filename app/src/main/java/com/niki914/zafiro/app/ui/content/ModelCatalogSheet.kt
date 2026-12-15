package com.niki914.zafiro.app.ui.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.niki914.uikit.control.ZafiroLoadingIndicator
import com.niki914.uikit.infra.component.LocalOptionSheetContentPadding
import com.niki914.uikit.infra.component.OptionRow
import com.niki914.uikit.infra.component.OptionSheet
import com.niki914.uikit.infra.component.SheetIconButton
import com.niki914.uikit.textfield.ZafiroTextField
import com.niki914.zafiro.app.R
import com.niki914.zafiro.app.ui.model.ModelCatalogFetchStatus
import com.niki914.zafiro.repo.AvailableModelItem

@Composable
fun ModelCatalogSheet(
    visible: Boolean,
    catalog: List<AvailableModelItem>,
    currentModelInput: String,
    onDismissRequest: () -> Unit,
    onSelect: (String) -> Unit,
    fetchStatus: ModelCatalogFetchStatus = ModelCatalogFetchStatus.Idle,
    onRefresh: () -> Unit = {},
    onRequestAddModel: () -> Unit = {},
) {
    // WHY: early return tears down composition when hidden so the search query resets on next open.
    if (!visible) return
    var query by rememberSaveable { mutableStateOf("") }
    var dismissThenAction by remember { mutableStateOf<((() -> Unit) -> Unit)?>(null) }
    val trimmedCurrent = currentModelInput.trim()
    val filtered = rememberFilteredCatalog(catalog, query)

    OptionSheet(
        visible = visible,
        onDismissRequest = onDismissRequest,
        title = stringResource(R.string.ui_onboard_configure_model_catalog_title),
        applyContentPadding = false,
        header = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 20.dp, top = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SheetIconButton(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Add",
                    onClick = {
                        val dismiss = dismissThenAction
                        if (dismiss != null) {
                            dismiss.invoke { onRequestAddModel() }
                        } else {
                            onDismissRequest()
                            onRequestAddModel()
                        }
                    },
                )

                val isLoading = fetchStatus == ModelCatalogFetchStatus.Loading
                SheetIconButton(
                    onClick = {
                        if (!isLoading) {
                            onRefresh()
                        }
                    },
                    enabled = !isLoading,
                ) {
                    when (fetchStatus) {
                        ModelCatalogFetchStatus.Idle -> {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        ModelCatalogFetchStatus.Loading -> {
                            ZafiroLoadingIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                size = 20.dp,
                                petalSize = 24.dp,
                                strokeWidth = 2.dp,
                            )
                        }
                        ModelCatalogFetchStatus.Success -> {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        ModelCatalogFetchStatus.Failure -> {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                ZafiroTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(
                        R.string.ui_onboard_configure_model_catalog_search_placeholder
                    ),
                    singleLine = true,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp),
                )
            }
        },
    ) { dismissThen ->
        dismissThenAction = dismissThen
        val sheetPadding = LocalOptionSheetContentPadding.current

        if (filtered.isEmpty()) {
            Text(
                text = stringResource(R.string.ui_onboard_configure_model_catalog_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(sheetPadding)
                    .padding(vertical = 8.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = sheetPadding,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered, key = { it.id }) { item ->
                    OptionRow(
                        title = item.id,
                        checked = item.id == trimmedCurrent,
                        onClick = { dismissThen { onSelect(item.id) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberFilteredCatalog(
    catalog: List<AvailableModelItem>,
    query: String,
): List<AvailableModelItem> {
    val q = query.trim().lowercase()
    if (q.isBlank()) return catalog
    return catalog.filter { it.id.lowercase().contains(q) }
}
