package com.custom.macchanger

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.textfield.TextInputEditText
import java.io.DataOutputStream
import kotlin.random.Random

class MainActivity : AppCompatActivity() {
    private lateinit var tvRealMac: TextView
    private lateinit var tvCurrentMac: TextView
    private lateinit var spinnerVendor: Spinner
    private lateinit var etNewMac: TextInputEditText
    private lateinit var layoutHistory: LinearLayout

    private val wifiNvPath = "/mnt/vendor/nvdata/APCFG/APRDEB/WIFI"
    private val mainHandler = Handler(Looper.getMainLooper())

    private val vendors = mapOf(
        "عشوائي عام" to "",
        "Samsung" to "02:16:3e",
        "Apple" to "02:23:6c",
        "Xiaomi" to "02:9e:c8",
        "Huawei" to "02:46:4b",
        "Intel" to "02:15:00"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        tvRealMac = findViewById(R.id.tvRealMac)
        tvCurrentMac = findViewById(R.id.tvCurrentMac)
        spinnerVendor = findViewById(R.id.spinnerVendor)
        etNewMac = findViewById(R.id.etNewMac)
        layoutHistory = findViewById(R.id.layoutHistory)

        spinnerVendor.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, vendors.keys.toList())
        initMacInfo()
        loadHistory()

        findViewById<Button>(R.id.btnGenerate).setOnClickListener {
            etNewMac.setText(generateMac(vendors[spinnerVendor.selectedItem.toString()] ?: ""))
        }
        findViewById<Button>(R.id.btnApplyRuntime).setOnClickListener {
            val mac = etNewMac.text.toString().trim().lowercase()
            if (isValidMac(mac)) applyMac(mac, persistOnBoot = false) else Toast.makeText(this, "صيغة الماك غير صحيحة", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnApply).setOnClickListener {
            val mac = etNewMac.text.toString().trim().lowercase()
            if (isValidMac(mac)) applyMac(mac, persistOnBoot = true) else Toast.makeText(this, "صيغة الماك غير صحيحة", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnSaveProfile).setOnClickListener {
            val mac = etNewMac.text.toString().trim().lowercase()
            if (isValidMac(mac)) showSaveDialog(mac) else Toast.makeText(this, "أدخل ماك صحيح أولاً", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnRestore).setOnClickListener { restoreRealMac() }
    }

    private fun macToHexEscapes(mac: String): String {
        return mac.split(":").joinToString("") { "\\x$it" }
    }

    private fun readWlanMac(): String {
        return try {
            Runtime.getRuntime().exec(arrayOf("su", "-c", "cat /sys/class/net/wlan0/address 2>/dev/null"))
                .inputStream.bufferedReader().readText().trim().lowercase()
        } catch (e: Exception) {
            ""
        }
    }

    private fun initMacInfo() {
        val prefs = getSharedPreferences("mac_prefs", Context.MODE_PRIVATE)
        val rawMac = readWlanMac()
        val currentMac = if (rawMac.contains(":")) rawMac else "غير متاح أو بلا روت"
        if (!prefs.contains("real_mac") && rawMac.contains(":")) {
            prefs.edit().putString("real_mac", rawMac).apply()
        }
        tvRealMac.text = "الماك الأصلي: ${prefs.getString("real_mac", "غير معروف")}"
        tvCurrentMac.text = "الماك الحالي: $currentMac"
    }

    private fun generateMac(prefix: String): String {
        val hex = "0123456789abcdef"
        val even = "02468ace"
        val sb = StringBuilder()
        if (prefix.isNotEmpty()) sb.append(prefix) else sb.append(hex[Random.nextInt(16)]).append(even[Random.nextInt(8)])
        val count = if (prefix.isNotEmpty()) 3 else 5
        for (i in 1..count) sb.append(":").append(hex[Random.nextInt(16)]).append(hex[Random.nextInt(16)])
        return sb.toString()
    }

    private fun isValidMac(mac: String) = Regex("^[0-9a-f][02468ace]:([0-9a-f]{2}:){4}[0-9a-f]{2}$").matches(mac)

    private fun applyMac(mac: String, persistOnBoot: Boolean) {
        try {
            getSharedPreferences("mac_prefs", Context.MODE_PRIVATE).edit().putString("active_mac", mac).apply()
            val hexEscapes = macToHexEscapes(mac)
            val bootScript = """
                #!/system/bin/sh
                sleep 15
                if [ -e "$wifiNvPath" ]; then
                  chmod 660 "$wifiNvPath" 2>/dev/null || true
                  printf "$hexEscapes" | dd of="$wifiNvPath" bs=1 seek=4 count=6 conv=notrunc 2>/dev/null
                  chmod 444 "$wifiNvPath" 2>/dev/null || true
                fi
                ip link set wlan0 down
                ip link set wlan0 address $mac
                ip link set wlan0 up
            """.trimIndent()

            val p = Runtime.getRuntime().exec("su")
            DataOutputStream(p.outputStream).apply {
                writeBytes("settings put global wifi_connected_mac_randomization_enabled 0\n")
                writeBytes("settings put global wifi_scan_always_enabled 0\n")
                writeBytes("cmd wifi force-hi-perf-mode enabled\n")
                writeBytes("dumpsys deviceidle whitelist +$packageName\n")
                writeBytes("cmd appops set $packageName RUN_ANY_IN_BACKGROUND allow\n")
                if (!persistOnBoot) {
                    writeBytes("cmd wifi disconnect 2>/dev/null || true\n")
                }
                writeBytes("ip link set wlan0 down\n")
                writeBytes("ip link set wlan0 address $mac\n")
                writeBytes("ip link set wlan0 up\n")
                if (persistOnBoot) {
                    writeBytes("if [ -e \"$wifiNvPath\" ]; then chmod 660 \"$wifiNvPath\" 2>/dev/null || true; printf \"$hexEscapes\" | dd of=\"$wifiNvPath\" bs=1 seek=4 count=6 conv=notrunc 2>/dev/null; chmod 444 \"$wifiNvPath\" 2>/dev/null || true; fi\n")
                    writeBytes("mkdir -p /data/adb/service.d\ncat << 'EOF' > /data/adb/service.d/fix_mac.sh\n$bootScript\nEOF\nchmod 755 /data/adb/service.d/fix_mac.sh\n")
                } else {
                    writeBytes("rm -f /data/adb/service.d/fix_mac.sh\n")
                }
                writeBytes("exit\n")
                flush()
            }
            p.waitFor()
            initMacInfo()

            val baseMsg = if (persistOnBoot) {
                "تم التغيير وتحديث NVData وتثبيت الإقلاع!"
            } else {
                "تم تطبيق الماك على wlan0 (دون تثبيت عند الإقلاع)"
            }
            Toast.makeText(this, baseMsg, Toast.LENGTH_SHORT).show()

            mainHandler.postDelayed({
                initMacInfo()
                val actual = readWlanMac()
                if (actual.isNotEmpty() && actual != mac) {
                    Toast.makeText(this, "تنبيه: الماك الفعلي الآن $actual", Toast.LENGTH_LONG).show()
                }
            }, 3000)
        } catch (e: Exception) {
            Toast.makeText(this, "فشل الروت", Toast.LENGTH_SHORT).show()
        }
    }

    private fun restoreRealMac() {
        val prefs = getSharedPreferences("mac_prefs", Context.MODE_PRIVATE)
        val real = prefs.getString("real_mac", "") ?: return
        try {
            prefs.edit().remove("active_mac").apply()
            val hexEscapes = if (isValidMac(real)) macToHexEscapes(real) else ""
            val p = Runtime.getRuntime().exec("su")
            DataOutputStream(p.outputStream).apply {
                writeBytes("settings put global wifi_connected_mac_randomization_enabled 1\n")
                if (hexEscapes.isNotEmpty()) {
                    writeBytes("if [ -e \"$wifiNvPath\" ]; then chmod 660 \"$wifiNvPath\" 2>/dev/null || true; printf \"$hexEscapes\" | dd of=\"$wifiNvPath\" bs=1 seek=4 count=6 conv=notrunc 2>/dev/null; chmod 444 \"$wifiNvPath\" 2>/dev/null || true; fi\n")
                }
                writeBytes("ip link set wlan0 down\nip link set wlan0 address $real\nip link set wlan0 up\nrm -f /data/adb/service.d/fix_mac.sh\nexit\n")
                flush()
            }
            p.waitFor()
            initMacInfo()
            Toast.makeText(this, "تمت الاستعادة", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {}
    }

    private fun showSaveDialog(mac: String) {
        val input = EditText(this).apply { hint = "الاسم" }
        AlertDialog.Builder(this).setTitle("حفظ").setView(input).setPositiveButton("حفظ") { _, _ ->
            getSharedPreferences("mac_history", Context.MODE_PRIVATE).edit().putString(input.text.toString().ifEmpty { "ماك" }, mac).apply()
            loadHistory()
        }.setNegativeButton("إلغاء", null).show()
    }

    private fun loadHistory() {
        layoutHistory.removeAllViews()
        val all = getSharedPreferences("mac_history", Context.MODE_PRIVATE).all
        if (all.isEmpty()) {
            layoutHistory.addView(TextView(this).apply { text = "لا يوجد سجل" })
            return
        }
        for ((k, v) in all) {
            layoutHistory.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                text = "$k -> $v"
                setOnClickListener { etNewMac.setText(v.toString()) }
                setOnLongClickListener {
                    getSharedPreferences("mac_history", Context.MODE_PRIVATE).edit().remove(k).apply()
                    loadHistory()
                    true
                }
            })
        }
    }
}
