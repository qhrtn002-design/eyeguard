package com.eyeguard.app

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * 다른 앱 위에 덮는 '뿌연 막'.
 * level 0 = 없음, 1 = 최대로 흐림.
 * Android 12 이상이고 기기가 창 흐림을 지원하면 진짜 블러를, 아니면 반투명 안개만 깐다.
 */
class BlurOverlay(private val ctx: Context, private val thresholdCm: () -> Int) {

    /** 흐리는 이유. 이유에 따라 안내 문구가 달라진다. */
    enum class Reason { TOO_CLOSE, NO_FACE }

    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val density = ctx.resources.displayMetrics.density
    private var root: View? = null
    private var fog: View? = null
    private var message: TextView? = null
    private var level = 0f
    private var reason = Reason.TOO_CLOSE

    private val params = WindowManager.LayoutParams(
        MATCH_PARENT, MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        // Android 12+: 겹친 창의 불투명도가 0.8 이하여야 아래 앱으로 터치가 통과한다
        alpha = 0.8f
        if (Build.VERSION.SDK_INT >= 28) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    fun setLevel(target: Float, why: Reason = Reason.TOO_CLOSE) {
        val t = target.coerceIn(0f, 1f)
        val reasonChanged = why != reason
        if (!reasonChanged && t == level) return
        if (!reasonChanged && t > 0f && level > 0f && abs(t - level) < 0.03f) return
        level = t
        reason = why
        if (t == 0f) { remove(); return }
        if (!Settings.canDrawOverlays(ctx)) return

        val r = root ?: create() ?: return
        fog?.animate()?.alpha(0.9f * t)?.setDuration(200)?.start()
        message?.animate()?.alpha(if (t > 0.35f) 1f else 0f)?.setDuration(250)?.start()
        message?.text = when (why) {
            Reason.TOO_CLOSE -> "조금만 뒤로 가 볼까요?\n화면에서 ${thresholdCm()}cm 이상 떨어지면\n다시 선명해져요"
            Reason.NO_FACE -> "얼굴이 보이지 않아요\n카메라를 가리지 말고\n화면을 바라봐 주세요"
        }

        if (Build.VERSION.SDK_INT >= 31 && wm.isCrossWindowBlurEnabled) {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            params.blurBehindRadius = (t * 80).toInt()
        }
        try { wm.updateViewLayout(r, params) } catch (_: Exception) {}
    }

    private fun create(): View? {
        val fogView = View(ctx).apply {
            setBackgroundColor(0xFFE6EEEF.toInt())
            alpha = 0f
        }
        val pad = (20 * density).toInt()
        val msg = TextView(ctx).apply {
            textSize = 19f
            setTextColor(0xFF17312F.toInt())
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.2f)
            setPadding(pad, pad, pad, pad)
            alpha = 0f
            background = GradientDrawable().apply {
                cornerRadius = 20 * density
                setColor(0xFFFFFFFF.toInt())
                setStroke((2 * density).toInt(), 0xFFD4553F.toInt())
            }
        }
        val frame = FrameLayout(ctx).apply {
            addView(fogView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(msg, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER).apply {
                val m = (24 * density).toInt(); setMargins(m, m, m, m)
            })
        }
        return try {
            wm.addView(frame, params)
            root = frame; fog = fogView; message = msg
            frame
        } catch (_: Exception) {
            null
        }
    }

    private fun remove() {
        root?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        root = null; fog = null; message = null
        level = 0f
    }
}
