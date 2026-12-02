# UI Contract

## Platform rules

- Kotlin and Jetpack Compose with Material 3.
- minSdk 26, target/compile 36.
- Dark purple fallback is the Windows parity baseline.
- Android 12+ may use dynamic color while preserving semantic roles.
- Use sp for text, dp for layout, and Material theme tokens.
- Use one Material icon family.
- No Segoe MDL2 glyphs or emoji icons.
- No component may hardcode a color hex value.

## Layout

| Width | Navigation | Content |
| --- | --- | --- |
| Compact, below 600 dp | `NavigationBar` | Single column; cards may form two-column metric rows |
| Medium, 600–839 dp | `NavigationRail` | Bounded content width; cards reflow when labels require it |
| Expanded, 840 dp and above | `NavigationRail` | Home may use orb/status and config/metrics panes; forms stay within a readable maximum width |

Add Config and QR are modal full-screen destinations. They hide top-level navigation and handle system-bar insets.

## Navigation contract

```kotlin
enum class TopLevelDestination {
    HOME,
    CONFIGS,
    STATS,
    SETTINGS,
}

enum class ModalDestination {
    ADD_CONFIG,
    QR_SCANNER,
}
```

Navigation Compose owns the back stack. Each top-level destination preserves its own navigation entry state. Add Config returns to the previous destination after successful import or cancel. QR returns the scanned text to Add Config and emits it once.

## Shared presentation components

Wave 1 owns these APIs. Feature agents consume them without editing their implementations.

```kotlin
@Composable
fun VpnCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
)

@Composable
fun VpnScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
)

@Composable
fun StatusBadge(
    text: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
)

@Composable
fun MetricCard(
    label: String,
    value: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
)

@Composable
fun ProfileTile(
    title: String,
    subtitle: String,
    latencyText: String,
    selected: Boolean,
    onClick: () -> Unit,
    onConnect: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
)

@Composable
fun ImportOptionCard(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
)

@Composable
fun StatePlaceholder(
    icon: ImageVector,
    title: String,
    body: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
)
```

`StatusTone` contains semantic variants such as neutral, active, busy, and error. Components pair each tone with text or an icon.

## Messages

Feature states use a secret-free message model. Each feature maps message keys and arguments to its own string resources.

```kotlin
enum class ScreenMessageTone {
    INFO,
    ERROR,
}

data class ScreenMessage(
    val key: ScreenMessageKey,
    val tone: ScreenMessageTone,
    val args: List<String> = emptyList(),
)
```

Implementations may define a feature-specific `ScreenMessageKey`, but they must not place raw exception text, subscription URLs, or profile links in messages.

## Home

```kotlin
data class HomeUiState(
    val tunnelState: TunnelState,
    val tunnelMode: TunnelMode,
    val currentProfileName: String?,
    val latencyMs: Int?,
    val downloadMbps: Double,
    val uploadMbps: Double,
    val statsAvailable: Boolean,
    val message: ScreenMessage? = null,
)

sealed interface HomeEvent {
    data object ToggleTunnel : HomeEvent
    data object OpenConfigs : HomeEvent
    data object DismissMessage : HomeEvent
}
```

Requirements:

- Map every tunnel state to localized text.
- Show a persistent Demo badge while `tunnelMode == DEMO`.
- Show “Simulated connection; no traffic is routed” while demo state is `CONNECTED`.
- Disable repeated toggle input while `STOPPING`.
- Use the repository-selected profile; Home does not own a second selection.
- Orb and curls use theme colors and `rememberReducedMotion()`.
- Orb semantics expose Connect/Disconnect and state. Curls are decorative.
- No selection opens Configs and shows an informational message.

## Configs

```kotlin
data class ConfigsUiState(
    val groups: List<ConfigGroup>,
    val selectedGroupId: ConfigGroupId?,
    val selectedProfileId: ProfileId?,
    val isRefreshing: Boolean,
    val isPinging: Boolean,
    val pingingProfileIds: Set<ProfileId>,
    val tunnelActive: Boolean,
    val message: ScreenMessage? = null,
    val pendingDeleteProfile: StoredProfile? = null,
)

sealed interface ConfigsEvent {
    data class SelectGroup(val groupId: ConfigGroupId) : ConfigsEvent
    data class SelectProfile(val profileId: ProfileId) : ConfigsEvent
    data class Connect(val profileId: ProfileId) : ConfigsEvent
    data class RequestDelete(val profileId: ProfileId) : ConfigsEvent
    data object ConfirmDelete : ConfigsEvent
    data object CancelDelete : ConfigsEvent
    data object AddConfig : ConfigsEvent
    data object RefreshSubscriptions : ConfigsEvent
    data object PingSelectedGroup : ConfigsEvent
    data object DismissMessage : ConfigsEvent
}
```

Requirements:

- Use a lazy horizontal tab row and lazy profile list.
- Keep Manual hidden when absent.
- Keep empty subscription tabs visible.
- Show selected state with background plus semantics.
- Provide visible Connect and Delete actions.
- Confirm deletion. Reject deletion while the tunnel is active.
- Show per-profile ping progress and timeout text.
- Update and Ping jobs cancel when the ViewModel clears or a newer job replaces them.

## Statistics

```kotlin
data class StatsUiState(
    val sessionDurationSeconds: Long,
    val downloadedBytes: Long,
    val uploadedBytes: Long,
    val downloadMbps: Double,
    val uploadMbps: Double,
    val currentProfileName: String?,
    val latencyMs: Int?,
    val libraryProfileCount: Int,
    val statsStatus: TunnelStatsStatus,
    val statsSource: TunnelStatsSourceKind,
    val message: ScreenMessage? = null,
)

sealed interface StatsEvent {
    data object DismissMessage : StatsEvent
}
```

Requirements:

- Derive session duration from `TunnelSession.startedAtElapsedRealtime`.
- Reset displayed session values when no session exists.
- Distinguish `IDLE`, `AVAILABLE`, and `UNAVAILABLE`.
- Label simulated counters.
- Use locale-aware duration, byte, and speed formatting.
- Library count uses a plural resource.

## Settings

```kotlin
data class SettingsUiState(
    val mtuText: String,
    val selectedStack: TunStack,
    val mtuError: Boolean,
    val isSaving: Boolean,
    val appVersion: String,
    val dataDirectory: String,
    val tunnelMode: TunnelMode,
    val message: ScreenMessage? = null,
)

sealed interface SettingsEvent {
    data class MtuChanged(val value: String) : SettingsEvent
    data class StackChanged(val stack: TunStack) : SettingsEvent
    data object Save : SettingsEvent
    data object DismissMessage : SettingsEvent
}
```

Requirements:

- Numeric keyboard for MTU.
- Persistent label and inline error.
- Save is disabled for invalid MTU or while saving.
- Stack uses a single-choice segmented control.
- Saved settings apply on the next connection.
- About displays the real Android version and app-private data directory.

## Add Config

```kotlin
data class AddConfigUiState(
    val input: String,
    val message: ScreenMessage? = null,
    val isAdding: Boolean,
    val canAdd: Boolean,
)

sealed interface AddConfigEvent {
    data class InputChanged(val value: String) : AddConfigEvent
    data object ScanQr : AddConfigEvent
    data class DocumentSelected(val uri: Uri) : AddConfigEvent
    data object ImportClipboard : AddConfigEvent
    data object ConfirmAdd : AddConfigEvent
    data object Cancel : AddConfigEvent
    data object DismissMessage : AddConfigEvent
}
```

Requirements:

- Save the draft through `SavedStateHandle`.
- Focus the input on entry and return focus to the Add action on close when the platform supports it.
- IME Add confirms only while the input action is active.
- Back/Escape semantics cancel without importing.
- File/clipboard reads use `ImportInputParser`.
- QR fills input and shows success; the user still presses Add.
- Disable Add for blank input and during mutation.
- Use a polite live region for hint/error text.

## QR scanner

```kotlin
sealed interface QrPermissionState {
    data object Unknown : QrPermissionState
    data object Granted : QrPermissionState
    data object Denied : QrPermissionState
    data object PermanentlyDenied : QrPermissionState
}

data class QrScannerUiState(
    val permissionState: QrPermissionState,
    val torchEnabled: Boolean,
    val torchAvailable: Boolean,
    val message: ScreenMessage? = null,
)

sealed interface QrScannerEvent {
    data object PermissionResult(val granted: Boolean) : QrScannerEvent
    data object ToggleTorch : QrScannerEvent
    data class CodeScanned(val value: String) : QrScannerEvent
    data object Cancel : QrScannerEvent
    data object OpenAppSettings : QrScannerEvent
}
```

Requirements:

- Explain camera use before the system prompt.
- Offer manual/file/clipboard fallback after denial.
- Use CameraX lifecycle-aware analysis and release resources on exit.
- Emit the first valid QR result once, then stop analysis.
- Validate the result through `ImportInputParser` before returning it.
- Provide content descriptions for torch, close, permission, and error controls.

## Lifecycle

- ViewModels use `viewModelScope`.
- Screens collect state with `collectAsStateWithLifecycle`.
- Repositories, controller, and stats source live at application scope.
- No screen starts a background poll in `GlobalScope`.
- Session duration comes from monotonic time, not a UI tick count.
- Add Config uses `SavedStateHandle` for draft state.
- Process death restores persisted data and navigation state, but the demo tunnel starts disconnected.

## Accessibility and strings

- Every feature owns a `strings_<feature>.xml` file.
- Resource names carry a feature prefix.
- Use plurals for profile counts and formatted strings for variable values.
- Do not concatenate translated phrases.
- Every interactive node has a localized name and role.
- Headings use heading semantics.
- Errors use polite live semantics.
- Touch targets measure at least 48×48 dp with 8 dp separation.
- Font scale 2.0 must not clip primary actions or status text.
- RTL mirrors navigation, tabs, cards, and form layouts.
- Reduced motion removes orb spin/pulse and curl draw/retract animation.

## Preview and test contract

Each feature exposes a stateless screen plus a route wrapper. Previews and Compose tests inject `UiState` and event callbacks. ViewModel tests use the shared fakes from Wave 1.

Tests cover loading, empty, error, active tunnel, no selection, long names, large fonts, RTL, reduced motion, and repeated events.
