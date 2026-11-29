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
    fun permissionResultDeniedUpdatesState() =
        runTest {
            val vm = QrScannerViewModel()
            vm.onEvent(QrScannerEvent.PermissionResult(false))
            assertEquals(QrPermissionState.Denied, vm.uiState.value.permissionState)
        }

    @Test
    fun permissionResultPermanentlyDeniedUpdatesState() =
        runTest {
            val vm = QrScannerViewModel()
            vm.onEvent(QrScannerEvent.PermissionResult(false, permanentlyDenied = true))
            assertEquals(QrPermissionState.PermanentlyDenied, vm.uiState.value.permissionState)
        }

    @Test
    fun setPermissionStateGrantedUpdatesState() =
        runTest {
            val vm = QrScannerViewModel()
            vm.setPermissionState(QrPermissionState.Granted)
            assertEquals(QrPermissionState.Granted, vm.uiState.value.permissionState)
        }

    @Test
    fun permissionCheckedPushesRealState() =
        runTest {
            val vm = QrScannerViewModel()
            vm.onEvent(QrScannerEvent.PermissionChecked(QrPermissionState.PermanentlyDenied))
            assertEquals(QrPermissionState.PermanentlyDenied, vm.uiState.value.permissionState)
        }

    @Test
    fun permissionCheckedGrantedClearsStaleMessage() =
        runTest {
            val vm = QrScannerViewModel()
            vm.onEvent(QrScannerEvent.PermissionResult(false))
            vm.onEvent(QrScannerEvent.PermissionChecked(QrPermissionState.Granted))
            assertEquals(QrPermissionState.Granted, vm.uiState.value.permissionState)
            assertEquals(null, vm.uiState.value.message)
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
