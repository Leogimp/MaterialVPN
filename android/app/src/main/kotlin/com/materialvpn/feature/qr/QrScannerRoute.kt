package com.materialvpn.feature.qr

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun QrScannerRoute(
    onScanned: (String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: QrScannerViewModel = viewModel()
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    val analyzer = remember(viewModel) {
        QrAnalyzer(onQrCodeScanned = { value -> viewModel.onEvent(QrScannerEvent.CodeScanned(value)) })
    }

    // Collect one-shot results.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        viewModel.scannedText.collect { value -> onScanned(value) }
    }

    androidx.compose.runtime.LaunchedEffect(uiState.permissionState) {
        // no-op
    }

    QrScannerScreen(
        uiState = uiState,
        onEvent = { event ->
            when (event) {
                is QrScannerEvent.Cancel -> {
                    viewModel.onEvent(event)
                    onCancel()
                }
                is QrScannerEvent.OpenAppSettings -> {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                    context.startActivity(intent)
                }
                else -> viewModel.onEvent(event)
            }
        },
        analyzer = analyzer,
        modifier = modifier,
    )
}