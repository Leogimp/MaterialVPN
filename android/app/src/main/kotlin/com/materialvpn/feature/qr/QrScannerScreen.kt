package com.materialvpn.feature.qr

import android.app.Activity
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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

    // Prevent screen capture while the scanner is visible.
    DisposableEffect(Unit) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    val permissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { granted ->
            val permanentlyDenied =
                !granted &&
                    activity?.shouldShowRequestPermissionRationale(android.Manifest.permission.CAMERA) == false &&
                    uiState.permissionState == QrPermissionState.Denied
            onEvent(QrScannerEvent.PermissionResult(granted))
            if (!granted && permanentlyDenied) {
                onEvent(QrScannerEvent.PermissionResult(false))
            }
        }

    // Auto-request once when state is Unknown.
    var requested by remember { mutableStateOf(false) }
    if (!requested && uiState.permissionState == QrPermissionState.Unknown) {
        requested = true
    }

    Box(modifier = modifier.fillMaxSize()) {
        when (uiState.permissionState) {
            QrPermissionState.Granted, QrPermissionState.Unknown -> {
                if (uiState.permissionState == QrPermissionState.Granted) {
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
                } else {
                    // Rationale before prompt.
                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(stringResource(R.string.qr_camera_permission_rationale))
                        Button(
                            onClick = {
                                permissionLauncher.launch(android.Manifest.permission.CAMERA)
                            },
                            modifier = Modifier.padding(top = 16.dp),
                        ) {
                            Text(stringResource(R.string.qr_allow_camera))
                        }
                    }
                }
            }
            QrPermissionState.Denied -> {
                PermissionDeniedContent(
                    permanent = false,
                    onOpenSettings = { onEvent(QrScannerEvent.OpenAppSettings) },
                    onRequestPermission = { permissionLauncher.launch(android.Manifest.permission.CAMERA) },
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
                stringResource(R.string.qr_permission_denied)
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
