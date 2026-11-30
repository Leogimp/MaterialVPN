package com.materialvpn.platform

import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

private const val ALWAYS_ON_VPN_APP = "always_on_vpn_app"

data class AlwaysOnVpnApp(
    val packageName: String,
    val label: String,
)

class AlwaysOnVpnAppReader(
    private val currentPackageName: String,
    private val readAlwaysOnPackageName: () -> String?,
    private val readAppLabel: (String) -> String?,
) {
    fun read(): AlwaysOnVpnApp? {
        val packageName =
            readAlwaysOnPackageName()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: return null
        if (packageName == currentPackageName) return null
        val label = readAppLabel(packageName)?.trim()?.takeIf { it.isNotEmpty() } ?: packageName
        return AlwaysOnVpnApp(packageName, label)
    }

    companion object {
        fun fromContext(context: Context): AlwaysOnVpnAppReader =
            AlwaysOnVpnAppReader(
                currentPackageName = context.packageName,
                readAlwaysOnPackageName = {
                    runCatching {
                        Settings.Secure.getString(
                            context.contentResolver,
                            Settings.Secure.ALWAYS_ON_VPN_APP,
                        )
                    }.getOrNull()
                },
                readAppLabel = { packageName ->
                    try {
                        context.packageManager
                            .getApplicationInfo(packageName, 0)
                            .loadLabel(context.packageManager)
                            ?.toString()
                    } catch (_: PackageManager.NameNotFoundException) {
                        null
                    } catch (_: SecurityException) {
                        null
                    }
                },
            )
    }
}
