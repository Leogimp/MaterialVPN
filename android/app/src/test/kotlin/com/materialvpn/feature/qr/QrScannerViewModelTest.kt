package com.materialvpn.feature.qr

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class QrScannerViewModelTest {
    @Test
    fun permissionResultGrantedUpdatesState() =
        runTest {
            val vm = QrScannerViewModel()
            vm.onEvent(QrScannerEvent.PermissionResult(true))
            assertEquals(QrPermissionState.Granted, vm.uiState.value.permissionState)
        }

    @Test
    fun invalidCodeSetsMessage() =
        runTest {
            val vm = QrScannerViewModel()
            vm.onEvent(QrScannerEvent.CodeScanned("not-a-link"))
            assertEquals(
                QrScreenMessageKey.InvalidCode,
                vm.uiState.value.message
                    ?.key,
            )
        }
}
