package com.materialvpn.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.materialvpn.R
import com.materialvpn.core.domain.model.SettingsValidator
import com.materialvpn.core.domain.model.TunStack
import com.materialvpn.ui.components.VpnCard
import com.materialvpn.ui.theme.Dimens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onEvent: (SettingsEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(R.string.settings_title)
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(title = { Text(title) })
        },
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
            MtuField(state = state, onEvent = onEvent)
            StackSelector(state = state, onEvent = onEvent)
            SaveButton(state = state, onEvent = onEvent)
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
            AboutCard(state = state)
            DemoEngineCard()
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
    val mtu = state.mtuText.toIntOrNull()
    val canSave =
        mtu != null &&
            mtu in SettingsValidator.MIN_MTU..SettingsValidator.MAX_MTU &&
            !state.isSaving
    Button(
        onClick = { onEvent(SettingsEvent.Save) },
        enabled = canSave,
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

@Composable
private fun AboutCard(state: SettingsUiState) {
    VpnCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_about_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.settings_version, state.appVersion),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = stringResource(R.string.settings_data_directory, state.dataDirectory),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun DemoEngineCard() {
    VpnCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_demo_engine_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.settings_demo_engine_body),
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
    }
