package com.materialvpn.feature.addconfig

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.materialvpn.R
import com.materialvpn.ui.components.ImportOptionCard
import com.materialvpn.ui.components.VpnScaffold
import com.materialvpn.ui.theme.MaterialVpnTheme

/**
 * Overlay-style modal over the navigation, mirroring the Windows add panel:
 * a back/cancel header, the import options row (QR, file, clipboard), an
 * "or paste a link" divider, the link input with placeholder, a reserved
 * hint/error line, and a Cancel / Add action bar pinned to the bottom.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddConfigScreen(
    state: AddConfigUiState,
    onEvent: (AddConfigEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri?.let { onEvent(AddConfigEvent.DocumentSelected(it)) }
        }

    VpnScaffold(
        modifier = modifier,
        title = stringResource(R.string.add_config_title),
        navigationIcon = {
            IconButton(onClick = { onEvent(AddConfigEvent.Cancel) }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.add_config_cancel),
                )
            }
        },
        bottomBar = {
            Column {
                HorizontalDivider()
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = { onEvent(AddConfigEvent.Cancel) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.add_config_cancel))
                    }
                    Button(
                        onClick = { onEvent(AddConfigEvent.ConfirmAdd) },
                        enabled = state.canAdd && !state.isAdding,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.add_config_add))
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.add_config_import_options),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() },
            )

            // IntrinsicSize.Min makes the row as tall as the tallest card
            // (e.g. a 2-line "From clipboard" label) and fillMaxHeight stretches
            // the other two to match, so all icon tiles align at the top.
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ImportOptionCard(
                    icon = Icons.Default.QrCodeScanner,
                    label = stringResource(R.string.add_config_scan_qr),
                    onClick = { onEvent(AddConfigEvent.ScanQr) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                ImportOptionCard(
                    icon = Icons.Default.Description,
                    label = stringResource(R.string.add_config_import_file),
                    onClick = { launcher.launch(arrayOf("*/*")) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                ImportOptionCard(
                    icon = Icons.Default.ContentPaste,
                    label = stringResource(R.string.add_config_import_clipboard),
                    onClick = { onEvent(AddConfigEvent.ImportClipboard) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HorizontalDivider(modifier = Modifier.weight(1f))
                Text(
                    text = stringResource(R.string.add_config_or_paste),
                    style = MaterialTheme.typography.labelLarge,
                )
                HorizontalDivider(modifier = Modifier.weight(1f))
            }

            OutlinedTextField(
                value = state.input,
                onValueChange = { onEvent(AddConfigEvent.InputChanged(it)) },
                label = { Text(stringResource(R.string.add_config_input_label)) },
                placeholder = { Text(stringResource(R.string.add_config_input_hint)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions =
                    KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                    ),
                keyboardActions =
                    KeyboardActions(
                        // Done always confirms; a blank input surfaces the
                        // explanation instead of doing nothing.
                        onDone = { onEvent(AddConfigEvent.ConfirmAdd) },
                    ),
            )

            // Reserved hint/error line so the layout never jumps when a
            // message appears; errors carry a glyph prefix beyond color.
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 34.dp),
            ) {
                state.message?.let { msg ->
                    Text(
                        text = messageText(msg),
                        color =
                            if (msg.tone == ScreenMessageTone.ERROR) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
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
            AddConfigMessageKey.STORAGE_FAILED -> R.string.add_config_storage_failed
            AddConfigMessageKey.QR_IMPORTED -> R.string.add_config_qr_imported
            AddConfigMessageKey.IMPORT_SUCCESS -> R.string.add_config_import_success
            AddConfigMessageKey.BLANK_INPUT -> R.string.add_config_blank_input
            null -> return ""
        }
    val text = stringResource(resId)
    return if (message.tone == ScreenMessageTone.ERROR) "✕ $text" else text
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
