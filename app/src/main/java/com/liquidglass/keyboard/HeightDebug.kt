package com.liquidglass.keyboard

import android.os.Build
import android.util.Log
import android.view.View
import android.view.WindowInsets
import android.graphics.Rect
import com.liquidglass.keyboard.BuildConfig

/**
 * DEBUG-only diagnostic helper for the MOZERA height investigation.
 *
 * This object is observation-only: it never changes capturedKeyboardHeightPx,
 * layout parameters, padding, weights, or any production state. In release
 * builds every public function is a no-op.
 */
object HeightDebug {
    const val TAG = "MOZERA_HEIGHT_DEBUG"

    fun enabled(): Boolean = BuildConfig.DEBUG

    fun modeLabel(service: LiquidGlassImeService): String {
        if (!enabled()) return ""
        return try {
            val panel = when {
                service.isClipboardPanelVisible -> "CLIPBOARD"
                service.isEmojiPanelVisible -> "EMOJI"
                service.isTranslationPanelVisible -> "TRANSLATION"
                else -> "NORMAL"
            }
            val numberRow = runCatching { KeyboardPrefs.isShowNumRow(service) }.getOrDefault(false)
            val floating = runCatching { KeyboardPrefs.isFloatingMode(service) }.getOrDefault(false)
            val oneHand = runCatching { KeyboardPrefs.getOneHandMode(service) }.getOrDefault("off")
            "$panel numberRow=${if (numberRow) "ON" else "OFF"} floating=${if (floating) "ON" else "OFF"} oneHand=$oneHand clipboardVisible=${service.isClipboardPanelVisible} emojiVisible=${service.isEmojiPanelVisible}"
        } catch (e: Throwable) {
            "UNKNOWN (${e.javaClass.simpleName})"
        }
    }

    fun log(event: String, service: LiquidGlassImeService, extra: String = "") {
        if (!enabled()) return
        try {
            val msg = buildString {
                append("event=").append(event)
                append(" mode=").append(modeLabel(service))
                append(" captured=").append(service.capturedKeyboardHeightPx)
                if (extra.isNotBlank()) append(" ").append(extra)
            }
            Log.d(TAG, msg)
        } catch (e: Throwable) {
            Log.e(TAG, "log failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    fun windowSnapshot(service: LiquidGlassImeService, imeWindow: android.view.Window?, root: View?): String {
        if (!enabled()) return ""
        return try {
            val sb = StringBuilder()
            val dm = service.resources.displayMetrics
            sb.append("display=").append(dm.widthPixels).append("x").append(dm.heightPixels)
                .append(" density=").append(dm.density)
                .append(" densityDpi=").append(dm.densityDpi)
                .append(" scaledDensity=").append(dm.scaledDensity)
            if (imeWindow != null) {
                val dv = imeWindow.decorView
                sb.append(" decor=").append(dv.width).append("x").append(dv.height)
                val attrs = imeWindow.attributes
                sb.append(" attrs=").append(attrs.width).append("x").append(attrs.height)
                    .append(" x=").append(attrs.x).append(" y=").append(attrs.y)
                    .append(" gravity=").append(attrs.gravity)
                val frame = Rect()
                runCatching { imeWindow.decorView.getWindowVisibleDisplayFrame(frame) }
                sb.append(" visibleFrame=").append(frame.left).append(",").append(frame.top)
                    .append("-").append(frame.right).append(",").append(frame.bottom)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && dv.rootWindowInsets != null) {
                    val wi = dv.rootWindowInsets
                    val sys = wi.getInsets(WindowInsets.Type.systemBars())
                    val nav = wi.getInsets(WindowInsets.Type.navigationBars())
                    val ime = wi.getInsets(WindowInsets.Type.ime())
                    sb.append(" insets(systemBars=").append(sys.left).append(",")
                        .append(sys.top).append(",").append(sys.right).append(",").append(sys.bottom)
                        .append(" nav=").append(nav.left).append(",").append(nav.top).append(",")
                        .append(nav.right).append(",").append(nav.bottom)
                        .append(" ime=").append(ime.left).append(",").append(ime.top).append(",")
                        .append(ime.right).append(",").append(ime.bottom).append(")")
                }
            } else {
                sb.append(" window=null")
            }
            if (root != null) {
                sb.append(" root=").append(root.width).append("x").append(root.height)
                    .append(" measured=").append(root.measuredWidth).append("x").append(root.measuredHeight)
                    .append(" padding=").append(root.paddingLeft).append(",").append(root.paddingTop)
                    .append(",").append(root.paddingRight).append(",").append(root.paddingBottom)
                val lp = root.layoutParams
                sb.append(" lp=").append(lp?.width).append("x").append(lp?.height)
                val loc = IntArray(2)
                runCatching { root.getLocationInWindow(loc) }
                sb.append(" locInWindow=").append(loc[0]).append(",").append(loc[1])
                val gvr = Rect()
                runCatching { root.getGlobalVisibleRect(gvr) }
                sb.append(" globalVisible=").append(gvr.left).append(",").append(gvr.top)
                    .append("-").append(gvr.right).append(",").append(gvr.bottom)
                sb.append(" attached=").append(root.isAttachedToWindow)
            } else {
                sb.append(" root=null")
            }
            sb.toString()
        } catch (e: Throwable) {
            "snapshot-failed: ${e.javaClass.simpleName}: ${e.message}"
        }
    }
}
