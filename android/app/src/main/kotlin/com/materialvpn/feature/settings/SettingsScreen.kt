package com.materialvpn.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.materialvpn.R
import com.materialvpn.core.domain.model.TunStack
import com.materialvpn.ui.components.VpnCard
import com.materialvpn.ui.components.VpnScaffold
import com.materialvpn.ui.theme.Dimens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onEvent: (SettingsEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(R.string.settings_title)
    VpnScaffold(
        modifier = modifier,
        title = title,
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(Dimens.ScreenHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.CardContentGap),
        ) {
            VpnCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.settings_interface),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics { heading() },
                )
                MtuField(state = state, onEvent = onEvent)
                StackSelector(state = state, onEvent = onEvent)
                SaveButton(state = state, onEvent = onEvent)
            }
            state.message?.let { message ->
                Text(
                    text = messageText(message),
                    color =
                        if (message.tone == ScreenMessageTone.ERROR) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            ProtelemetryCard(state = state, onEvent = onEvent)
            AboutCard(state = state)
            EngineCard(state = state)
        }
    }
}

@Composable
private fun MtuField(
    state: SettingsUiState,
    onEvent: (SettingsEvent) -> Unit,
) {
    TextField(
        value = state.mtuText,
        onValueChange = { value -> onEvent(SettingsEvent.MtuChanged(value)) },
        label = { Text(stringResource(R.string.settings_mtu_label)) },
        isError = state.mtuError,
        supportingText = {
            if (state.mtuError) {
                Text(stringResource(R.string.settings_mtu_error))
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun StackSelector(
    state: SettingsUiState,
    onEvent: (SettingsEvent) -> Unit,
) {
    Text(
        text = stringResource(R.string.settings_stack_label),
        style = MaterialTheme.typography.labelLarge,
    )
    val stacks = TunStack.entries
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        stacks.forEachIndexed { index, stack ->
            SegmentedButton(
                selected = state.selectedStack == stack,
                onClick = { onEvent(SettingsEvent.StackChanged(stack)) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = stacks.size),
                label = { Text(stackLabel(stack)) },
            )
        }
    }
}

@Composable
private fun SaveButton(
    state: SettingsUiState,
    onEvent: (SettingsEvent) -> Unit,
) {
    // Windows keeps Save reachable with any input; an out-of-range MTU is
    // corrected to the default when the save runs, so the button never gates.
    Button(
        onClick = { onEvent(SettingsEvent.Save) },
        enabled = !state.isSaving,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text =
                if (state.isSaving) {
                    stringResource(R.string.settings_saving)
                } else {
                    stringResource(R.string.settings_save)
                },
        )
    }
}

/**
 * Opt-in beta feedback card mirroring the Windows "Protelemetry" card: the
 * commitment text, what is (and is not) shared, and an immediate-save switch.
 */
@Composable
private fun ProtelemetryCard(
    state: SettingsUiState,
    onEvent: (SettingsEvent) -> Unit,
) {
    VpnCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_protelemetry_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.settings_protelemetry_heading),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = Dimens.CardContentGap),
        )
        Text(
            text = stringResource(R.string.settings_protelemetry_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = Dimens.CardContentGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.settings_protelemetry_toggle),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = state.telemetryEnabled,
                onCheckedChange = { enabled -> onEvent(SettingsEvent.TelemetryToggled(enabled)) },
            )
        }
        TextField(
            value = state.telemetryEndpoint,
            onValueChange = { value -> onEvent(SettingsEvent.TelemetryEndpointChanged(value)) },
            label = { Text(stringResource(R.string.settings_protelemetry_endpoint_label)) },
            isError = state.telemetryEndpointError,
            supportingText = {
                Text(
                    text =
                        if (state.telemetryEndpointError) {
                            stringResource(R.string.settings_protelemetry_endpoint_error)
                        } else {
                            stringResource(R.string.settings_protelemetry_endpoint_hint)
                        },
                )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
    }
}

/** About rows mirroring the Windows card: app identity and the data folder. */
@Composable
private fun AboutCard(state: SettingsUiState) {
    VpnCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_about_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.settings_about_app),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${stringResource(R.string.app_name)} ${state.appVersion}",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.settings_about_data_folder),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            // Selectable so the path can be copied, like the Windows tooltip.
            SelectionContainer {
                Text(
                    text = state.dataDirectory,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EngineCard(state: SettingsUiState) {
    VpnCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_real_engine_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text =
                stringResource(
                    if (state.engineAvailable) {
                        R.string.settings_real_engine_body
                    } else {
                        R.string.settings_real_engine_missing_body
                    },
                ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun stackLabel(stack: TunStack): String =
    when (stack) {
        TunStack.SYSTEM -> stringResource(R.string.settings_stack_system)
        TunStack.GVISOR -> stringResource(R.string.settings_stack_gvisor)
        TunStack.MIXED -> stringResource(R.string.settings_stack_mixed)
    }

@Composable
private fun messageText(message: ScreenMessage): String =
    when (message.key) {
        ScreenMessageKey.SAVED -> stringResource(R.string.settings_saved)
        ScreenMessageKey.SAVE_FAILED -> stringResource(R.string.settings_save_failed)
        ScreenMessageKey.LOAD_FAILED -> stringResource(R.string.settings_load_failed)
        ScreenMessageKey.FEEDBACK_ENABLED -> stringResource(R.string.settings_feedback_enabled)
        ScreenMessageKey.FEEDBACK_DISABLED -> stringResource(R.string.settings_feedback_disabled)
    }
