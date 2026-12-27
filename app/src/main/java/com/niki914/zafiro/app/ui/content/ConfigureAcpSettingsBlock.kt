package com.niki914.zafiro.app.ui.content

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.niki914.uikit.dialog.ZafiroConfirmationDialog
import com.niki914.uikit.infra.component.SettingExpandableSliderItem
import com.niki914.uikit.infra.component.SettingsConnectedGroup
import com.niki914.uikit.infra.component.SettingsListItem
import com.niki914.zafiro.acp.AcpAuthState
import com.niki914.zafiro.acp.AcpDownloadState
import com.niki914.zafiro.acp.AcpKernelState
import com.niki914.zafiro.app.R
import com.niki914.zafiro.app.ui.model.ConfigureUiState
import com.niki914.zafiro.app.ui.model.THINKING_LEVEL_OPTIONS
import com.niki914.zafiro.app.ui.settings.form.EditableDetailFieldController
import com.niki914.zafiro.app.ui.settings.form.SettingControlledExpandableTextItem
import kotlin.math.roundToInt

@Composable
internal fun ConfigureAcpSettingsBlock(
    uiState: ConfigureUiState,
    fieldController: EditableDetailFieldController<ConfigureEditableField>,
    onDownloadKernel: () -> Unit,
    onStartSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onModelChange: (String) -> Unit,
    onThinkingLevelSelected: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onToggleApiKeyVisibility: () -> Unit,
    onShowModelCatalogSheet: () -> Unit,
    onShowAddModelDialog: () -> Unit,
) {
    val onClearActiveField = fieldController.clearActiveField
    var showSignOutDialog by rememberSaveable { mutableStateOf(false) }

    val thinkingOptions = THINKING_LEVEL_OPTIONS
    val currentLevelIndex = thinkingOptions.indexOfFirst { it.wire == uiState.thinkingLevelWire }
        .takeIf { it >= 0 } ?: 0

    SettingsConnectedGroup {
        item { shape, isStandalone, _ ->
            val download = uiState.acpDownloadState
            val kernel = uiState.acpKernelState
            val stateLabel = when {
                download is AcpDownloadState.Downloading -> "${(download.progress * 100).roundToInt()}%"
                kernel is AcpKernelState.Installed -> "v${kernel.version}"
                kernel is AcpKernelState.Unsupported ->
                    stringResource(R.string.ui_settings_acp_kernel_unsupported)
                else -> stringResource(R.string.ui_settings_acp_kernel_missing)
            }
            val summaryText = when {
                download is AcpDownloadState.Downloading -> download.stage
                download is AcpDownloadState.Failed -> download.message
                kernel is AcpKernelState.Unsupported -> kernel.reason
                kernel is AcpKernelState.Installed ->
                    stringResource(R.string.ui_settings_acp_kernel_installed_summary)
                else -> stringResource(R.string.ui_settings_acp_kernel_missing_summary)
            }
            val canTrigger = !uiState.isSaving &&
                download !is AcpDownloadState.Downloading &&
                kernel !is AcpKernelState.Unsupported
            SettingsListItem(
                title = stringResource(R.string.ui_settings_acp_kernel_title),
                currentState = stateLabel,
                summary = summaryText,
                showChevron = canTrigger,
                enabled = canTrigger,
                shape = shape,
                isStandaloneCard = isStandalone,
                onClick = if (canTrigger) {
                    {
                        onClearActiveField()
                        onDownloadKernel()
                    }
                } else {
                    null
                },
            )
        }
        item { shape, isStandalone, _ ->
            val kernelReady = uiState.acpKernelState is AcpKernelState.Installed
            val auth = uiState.acpAuthState
            val stateLabel = when (auth) {
                is AcpAuthState.SignedIn ->
                    stringResource(R.string.ui_settings_acp_auth_signed_in)
                is AcpAuthState.SigningIn ->
                    stringResource(R.string.ui_settings_acp_auth_signing_in)
                AcpAuthState.SignedOut ->
                    stringResource(R.string.ui_settings_acp_auth_signed_out)
            }
            val signedInSummary = stringResource(R.string.ui_settings_acp_auth_signed_in_summary)
            val summaryText = uiState.acpNotice?.takeIf { it.isNotBlank() } ?: when (auth) {
                is AcpAuthState.SignedIn -> if (auth.tierName.isNotBlank()) {
                    "${auth.tierName} · $signedInSummary"
                } else {
                    signedInSummary
                }
                is AcpAuthState.SigningIn -> auth.authUrl
                    ?: stringResource(R.string.ui_settings_acp_auth_waiting_browser)
                AcpAuthState.SignedOut ->
                    stringResource(R.string.ui_settings_acp_auth_signed_out_summary)
            }
            val enabled = !uiState.isSaving && kernelReady
            SettingsListItem(
                title = stringResource(R.string.ui_settings_acp_account_title),
                currentState = stateLabel,
                summary = summaryText,
                showChevron = enabled,
                enabled = enabled,
                shape = shape,
                isStandaloneCard = isStandalone,
                onClick = if (enabled) {
                    {
                        onClearActiveField()
                        when (auth) {
                            is AcpAuthState.SignedIn -> showSignOutDialog = true
                            AcpAuthState.SignedOut,
                            is AcpAuthState.SigningIn,
                            -> onStartSignIn()
                        }
                    }
                } else {
                    null
                },
            )
        }
    }

    SettingsConnectedGroup {
        item { shape, isStandalone, _ ->
            val hasChoices = uiState.availableModels.isNotEmpty() || uiState.modelCatalog.isNotEmpty()
            val trailingButton: @Composable () -> Unit = {
                if (hasChoices) {
                    ModelCatalogButton(
                        enabled = !uiState.isSaving,
                        onClick = {
                            onClearActiveField()
                            onShowModelCatalogSheet()
                        },
                    )
                } else {
                    ModelAddButton(
                        enabled = !uiState.isSaving,
                        onClick = {
                            onClearActiveField()
                            onShowAddModelDialog()
                        },
                    )
                }
            }
            SettingControlledExpandableTextItem(
                field = ConfigureEditableField.Model,
                controller = fieldController,
                title = stringResource(R.string.ui_onboard_configure_model_label),
                value = uiState.modelInput,
                onValueChange = onModelChange,
                placeholder = stringResource(R.string.ui_settings_acp_model_placeholder),
                description = if (uiState.modelInput.isBlank()) {
                    stringResource(R.string.ui_settings_acp_model_default_summary)
                } else {
                    null
                },
                enabled = !uiState.isSaving,
                shape = shape,
                isStandaloneCard = isStandalone,
                minLines = 1,
                maxLines = 1,
                fieldTrailingContent = trailingButton,
            )
        }
        item { shape, isStandalone, _ ->
            SettingExpandableSliderItem(
                title = stringResource(R.string.ui_settings_configure_thinking_label),
                summary = stringResource(R.string.ui_settings_configure_thinking_hint),
                value = currentLevelIndex.toFloat(),
                onValueChange = { rawIndex ->
                    val idx = rawIndex.roundToInt().coerceIn(0, thinkingOptions.lastIndex)
                    onThinkingLevelSelected(thinkingOptions[idx].wire)
                },
                valueRange = 0f..thinkingOptions.lastIndex.toFloat(),
                steps = (thinkingOptions.size - 2).coerceAtLeast(0),
                valueLabel = thinkingOptions[currentLevelIndex].label,
                startLabel = thinkingOptions.first().label,
                endLabel = thinkingOptions.last().label,
                enabled = !uiState.isSaving,
                shape = shape,
                isStandaloneCard = isStandalone,
                expanded = fieldController.expandedField == ConfigureEditableField.Thinking,
                onExpandedChange = { expanded ->
                    fieldController.onExpandedFieldChange(
                        if (expanded) ConfigureEditableField.Thinking else null,
                    )
                },
            )
        }
        item { shape, isStandalone, _ ->
            SettingControlledExpandableTextItem(
                field = ConfigureEditableField.ApiKey,
                controller = fieldController,
                title = stringResource(R.string.ui_settings_acp_api_key_optional_title),
                value = uiState.apiKeyInput,
                onValueChange = onApiKeyChange,
                placeholder = stringResource(R.string.ui_settings_acp_api_key_optional_placeholder),
                enabled = !uiState.isSaving,
                shape = shape,
                isStandaloneCard = isStandalone,
                minLines = 1,
                maxLines = 1,
                secretVisible = uiState.apiKeyVisible,
                onToggleSecretVisibility = onToggleApiKeyVisibility,
                toggleSecretVisibleContentDescription = stringResource(
                    R.string.ui_onboard_configure_api_key_show,
                ),
                toggleSecretHiddenContentDescription = stringResource(
                    R.string.ui_onboard_configure_api_key_hide,
                ),
            )
        }
    }

    ZafiroConfirmationDialog(
        visible = showSignOutDialog,
        onDismissRequest = { showSignOutDialog = false },
        title = stringResource(R.string.ui_settings_acp_sign_out_title),
        text = stringResource(R.string.ui_settings_acp_sign_out_message),
        negativeButtonText = stringResource(R.string.dialog_cancel),
        positiveButtonText = stringResource(R.string.ui_settings_acp_sign_out_confirm),
        onNegativeClick = { showSignOutDialog = false },
        onPositiveClick = {
            showSignOutDialog = false
            onSignOut()
        },
    )
}
