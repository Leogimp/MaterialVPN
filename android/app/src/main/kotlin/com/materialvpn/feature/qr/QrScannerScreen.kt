package com.materialvpn.feature.qr

import android.app.Activity
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageAnalysis
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.withResumed
import com.materialvpn.R

@Composable
fun QrScannerScreen(
    uiState: QrScannerUiState,
    onEvent: (QrScannerEvent) -> Unit,
    analyzer: ImageAnalysis.Analyzer? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentPermissionState by rememberUpdatedState(uiState.permissionState)
    val cameraPermission = android.Manifest.permission.CAMERA

    // Prevent screen capture while the scanner is visible.
    DisposableEffect(Unit) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    // Re-evaluate the real OS permission on entry and on every ON_RESUME so the
    // state stays authoritative across permission-dialog and app-settings returns.
    val syncPermissionState = {
        val state =
            when {
                ContextCompat.checkSelfPermission(context, cameraPermission) ==
                    PackageManager.PERMISSION_GRANTED -> QrPermissionState.Granted
                activity
                    ?.shouldShowRequestPermissionRationale(cameraPermission) == true -> QrPermissionState.Denied
                currentPermissionState != QrPermissionState.Unknown -> QrPermissionState.PermanentlyDenied
                else -> QrPermissionState.Unknown
            }
        if (state != currentPermissionState) {
            onEvent(QrScannerEvent.PermissionChecked(state))
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    syncPermissionState()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        syncPermissionState()
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { granted ->
            val permanentlyDenied =
                !granted &&
                    activity?.shouldShowRequestPermissionRationale(cameraPermission) == false
            onEvent(QrScannerEvent.PermissionResult(granted, permanentlyDenied))
        }

    // First-ever ask: fire the system dialog straight away when the OS state
    // is not yet determined, instead of staging a rationale screen first.
    // The launch waits for RESUMED so the dialog never opens mid-transition.
    LaunchedEffect(uiState.permissionState) {
        if (uiState.permissionState != QrPermissionState.Unknown) return@LaunchedEffect
        val granted =
            ContextCompat.checkSelfPermission(context, cameraPermission) ==
                PackageManager.PERMISSION_GRANTED
        val showedRationale = activity?.shouldShowRequestPermissionRationale(cameraPermission) == true
        if (!granted && !showedRationale) {
            lifecycleOwner.lifecycle.withResumed {
                permissionLauncher.launch(cameraPermission)
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        when (uiState.permissionState) {
            QrPermissionState.Granted -> {
                if (analyzer != null) {
                    QrScannerPreview(
                        analyzer = analyzer,
                        torchEnabled = uiState.torchEnabled,
                        onTorchAvailable = { /* handled by VM via state if needed */ },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (uiState.torchAvailable) {
                    IconButton(
                        onClick = { onEvent(QrScannerEvent.ToggleTorch) },
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(16.dp)
                                .semantics { contentDescription = context.getString(R.string.qr_toggle_torch) },
                    ) {
                        Icon(Icons.Filled.FlashlightOn, contentDescription = null)
                    }
                }
            }
            QrPermissionState.Unknown -> Unit
            QrPermissionState.Denied -> {
                PermissionDeniedContent(
                    permanent = false,
                    onOpenSettings = { onEvent(QrScannerEvent.OpenAppSettings) },
                    onRequestPermission = { permissionLauncher.launch(cameraPermission) },
                )
            }
            QrPermissionState.PermanentlyDenied -> {
                PermissionDeniedContent(
                    permanent = true,
                    onOpenSettings = { onEvent(QrScannerEvent.OpenAppSettings) },
                    onRequestPermission = { },
                )
            }
        }

        IconButton(
            onClick = { onEvent(QrScannerEvent.Cancel) },
            modifier =
                Modifier
                    .align(Alignment.TopStart)
                    .padding(16.dp)
                    .semantics { contentDescription = context.getString(R.string.qr_close) },
        ) {
            Icon(Icons.Filled.Close, contentDescription = null)
        }

        uiState.message?.let { msg ->
            Text(
                text =
                    when (msg.key) {
                        QrScreenMessageKey.InvalidCode -> stringResource(R.string.qr_invalid_code)
                        QrScreenMessageKey.ScanSuccess -> stringResource(R.string.qr_scan_success)
                        else -> ""
                    },
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(24.dp),
                color =
                    if (msg.tone == ScreenMessageTone.ERROR) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
            )
        }
    }
}

@Composable
private fun PermissionDeniedContent(
    permanent: Boolean,
    onOpenSettings: () -> Unit,
    onRequestPermission: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            if (permanent) {
                stringResource(R.string.qr_permission_permanently_denied)
            } else {
                stringResource(R.string.qr_camera_permission_rationale)
            },
        )
        if (permanent) {
            Button(onClick = onOpenSettings, modifier = Modifier.padding(top = 16.dp)) {
                Text(stringResource(R.string.qr_open_settings))
            }
        } else {
            Button(onClick = onRequestPermission, modifier = Modifier.padding(top = 16.dp)) {
                Text(stringResource(R.string.qr_allow_camera))
            }
        }
        Text(
            stringResource(R.string.qr_manual_fallback_hint),
            modifier = Modifier.padding(top = 16.dp),
        )
    }
}
