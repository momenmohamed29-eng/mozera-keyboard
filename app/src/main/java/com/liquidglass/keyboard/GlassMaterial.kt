package com.liquidglass.keyboard

import android.content.Context
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RuntimeShader
import android.os.Build
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import androidx.annotation.RequiresApi

/**
 * Shared rendering primitives for every MOZERA glass surface.
 *
 * Keys, suggestion chips, toolbar actions, popups and settings cards all use
 * this material so their reflections, rims and opacity curve stay coherent.
 * Drawables are prepared when views are created; key touch transitions use
 * StateListDrawable and do not allocate new gradients on every tap.
 */
internal object GlassMaterial {

    fun color(context: Context, color: Int): Int {
        val alpha = GlassMaterialMath.adjustedAlpha(
            Color.alpha(color),
            KeyboardPrefs.getGlassOpacity(context)
        )
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
    }

    fun keyStateDrawable(
        context: Context,
        utility: Boolean,
        radiusDp: Int
    ): StateListDrawable = StateListDrawable().apply {
        addState(
            intArrayOf(android.R.attr.state_pressed),
            keyDrawable(context, utility, radiusDp, pressed = true)
        )
        addState(
            intArrayOf(),
            keyDrawable(context, utility, radiusDp, pressed = false)
        )
    }

    fun keyDrawable(
        context: Context,
        utility: Boolean,
        radiusDp: Int,
        pressed: Boolean
    ): LayerDrawable {
        val radius = dp(context, radiusDp).toFloat()
        val baseAlphas = when {
            pressed -> intArrayOf(0x68, 0x42, 0x28)
            utility -> intArrayOf(0x38, 0x24, 0x12)
            else -> intArrayOf(0x28, 0x18, 0x0E)
        }
        val fallbackBase = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            baseAlphas.map { color(context, Color.argb(it, 255, 255, 255)) }.toIntArray()
        ).apply {
            cornerRadius = radius
            val rimAlpha = when {
                pressed -> 0xD8
                utility -> 0x70
                else -> 0x52
            }
            setStroke(dp(context, 1), color(context, Color.argb(rimAlpha, 255, 255, 255)))
        }
        val base = liquidBaseDrawable(context, radiusDp, pressed, utility, fallbackBase)
        val reflection = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                color(context, Color.argb(if (pressed) 0x58 else 0x42, 255, 255, 255)),
                color(context, Color.argb(0x18, 255, 255, 255)),
                color(context, Color.TRANSPARENT)
            )
        ).apply { cornerRadius = radius }
        val innerRim = GradientDrawable().apply {
            cornerRadius = radius
            setColor(Color.TRANSPARENT)
            setStroke(
                dp(context, 1),
                color(context, Color.argb(if (utility) 0x52 else 0x38, 255, 255, 255))
            )
        }
        return LayerDrawable(arrayOf(base, reflection, innerRim))
    }

    fun surfaceStateDrawable(
        context: Context,
        radiusDp: Int,
        emphasis: Boolean
    ): StateListDrawable = StateListDrawable().apply {
        addState(
            intArrayOf(android.R.attr.state_pressed),
            surfaceDrawable(context, radiusDp, emphasis, pressed = true)
        )
        addState(
            intArrayOf(),
            surfaceDrawable(context, radiusDp, emphasis, pressed = false)
        )
    }

    fun surfaceDrawable(
        context: Context,
        radiusDp: Int,
        emphasis: Boolean,
        pressed: Boolean = false
    ): LayerDrawable {
        val radius = dp(context, radiusDp).toFloat()
        val baseAlphas = when {
            pressed -> intArrayOf(0x58, 0x36, 0x1C)
            emphasis -> intArrayOf(0x4A, 0x2E, 0x18)
            else -> intArrayOf(0x3C, 0x26, 0x15)
        }
        val fallbackBase = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            baseAlphas.map { color(context, Color.argb(it, 255, 255, 255)) }.toIntArray()
        ).apply {
            cornerRadius = radius
            setStroke(
                dp(context, 1),
                color(
                    context,
                    Color.argb(if (pressed) 0xC8 else if (emphasis) 0x72 else 0x58, 255, 255, 255)
                )
            )
        }
        val base = liquidBaseDrawable(context, radiusDp, pressed, emphasis, fallbackBase)
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                color(context, Color.argb(if (pressed) 0x60 else 0x42, 255, 255, 255)),
                color(context, Color.argb(0x12, 255, 255, 255)),
                color(context, Color.TRANSPARENT)
            )
        ).apply { cornerRadius = radius }
        val outline = GradientDrawable().apply {
            cornerRadius = radius
            setColor(Color.TRANSPARENT)
            setStroke(dp(context, 1), color(context, Color.argb(0x30, 255, 255, 255)))
        }
        return LayerDrawable(arrayOf(base, sheen, outline))
    }

    fun keyboardSurfaceDrawable(context: Context): LayerDrawable {
        val radii = floatArrayOf(
            dp(context, 22).toFloat(), dp(context, 22).toFloat(),
            dp(context, 22).toFloat(), dp(context, 22).toFloat(),
            dp(context, 12).toFloat(), dp(context, 12).toFloat(),
            dp(context, 12).toFloat(), dp(context, 12).toFloat()
        )
        val base = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                color(context, Color.argb(0x48, 255, 255, 255)),
                color(context, Color.argb(0x30, 255, 255, 255)),
                color(context, Color.argb(0x20, 255, 255, 255))
            )
        ).apply {
            cornerRadii = radii
            setStroke(dp(context, 1), color(context, Color.argb(0x88, 255, 255, 255)))
        }
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                color(context, Color.argb(0x30, 255, 255, 255)),
                color(context, Color.argb(0x0C, 255, 255, 255)),
                Color.TRANSPARENT
            )
        ).apply { cornerRadii = radii }
        val rim = GradientDrawable().apply {
            cornerRadii = radii
            setColor(Color.TRANSPARENT)
            setStroke(dp(context, 1), color(context, Color.argb(0x24, 255, 255, 255)))
        }
        return LayerDrawable(arrayOf(base, sheen, rim))
    }

    private fun liquidBaseDrawable(
        context: Context,
        radiusDp: Int,
        pressed: Boolean,
        emphasis: Boolean,
        fallback: GradientDrawable
    ): Drawable {
        if (Build.VERSION.SDK_INT < 33) return fallback
        return runCatching {
            Api33LiquidGlassDrawable(
                context,
                radiusDp,
                pressed,
                emphasis,
                KeyboardPrefs.getGlassOpacity(context),
                fallback
            )
        }.getOrDefault(fallback)
    }

    /**
     * GPU-rendered glass body for Android 13+. This draws the lens body and edge lighting;
     * actual backdrop blur remains the responsibility of the IME window/compositor.
     * The fallback drawable is retained for software canvases and shader failures.
     */
    @RequiresApi(33)
    private class Api33LiquidGlassDrawable(
        context: Context,
        private val radiusDp: Int,
        private val pressed: Boolean,
        private val emphasis: Boolean,
        transparency: Int,
        private val fallback: GradientDrawable
    ) : Drawable() {
        private val shader = RuntimeShader(
            """
            uniform float2 size;
            uniform float radius;
            uniform float press;
            uniform float emphasis;
            uniform float opacity;

            float roundedBox(float2 p, float2 halfSize, float r) {
                float2 q = abs(p) - halfSize + r;
                return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
            }

            half4 main(float2 p) {
                float2 halfSize = size * 0.5;
                float d = roundedBox(p - halfSize, halfSize, radius);
                float mask = 1.0 - smoothstep(-0.85, 0.85, d);
                if (mask <= 0.001) return half4(0.0);

                float edge = 1.0 - smoothstep(0.15, 2.8, abs(d));
                float innerEdge = exp(-pow((d + 3.0) / 1.7, 2.0));
                float topGlint = exp(-pow((p.y - size.y * 0.16) / max(size.y * 0.13, 1.0), 2.0));
                float sideGlint = exp(-pow((p.x - size.x * 0.22) / max(size.x * 0.30, 1.0), 2.0));

                // LiquidGboard pressed-key lens: a soft radial brightening
                // under the finger (keys are tapped near center) plus a dark
                // outer edge band for depth.
                float2 center = size * 0.5;
                float lensR = max(min(size.x, size.y) * 0.38, 1.0);
                float lens = exp(-pow(distance(p, center) / lensR, 2.0)) * press;
                float darkBand = smoothstep(3.2, 0.4, abs(d)) * 0.30;

                float body = (0.075 + 0.025 * emphasis + 0.055 * press);
                float rim = edge * (0.17 + 0.18 * press + 0.035 * emphasis);
                float inner = innerEdge * (0.045 + 0.025 * press) + lens * 0.05;
                float glare = topGlint * (0.055 + 0.045 * press) + sideGlint * 0.018 + lens * 0.10;
                // opacity uniform (from the transparency slider) scales the
                // WHOLE key so the slider has a visible effect end-to-end.
                float a = clamp((body + rim + inner + glare) * mask * opacity, 0.0, 0.95);

                // Neutral pearl glass: it borrows the scene's color instead of painting a solid key.
                float3 pearl = mix(float3(0.86, 0.89, 0.93), float3(1.0, 1.0, 1.0), topGlint + lens * 0.35);
                float3 rgb = pearl * a;
                // Dark edge band (depth), applied inside the mask only.
                rgb *= 1.0 - darkBand * mask * (1.0 - edge);
                return half4(rgb, a);
            }
            """.trimIndent()
        )
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = this@Api33LiquidGlassDrawable.shader }
        private val density = context.resources.displayMetrics.density
        private val radiusPx = radiusDp * density
        private var drawableAlpha = 255
        private var drawableColorFilter: android.graphics.ColorFilter? = null
        private val glassOpacity = GlassMaterialMath.adjustedAlpha(255, transparency).coerceIn(0, 255) / 255f

        override fun draw(canvas: Canvas) {
            val bounds = bounds
            val width = bounds.width().toFloat()
            val height = bounds.height().toFloat()
            if (width <= 0f || height <= 0f) return
            if (!canvas.isHardwareAccelerated) {
                fallback.setBounds(bounds)
                fallback.alpha = drawableAlpha
                fallback.colorFilter = drawableColorFilter
                fallback.draw(canvas)
                return
            }
            shader.setFloatUniform("size", width, height)
            shader.setFloatUniform("radius", radiusPx.coerceAtMost(minOf(width, height) * 0.5f))
            shader.setFloatUniform("press", if (pressed) 1f else 0f)
            shader.setFloatUniform("emphasis", if (emphasis) 1f else 0f)
            shader.setFloatUniform("opacity", glassOpacity)
            paint.alpha = drawableAlpha
            paint.colorFilter = drawableColorFilter
            val save = canvas.save()
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            canvas.drawRect(0f, 0f, width, height, paint)
            canvas.restoreToCount(save)
        }

        override fun onBoundsChange(bounds: Rect) {
            fallback.setBounds(bounds)
        }

        override fun setAlpha(alpha: Int) {
            drawableAlpha = alpha.coerceIn(0, 255)
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            drawableColorFilter = colorFilter
            invalidateSelf()
        }

        @Suppress("DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}

/** Pure alpha math is kept separate so its behavior can be unit-tested. */
internal object GlassMaterialMath {
    fun adjustedAlpha(baseAlpha: Int, transparency: Int): Int {
        // transparency0 → full opacity,100 →15% of the base alpha. The old
        // curve (1.55 - t) barely moved the visible range, which made the
        // settings slider feel dead (user feedback 2026-12-23).
        val multiplier = 1f - 0.85f * (transparency.coerceIn(0, 100) / 100f)
        return (baseAlpha.coerceIn(0, 255) * multiplier).toInt().coerceIn(0, 255)
    }
}
