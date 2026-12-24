package com.dx9901mk5.twsheadphones.codec

import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * CompanionDeviceManager（CDM）裝置關聯工具（沿用自 DXCodecMaster）。
 *
 * 經使用者於系統彈窗按「允許」一次後，Android 藍牙堆疊會允許本 App 對該耳機呼叫
 * BluetoothA2dp.getCodecStatus() 與 setCodecConfigPreference()，不需 Shizuku。
 */
object CdmHelper {

    fun isSupported(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)

    private fun cdm(context: Context): CompanionDeviceManager? = try {
        context.getSystemService(CompanionDeviceManager::class.java)
    } catch (_: Throwable) {
        null
    }

    fun isAssociated(context: Context, address: String?): Boolean {
        if (address.isNullOrBlank() || !isSupported(context)) return false
        val mgr = cdm(context) ?: return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                mgr.myAssociations.any { info: AssociationInfo ->
                    info.deviceMacAddress?.toString()?.equals(address, ignoreCase = true) == true
                }
            } else {
                @Suppress("DEPRECATION")
                mgr.associations.any { it.equals(address, ignoreCase = true) }
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun requestAssociation(
        context: Context,
        address: String,
        onIntentSender: (IntentSender) -> Unit,
        onCreated: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val mgr = cdm(context)
        if (mgr == null || !isSupported(context)) {
            onError("CompanionDeviceManager unavailable")
            return
        }
        val request = try {
            AssociationRequest.Builder()
                .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(address).build())
                .setSingleDevice(true)
                .build()
        } catch (t: Throwable) {
            onError(t.message ?: "AssociationRequest failed")
            return
        }

        val callback = object : CompanionDeviceManager.Callback() {
            @Deprecated("Deprecated in API 33")
            override fun onDeviceFound(intentSender: IntentSender) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    onIntentSender(intentSender)
                }
            }

            override fun onAssociationPending(intentSender: IntentSender) {
                onIntentSender(intentSender)
            }

            override fun onAssociationCreated(associationInfo: AssociationInfo) {
                onCreated()
            }

            override fun onFailure(error: CharSequence?) {
                onError(error?.toString() ?: "association failed")
            }
        }

        try {
            mgr.associate(request, callback, Handler(Looper.getMainLooper()))
        } catch (t: Throwable) {
            onError(t.message ?: "associate failed")
        }
    }
}
