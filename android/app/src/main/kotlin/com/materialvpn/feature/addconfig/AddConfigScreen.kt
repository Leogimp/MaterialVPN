package com.materialvpn.feature.addconfig

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.materialvpn.R
import com.materialvpn.ui.components.ImportOptionCard
import com.materialvpn.ui.components.VpnScreenHeader
import com.materialvpn.ui.theme.MaterialVpnTheme

@Composable
fun AddConfigScreen(
    state: AddConfigUiState,
    onEvent: (AddConfigEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri?.let { onEvent(AddConfigEvent.DocumentSelected(it)) }
        }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        VpnScreenHeader(title = stringResource(R.string.add_config_title))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ImportOptionCard(
                icon = Icons.Default.Description,
                label = stringResource(R.string.add_config_import_file),
                onClick = { launcher.launch(arrayOf("*/*")) },
            )
            ImportOptionCard(
                icon = Icons.Default.ContentPaste,
                label = stringResource(R.string.add_config_import_clipboard),
                onClick = { onEvent(AddConfigEvent.ImportClipboard) },
            )
            ImportOptionCard(
                icon = Icons.Default.QrCodeScanner,
                label = stringResource(R.string.add_config_scan_qr),
                onClick = { onEvent(AddConfigEvent.ScanQr) },
            )
        }

        OutlinedTextField(
            value = state.input,
            onValueChange = { onEvent(AddConfigEvent.InputChanged(it)) },
            label = { Text(stringResource(R.string.add_config_input_label)) },
            placeholder = { Text(stringResource(R.string.add_config_input_hint)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = false,
            keyboardOptions =
                androidx.compose.foundation.text.KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                ),
            keyboardActions =
                androidx.compose.foundation.text.KeyboardActions(
                    onDone = {
                        if (state.canAdd) onEvent(AddConfigEvent.ConfirmAdd)
                    },
                ),
        )

        state.message?.let { msg ->
            val text = messageText(msg)
            Text(
                text = text,
                color =
                    if (msg.tone ==
                        ScreenMessageTone.ERROR
                    ) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { onEvent(AddConfigEvent.ConfirmAdd) },
                enabled = state.canAdd && !state.isAdding,
            ) {
                Text(stringResource(R.string.add_config_add))
            }
            TextButton(onClick = { onEvent(AddConfigEvent.Cancel) }) {
                Text(stringResource(R.string.add_config_cancel))
            }
        }
    }
}

@Composable
private fun messageText(message: ScreenMessage): String {
    val resId =
        when (message.key as? AddConfigMessageKey) {
            AddConfigMessageKey.READ_TOO_LARGE -> R.string.add_config_read_too_large
            AddConfigMessageKey.READ_UNREADABLE -> R.string.add_config_read_unreadable
            AddConfigMessageKey.CLIPBOARD_UNAVAILABLE -> R.string.add_config_clipboard_unavailable
            AddConfigMessageKey.INVALID_PROFILE_LINK -> R.string.add_config_invalid_profile_link
            AddConfigMessageKey.INVALID_SUBSCRIPTION_URL -> R.string.add_config_invalid_subscription_url
            AddConfigMessageKey.DUPLICATE -> R.string.add_config_duplicate
            AddConfigMessageKey.QR_IMPORTED -> R.string.add_config_qr_imported
            AddConfigMessageKey.IMPORT_SUCCESS -> R.string.add_config_import_success
            null -> R.string.add_config_input_hint
        }
    return stringResource(resId)
}

@Composable
fun AddConfigRoute(
    viewModel: AddConfigViewModel,
    onClose: () -> Unit = {},
    onScanQr: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                AddConfigEffect.Close -> onClose()
                AddConfigEffect.OpenQrScanner -> onScanQr()
            }
        }
    }
    AddConfigScreen(state = state, onEvent = viewModel::onEvent, modifier = modifier)
}

@Composable
fun AddConfigPreview() {
    MaterialVpnTheme {
        AddConfigScreen(
            state = AddConfigUiState(input = "vless://example", canAdd = true),
            onEvent = {},
        )
    }
}
