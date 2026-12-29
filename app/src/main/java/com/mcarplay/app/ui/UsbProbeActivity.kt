package com.mcarplay.app.ui

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.mcarplay.app.airplay.BinaryPlist
import com.mcarplay.app.usb.probe.AirPlayInfoProbe
import com.mcarplay.app.usb.probe.Iap2ProbeDecoder
import com.mcarplay.app.usb.probe.UsbProbeExporter
import com.mcarplay.app.usb.probe.UsbProbeReport
import com.mcarplay.app.usb.probe.UsbProbeScanner
import com.mcarplay.app.usb.probe.UsbProbeSnapshot
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * USB 数据线协议探针页（无线连接失败时的排查工具）。
 *
 * 插线后一键枚举车机接口与 AOA 协议版本、只读抓 iAP2 帧，
 * 生成「桥接需要的信息」核对表并导出到「下载/mcarplay」。
 * 不申请 Shizuku、不触发 AOA 角色切换、不写任何 USB OUT 端点。
 */
class UsbProbeActivity : AppCompatActivity() {
    private lateinit var status: TextView
    private lateinit var output: TextView
    private lateinit var ipInput: EditText
    private var snapshot: UsbProbeSnapshot? = null
    private var lastReport: String? = null

    private val permissionAction = "com.ct5carwith.bridge.USB_PROBE_PERMISSION"
    private val permissionReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                if (intent.action == permissionAction) startScan()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dp = resources.displayMetrics.density

        fun px(value: Int) = (value * dp).toInt()

        val content =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(18), px(20), px(18), px(32))
            }

        fun header(text: String) =
            TextView(this).apply {
                this.text = text
                textSize = 19f
                setTextColor(Color.parseColor("#FF1A1C1E"))
                setPadding(0, px(16), 0, px(6))
            }

        fun body(
            text: String,
            color: String = "#FF3C4043",
        ) = TextView(this).apply {
            this.text = text
            textSize = 12.5f
            setTextColor(Color.parseColor(color))
            setPadding(0, px(3), 0, px(3))
        }

        fun action(text: String) =
            Button(this).apply {
                this.text = text
                textSize = 13f
                isAllCaps = false
                setPadding(px(12), px(8), px(12), px(8))
            }

        content.addView(header("USB 数据线协议探针"))
        content.addView(
            body(
                "无线连不上时用：插数据线确认车机暴露了哪些协议接口，并把桥接需要的信息（0x1D01 双清单、热点凭据、/info HID 描述符、显示几何）抓成报告。停车状态下操作。",
            ),
        )
        content.addView(
            body(
                "边界：普通 App 只能以 USB 主机身份读设备描述符；若车机是主机（有线 CarPlay 形态），读不到它发的 ep0 请求，报告会明确写出这一点，而不是假装抓到了。",
                "#FF8A5A00",
            ),
        )

        val buttons =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, px(12), 0, px(6))
            }
        val scanButton = action("开始抓取")
        val exportButton = action("导出报告")
        buttons.addView(scanButton)
        buttons.addView(exportButton)
        content.addView(buttons)

        content.addView(header("可选：/info 探测（补 HID 描述符）"))
        content.addView(
            body(
                "若数据线已建立到车机的 IP 网络（CDC-NCM/RNDIS），填车机 IP 后点「探测」，读取 /info 的 displays 与 hidDevices，补齐触摸坐标逻辑范围。",
            ),
        )
        ipInput =
            EditText(this).apply {
                hint = "车机 IP，例如 192.168.1.1"
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                textSize = 13f
                setSingleLine(true)
            }
        content.addView(ipInput)
        val infoRow =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, px(6), 0, px(6))
            }
        val infoButton = action("探测 /info")
        infoRow.addView(infoButton)
        content.addView(infoRow)

        status =
            TextView(this).apply {
                text = "尚未扫描"
                textSize = 13f
                setTextColor(Color.parseColor("#FF1A5FB4"))
                setPadding(0, px(10), 0, px(8))
            }
        content.addView(status)

        content.addView(header("报告"))
        output =
            TextView(this).apply {
                text = "点「开始抓取」后生成。报告已按主工程策略脱敏（SSID / 密码 / MAC / IP / 长 hex 会折叠）。"
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setTextColor(Color.parseColor("#FF202124"))
                setPadding(px(10), px(10), px(10), px(10))
                setBackgroundColor(Color.parseColor("#FFF1F3F5"))
                setTextIsSelectable(true)
            }
        content.addView(output)

        val scroll =
            ScrollView(this).apply {
                setBackgroundColor(Color.parseColor("#FFF6F7F9"))
                addView(content)
            }
        setContentView(scroll)

        scanButton.setOnClickListener { startScan() }
        infoButton.setOnClickListener { probeInfo() }
        exportButton.setOnClickListener { exportReport() }
        registerPermissionReceiver()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(permissionReceiver) }
        super.onDestroy()
    }

    private fun registerPermissionReceiver() {
        val filter = IntentFilter(permissionAction)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(permissionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(permissionReceiver, filter)
        }
    }

    private fun startScan() {
        status.text = "正在扫描 USB（最多 3 秒抓帧）…"
        Thread(
            {
                val result = runCatching { UsbProbeScanner(applicationContext).scan() }.getOrNull()
                if (result == null) {
                    runOnUiThread { status.text = "扫描异常，请重插数据线后重试" }
                    return@Thread
                }
                if (result.permissionDevice != null) {
                    runOnUiThread { requestUsbPermission(result.permissionDevice) }
                    return@Thread
                }
                val frames = Iap2ProbeDecoder.decode(result.chunks)
                snapshot =
                    UsbProbeSnapshot(
                        device = result.device,
                        frames = frames,
                        info = snapshot?.info,
                        runLog = result.runLog,
                        timestampLabel = timestamp(),
                    )
                render()
                runOnUiThread {
                    status.text = "扫描完成：${frames.size} 帧 iAP2，${result.runLog.size} 条运行日志"
                }
            },
            "usb-probe-scan",
        ).apply { isDaemon = true }.start()
    }

    private fun requestUsbPermission(device: UsbDevice) {
        val manager = getSystemService(Context.USB_SERVICE) as? UsbManager ?: return
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_IMMUTABLE else 0
        val intent = Intent(permissionAction).setPackage(packageName)
        val pending = PendingIntent.getBroadcast(this, 0, intent, flags)
        status.text = "请在弹出的系统框里允许访问 USB 设备…"
        manager.requestPermission(device, pending)
    }

    private fun probeInfo() {
        val host = ipInput.text.toString().trim()
        if (host.isEmpty()) {
            Toast.makeText(this, "请先填车机 IP", Toast.LENGTH_SHORT).show()
            return
        }
        status.text = "正在探测 http://$host:7000/info …"
        Thread(
            {
                val facts =
                    runCatching {
                        val connection = URL("http://$host:7000/info").openConnection() as HttpURLConnection
                        connection.requestMethod = "GET"
                        connection.setRequestProperty("Content-Type", "application/x-apple-binary-plist")
                        connection.connectTimeout = 4_000
                        connection.readTimeout = 4_000
                        connection.useCaches = false
                        try {
                            val bytes = connection.inputStream.use { it.readBytes().take(256 * 1024).toByteArray() }
                            val root = BinaryPlist.parse(bytes) as? Map<*, *>
                            AirPlayInfoProbe.fromMap(root)
                        } finally {
                            connection.disconnect()
                        }
                    }.getOrNull()
                if (facts == null) {
                    runOnUiThread { status.text = "/info 探测失败：确认 IP 可达、车机已开启 AirPlay 服务（7000 端口）" }
                    return@Thread
                }
                snapshot =
                    (snapshot ?: UsbProbeSnapshot(timestampLabel = timestamp())).copy(
                        info = facts,
                        timestampLabel = timestamp(),
                    )
                render()
                runOnUiThread { status.text = "/info 已解析：HID 描述符 ${facts.hidDescriptorCount} 个" }
            },
            "usb-probe-info",
        ).apply { isDaemon = true }.start()
    }

    private fun render() {
        val current = snapshot ?: return
        val report = runCatching { UsbProbeReport.render(current) }.getOrDefault("报告渲染失败")
        lastReport = report
        runOnUiThread { output.text = report }
    }

    private fun exportReport() {
        val report = lastReport
        if (report == null) {
            Toast.makeText(this, "请先抓取再导出", Toast.LENGTH_SHORT).show()
            return
        }
        val result = UsbProbeExporter.export(applicationContext, report)
        if (result == null) {
            Toast.makeText(this, "导出失败", Toast.LENGTH_SHORT).show()
        } else {
            status.text = "已导出 ${result.bytes} 字节"
            Toast.makeText(this, "已保存到 ${result.displayPath}", Toast.LENGTH_LONG).show()
        }
    }

    private fun timestamp(): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
}
