package com.custom.macchanger

import android.net.wifi.WifiInfo
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.io.File
import java.net.NetworkInterface

class XposedMacHook : IXposedHookLoadPackage {

    private fun readConfiguredMac(): String? {
        return try {
            val f = File("/data/local/tmp/custom_mac_active.txt")
            if (f.exists() && f.canRead()) {
                val mac = f.readText().trim().lowercase()
                if (Regex("^([0-9a-f]{2}:){5}[0-9a-f]{2}$").matches(mac)) mac else null
            } else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun macToBytes(mac: String): ByteArray {
        return mac.split(":").map { it.toInt(16).toByte() }.toByteArray()
    }

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        try {
            XposedHelpers.findAndHookMethod(
                WifiInfo::class.java,
                "getMacAddress",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val targetMac = readConfiguredMac() ?: return
                        param.result = targetMac
                    }
                }
            )
        } catch (t: Throwable) {
            XposedBridge.log("RootMacChanger hook WifiInfo error: ${t.message}")
        }

        try {
            XposedHelpers.findAndHookMethod(
                NetworkInterface::class.java,
                "getHardwareAddress",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val targetMac = readConfiguredMac() ?: return
                        val current = param.result as? ByteArray ?: return
                        if (current.size == 6) {
                            param.result = macToBytes(targetMac)
                        }
                    }
                }
            )
        } catch (t: Throwable) {
            XposedBridge.log("RootMacChanger hook NetworkInterface error: ${t.message}")
        }
    }
}
