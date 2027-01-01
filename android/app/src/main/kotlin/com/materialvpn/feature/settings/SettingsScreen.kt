package com.materialvpn.feature.settings

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.materialvpn.R
import com.materialvpn.core.data.update.UpdateCheckResult
import com.materialvpn.core.domain.model.DnsMode
import com.materialvpn.core.domain.model.ThemeColor
import com.materialvpn.core.domain.model.TunStack
import com.materialvpn.platform.VpnTileService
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
                DnsSelector(state = state, onEvent = onEvent)
                SaveButton(state = state, onEvent = onEvent)
            }
            AppearanceCard(state = state, onEvent = onEvent)
            NotificationCard(state = state, onEvent = onEvent)
            QuickSettingsCard()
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
            UpdatesCard(state = state, onEvent = onEvent)
            AboutCard(state = state)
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

/**
 * DNS resolution mode: Auto (local resolver first, encrypted fallback),
 * Cloudflare (DNS-over-TLS through the tunnel) or Custom (user server IPs).
 * Follows the Save button like MTU and the TUN stack.
 */
@Composable
private fun DnsSelector(
    state: SettingsUiState,
    onEvent: (SettingsEvent) -> Unit,
) {
    Text(
        text = stringResource(R.string.settings_dns_label),
        style = MaterialTheme.typography.labelLarge,
    )
    val modes = DnsMode.entries
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        modes.forEachIndexed { index, mode ->
            SegmentedButton(
                selected = state.selectedDnsMode == mode,
                onClick = { onEvent(SettingsEvent.DnsModeChanged(mode)) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                label = { Text(dnsModeLabel(mode)) },
            )
        }
    }
    if (state.selectedDnsMode == DnsMode.CUSTOM) {
        TextField(
            value = state.customDnsText,
            onValueChange = { value -> onEvent(SettingsEvent.CustomDnsChanged(value)) },
            label = { Text(stringResource(R.string.settings_dns_custom_label)) },
            supportingText = { Text(stringResource(R.string.settings_dns_custom_hint)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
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
 * Tunnel notification visibility: one immediate-save switch. Off removes the
 * shade entry entirely — no Connecting/Connected state and no post-stop
 * Disconnected entry; a running session loses its entry right away too.
 */
@Composable
private fun NotificationCard(
    state: SettingsUiState,
    onEvent: (SettingsEvent) -> Unit,
) {
    VpnCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_notification_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.settings_notification_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = Dimens.CardContentGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.settings_notification_toggle),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = state.showNotification,
                onCheckedChange = { enabled -> onEvent(SettingsEvent.ShowNotificationToggled(enabled)) },
            )
        }
    }
}

/**
 * Opt-in beta feedback card mirroring the Windows "Protelemetry" card: the
 * commitment text, what is (and is not) shared, and an immediate-save switch.
 * The collector endpoint is not user-editable; the built-in self-hosted
 * default applies.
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
    }
}

/**
 * Update-check card mirroring the Windows "Updates" card: a "check on every
 * launch" switch plus a manual "Check for updates" button, and a "Download
 * update" button while a newer release exists (opens the GitHub releases page
 * in the browser — nothing is ever installed from inside the app).
 */
@Composable
private fun UpdatesCard(
    state: SettingsUiState,
    onEvent: (SettingsEvent) -> Unit,
) {
    val context = LocalContext.current
    VpnCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_updates_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.settings_updates_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = Dimens.CardContentGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.settings_updates_check_toggle),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = state.checkForUpdatesOnLaunch,
                onCheckedChange = { enabled -> onEvent(SettingsEvent.CheckOnLaunchToggled(enabled)) },
            )
        }
        val isChecking = state.updateCheck is UpdateCheckResult.Checking
        Button(
            onClick = { onEvent(SettingsEvent.CheckForUpdatesClicked) },
            enabled = !isChecking,
            modifier =
                Modifier
                    .padding(top = Dimens.CardContentGap)
                    .fillMaxWidth(),
        ) {
            Text(text = stringResource(R.string.settings_updates_check))
        }
        val available = state.updateCheck as? UpdateCheckResult.Available
        if (available != null) {
            Button(
                onClick = { openInBrowser(context, available.releaseUrl) },
                modifier =
                    Modifier
                        .padding(top = 8.dp)
                        .fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.settings_updates_download))
            }
        }
        state.updateCheck?.let { result ->
            Text(
                text = updateStatusText(result),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier =
                    Modifier
                        .padding(top = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** Opens the GitHub releases page in the browser; silently ignored when no browser exists. */
private fun openInBrowser(
    context: Context,
    url: String,
) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}

@Composable
private fun updateStatusText(result: UpdateCheckResult): String =
    when (result) {
        UpdateCheckResult.Checking -> stringResource(R.string.settings_updates_checking)
        UpdateCheckResult.Unreachable -> stringResource(R.string.settings_updates_unreachable)
        is UpdateCheckResult.UpToDate -> stringResource(R.string.settings_updates_up_to_date, result.currentVersion)
        is UpdateCheckResult.Available -> stringResource(R.string.settings_updates_available, result.latestVersion)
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

/**
 * Control-center entry: asks the system to show its "Add button" dialog for
 * the quick-settings tile (StatusBarManager.requestAddTileService, API 33+).
 * One UI 7's panel edit screen has no available-buttons pool, so without
 * this call third-party tiles are effectively unreachable there.
 */
@Composable
private fun QuickSettingsCard() {
    val context = LocalContext.current
    var result by remember { mutableStateOf<Int?>(null) }
    VpnCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_quick_settings_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.settings_quick_settings_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Button(
                onClick = {
                    requestTileAdd(
                        context,
                        ComponentName(context, VpnTileService::class.java),
                    ) { code -> result = code }
                },
                modifier =
                    Modifier
                        .padding(top = Dimens.CardContentGap)
                        .fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.settings_quick_settings_add))
            }
            result?.let { code ->
                Text(
                    text = stringResource(tileAddResultMessage(code)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        } else {
            Text(
                text = stringResource(R.string.settings_quick_settings_unsupported),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun tileAddResultMessage(code: Int): Int =
    when (code) {
        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> R.string.settings_quick_settings_done
        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> R.string.settings_quick_settings_added
        else -> R.string.settings_quick_settings_not_added
    }

/** Asks the system to show its "Add button?" dialog for the quick-settings tile. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun requestTileAdd(
    context: Context,
    componentName: ComponentName,
    onResult: (Int) -> Unit,
) {
    val manager = context.getSystemService(StatusBarManager::class.java)
    if (manager == null) {
        onResult(-1)
        return
    }
    runCatching {
        manager.requestAddTileService(
            componentName,
            context.getString(R.string.app_name),
            Icon.createWithResource(context, R.drawable.ic_tile_vpn),
            ContextCompat.getMainExecutor(context),
        ) { code -> onResult(code) }
    }.onFailure { onResult(-1) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceCard(
    state: SettingsUiState,
    onEvent: (SettingsEvent) -> Unit,
) {
    val supportsDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val options =
        buildList {
            // Show Dynamic when supported, or when it's already selected (e.g. restored
            // setting on an older device) so the user can see and change it.
            if (supportsDynamic || state.selectedThemeColor == ThemeColor.DYNAMIC) add(ThemeColor.DYNAMIC)
            add(ThemeColor.PURPLE)
            add(ThemeColor.BLUE)
            add(ThemeColor.GREEN)
            add(ThemeColor.RED)
            add(ThemeColor.ORANGE)
        }

    VpnCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_appearance_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.settings_appearance_color),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            options.forEach { color ->
                ColorSwatch(
                    color = color,
                    selected = state.selectedThemeColor == color,
                    onClick = { onEvent(SettingsEvent.ThemeColorSelected(color)) },
                )
            }
        }
    }
}

@Composable
private fun ColorSwatch(
    color: ThemeColor,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val label = stringResource(color.labelRes())
    val selectedLabel = stringResource(R.string.settings_color_selected)
    val borderColor =
        if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant
    val borderWidth = if (selected) 2.dp else 1.dp

    Box(
        modifier =
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .border(borderWidth, borderColor, CircleShape)
                .clickable(onClick = onClick)
                .semantics {
                    contentDescription = if (selected) "$label, $selectedLabel" else label
                    this.selected = selected
                },
        contentAlignment = Alignment.Center,
    ) {
        if (color == ThemeColor.DYNAMIC) {
            DynamicColorSwatch()
        } else {
            Surface(
                color = color.previewColor(),
                modifier = Modifier.fillMaxSize(),
                shape = CircleShape,
            ) {}
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = if (color == ThemeColor.DYNAMIC) Color.White else color.onPreviewColor(),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun DynamicColorSwatch() {
    // Multicolor circle to represent the system Material You palette.
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawCircle(
            brush =
                Brush.sweepGradient(
                    listOf(
                        Color(0xFF4F8BFF),
                        Color(0xFF34C759),
                        Color(0xFFFFCC00),
                        Color(0xFFFF6B6B),
                        Color(0xFFB388FF),
                        Color(0xFF4F8BFF),
                    ),
                ),
        )
    }
}

private fun ThemeColor.labelRes(): Int =
    when (this) {
        ThemeColor.DYNAMIC -> R.string.settings_color_dynamic
        ThemeColor.PURPLE -> R.string.settings_color_purple
        ThemeColor.BLUE -> R.string.settings_color_blue
        ThemeColor.GREEN -> R.string.settings_color_green
        ThemeColor.RED -> R.string.settings_color_red
        ThemeColor.ORANGE -> R.string.settings_color_orange
    }

private fun ThemeColor.previewColor(): Color =
    when (this) {
        ThemeColor.DYNAMIC -> Color.Unspecified
        ThemeColor.PURPLE -> Color(0xFFD0BCFF)
        ThemeColor.BLUE -> Color(0xFFB7C4FF)
        ThemeColor.GREEN -> Color(0xFFA8D5A2)
        ThemeColor.RED -> Color(0xFFFFB4AB)
        ThemeColor.ORANGE -> Color(0xFFFFB77F)
    }

private fun ThemeColor.onPreviewColor(): Color =
    when (this) {
        ThemeColor.DYNAMIC -> Color.White
        ThemeColor.PURPLE -> Color(0xFF381E72)
        ThemeColor.BLUE -> Color(0xFF1E2D61)
        ThemeColor.GREEN -> Color(0xFF14380F)
        ThemeColor.RED -> Color(0xFF561E19)
        ThemeColor.ORANGE -> Color(0xFF4D2600)
    }

@Composable
private fun stackLabel(stack: TunStack): String =
    when (stack) {
        TunStack.SYSTEM -> stringResource(R.string.settings_stack_system)
        TunStack.GVISOR -> stringResource(R.string.settings_stack_gvisor)
        TunStack.MIXED -> stringResource(R.string.settings_stack_mixed)
    }

@Composable
private fun dnsModeLabel(mode: DnsMode): String =
    when (mode) {
        DnsMode.AUTO -> stringResource(R.string.settings_dns_auto)
        DnsMode.CLOUDFLARE -> stringResource(R.string.settings_dns_cloudflare)
        DnsMode.CUSTOM -> stringResource(R.string.settings_dns_custom)
    }

@Composable
private fun messageText(message: ScreenMessage): String =
    when (message.key) {
        ScreenMessageKey.SAVED -> stringResource(R.string.settings_saved)
        ScreenMessageKey.SAVE_FAILED -> stringResource(R.string.settings_save_failed)
        ScreenMessageKey.LOAD_FAILED -> stringResource(R.string.settings_load_failed)
    }
