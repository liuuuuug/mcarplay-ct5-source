package com.mcarplay.app.ct5

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.mcarplay.app.compat.Ct5Profile

/**
 * CT5 + 小米手机专属自检与操作指引页。
 *
 * 从主页「车型适配」选择「凯迪拉克 CT5 · 33英寸 (A2LL)」后自动打开，
 * 也可通过主页车型行长按重新进入。停车状态下操作。
 */
class Ct5GuideActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dp = resources.displayMetrics.density

        fun px(value: Int) = (value * dp).toInt()

        val root =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.parseColor("#FFF6F7F9"))
                setPadding(px(20), px(24), px(20), px(32))
            }

        fun header(text: String) =
            TextView(this).apply {
                this.text = text
                textSize = 20f
                setTextColor(Color.parseColor("#FF1A1C1E"))
                setPadding(0, px(18), 0, px(8))
            }

        fun body(
            text: String,
            color: String = "#FF3C4043",
        ) = TextView(this).apply {
            this.text = text
            textSize = 13f
            setTextColor(Color.parseColor(color))
            setPadding(0, px(4), 0, px(4))
        }

        root.addView(header("CT5 · 小米 CarWith 桥接自检"))
        root.addView(body("适用：2024/2025 全新凯迪拉克 CT5（33 英寸 9K 屏，General Motors A2LL）"))
        root.addView(body("机型：${if (XiaomiHyperOsGuide.isXiaomi()) "检测到小米/Redmi 手机" else "非小米机型，请按 HyperOS 步骤逐项确认"}"))

        val checks = XiaomiHyperOsGuide.checks(this)
        root.addView(header("一、手机环境自检"))
        for (check in checks) {
            root.addView(
                body(
                    "${if (check.ok) "✅" else "⚠️"} ${check.label}：${check.action}",
                    if (check.ok) "#FF1E7D45" else "#FFB3261E",
                ),
            )
        }

        root.addView(header("二、CT5 已固化适配参数"))
        root.addView(body("• 车机身份：General Motors / A2LL（SA8155 · Cinemo 平台）"))
        root.addView(
            body("• 画布：${Ct5Profile.DISPLAY_WIDTH}×${Ct5Profile.DISPLAY_HEIGHT}，触摸逻辑 X 上限 ${Ct5Profile.TOUCH_LOGICAL_MAX_X}（按描述符归一化）"),
        )
        root.addView(body("• 屏幕安全区：仅避让右侧曲面，左/上/下铺满，不产生 178px 黑边"))
        root.addView(body("• iAP2 白名单：抑制 0xA100 / 0xFFFA / 0xFFF0，避免出画约 20 秒断连"))
        root.addView(
            body(
                "• 建议编码分辨率：80%（${Ct5Profile.scaledVideoSize(
                    Ct5Profile.DISPLAY_WIDTH,
                    Ct5Profile.DISPLAY_HEIGHT,
                ).first}×${Ct5Profile.scaledVideoSize(Ct5Profile.DISPLAY_WIDTH, Ct5Profile.DISPLAY_HEIGHT).second}）",
            ),
        )

        root.addView(header("三、停车连接步骤"))
        for (step in XiaomiHyperOsGuide.connectionSteps()) {
            root.addView(body(step))
        }

        root.addView(header("四、连车机热点后手机没网（车机无外网）"))
        for (tip in XiaomiHyperOsGuide.noInternetTroubleshooting()) {
            root.addView(body(tip))
        }

        root.addView(header("五、常见故障速查"))
        for (fault in Ct5Profile.Fault.entries) {
            root.addView(body("• ${fault.title}：${fault.hint}"))
        }

        root.addView(body("", "#FF1A1C1E"))
        root.addView(
            body(
                "非官方实验项目，与 Apple / 小米 / 通用汽车无关联，非 MFi 认证。仅在停车时配置与操作，行驶中请以原厂导航为安全冗余。",
                "#FF6E6E6E",
            ),
        )

        setContentView(
            ScrollView(this).apply {
                addView(root)
                setPadding(0, 0, 0, px(24))
            },
        )
        window.attributes =
            window.attributes.apply {
                gravity = Gravity.CENTER
            }
    }

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, Ct5GuideActivity::class.java))
        }
    }
}
