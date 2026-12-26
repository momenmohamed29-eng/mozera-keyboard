package com.liquidglass.keyboard

import android.graphics.BlendMode
import android.graphics.Color
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * Real Honor MagicOS 11 liquid glass + adaptive key labels, via the system
 * material framework (com.hihonor.android.graphics.material) — the exact
 * recipe LiquidGboard uses (HonorGlass.java + Tint.java):
 *
 *  - HnLiquidGlassMaterial on the keyboard root and every key with
 *    setLayerBackdrop(true): HWUI refracts the real pixels behind the
 *    window (the app you are typing in) — true refraction, dispersion and
 *    edge light, not a painted imitation.
 *  - ColorPickParams(crossLayer=true, mode=VALUE): HWUI samples the average
 *    brightness (0..100) of whatever is BEHIND the keyboard ~12×/s. Over a
 *    bright app the labels glide to black, over a dark one to white, on
 *    Honor's own critically-damped spring (stiffness 157.9, damping 25.1)
 *    with their hysteresis band (0.38 / 0.56).
 *
 * Everything is reflection-only: the classes exist on MagicOS 11+ firmware
 * and are absent from the compile SDK (and from every other device), so all
 * calls no-op gracefully where the framework is missing.
 */
internal object HonorGlassBridge {

    private const val MATERIAL_PKG = "com.hihonor.android.graphics.material."

    private var probed = false
    private var availableFlag = false

    // Cached reflected types / members.
    private var managerClass: Class<*>? = null
    private var materialClass: Class<*>? = null
    private var optClass: Class<*>? = null
    private var blurClass: Class<*>? = null
    private var glassClass: Class<*>? = null
    private var edgeClass: Class<*>? = null
    private var envClass: Class<*>? = null
    private var shapeClass: Class<*>? = null
    private var shapeEnumClass: Class<*>? = null
    private var pickParamsClass: Class<*>? = null
    private var pickResultClass: Class<*>? = null
    private var listenerClass: Class<*>? = null
    private var setMaterial: Method? = null
    private var setColorPick: Method? = null
    private var removeColorPick: Method? = null

    // ---- Adaptive label state (port of Tint.java) ----
    private const val WHITE_BELOW = 0.38f
    private const val BLACK_ABOVE = 0.56f
    private const val STIFFNESS = 157.9f
    private const val DAMPING = 25.1f

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pickStarted = false
    private var pickTarget: WeakReference<View>? = null
    private var rootRef: WeakReference<View>? = null

    /** Smoothed backdrop brightness 0..1, -1 before the first sample. */
    private var value = -1f
    /** true = black labels (bright app), false = white, null = undecided. */
    @Volatile private var blackLabels: Boolean? = null
    private var mix = 0f
    private var vel = 0f
    private var animating = false
    private var lastFrameNs = 0L
    private var liftSince = 0L
    @Volatile private var lifted = false

    /** The label colour right now (mid-glide greys included), or 0 before the first decision. */
    @Volatile var labelColor: Int = 0
        private set

    fun isAvailable(): Boolean {
        if (probed) return availableFlag
        probed = true
        availableFlag = try {
            val loader = View::class.java.classLoader ?: return false
            managerClass = Class.forName("${MATERIAL_PKG}HnMaterialManager", false, loader)
            materialClass = Class.forName("${MATERIAL_PKG}HnLiquidGlassMaterial", false, loader)
            optClass = Class.forName("${MATERIAL_PKG}HnMaterialOpt", false, loader)
            blurClass = Class.forName("${MATERIAL_PKG}atomiceffect.BlurParamEx", false, loader)
            glassClass = Class.forName("${MATERIAL_PKG}atomiceffect.GlassParamEx", false, loader)
            edgeClass = Class.forName("${MATERIAL_PKG}atomiceffect.EdgeLightParamEx", false, loader)
            envClass = Class.forName("${MATERIAL_PKG}atomiceffect.EnvironmentLightParamEx", false, loader)
            shapeClass = Class.forName("${MATERIAL_PKG}atomiceffect.ShapeParamEx", false, loader)
            shapeEnumClass = Class.forName("${MATERIAL_PKG}atomiceffect.ShapeParamEx\$Shape", false, loader)
            pickParamsClass = Class.forName("${MATERIAL_PKG}HnMaterialManager\$ColorPickParams", false, loader)
            pickResultClass = Class.forName("${MATERIAL_PKG}HnMaterialManager\$ColorPickResult", false, loader)
            listenerClass = Class.forName("${MATERIAL_PKG}HnMaterialManager\$IColorPickListenerEx", false, loader)
            val manager = managerClass ?: return false
            setMaterial = manager.getMethod("setHnMaterial", View::class.java,
                Class.forName("${MATERIAL_PKG}HnMaterial", false, loader), optClass)
            setColorPick = manager.getMethod("setColorPickListener", View::class.java,
                listenerClass, pickParamsClass)
            removeColorPick = manager.getMethod("removeColorPickListener", View::class.java)
            // Link probe: construct the pieces LiquidGboard validates too.
            materialClass!!.getConstructor().newInstance()
            optClass!!.getConstructor().newInstance()
            shapeClass!!.getConstructor(shapeEnumClass, Float::class.javaPrimitiveType)
            true
        } catch (t: Throwable) {
            false
        }
        return availableFlag
    }

    // ---- Material construction (HonorGlass.build, BODY + KEY kinds) ----

    private fun newMaterial(): Any? = try {
        materialClass!!.getConstructor().newInstance()
    } catch (t: Throwable) { null }

    private fun newOpt(): Any? = try {
        val opt = optClass!!.getConstructor().newInstance()
        optClass!!.getMethod("setLayerBackdrop", Boolean::class.javaPrimitiveType).invoke(opt, true)
        optClass!!.getMethod("setClearBackground", Boolean::class.javaPrimitiveType).invoke(opt, false)
        opt
    } catch (t: Throwable) { null }

    private fun rectShape(radiusDp: Int): Any? = try {
        val shape = shapeClass!!
            .getConstructor(shapeEnumClass!!, Float::class.javaPrimitiveType)
            .newInstance(enumOf(shapeEnumClass!!, "G2Rect"), dpF(radiusDp))
        runCatching { shapeClass!!.getMethod("setEnableAA", Boolean::class.javaPrimitiveType).invoke(shape, true) }
        shape
    } catch (t: Throwable) { null }

    private fun enumOf(cls: Class<*>, name: String): Any =
        cls.getField(name).get(null)

    private fun dpF(v: Int): Float = v * android.content.res.Resources.getSystem().displayMetrics.density

    /** Apply the window-level liquid glass blur behind the whole keyboard window. */
    fun applyWindowMaterial(view: View, radiusDp: Float) {
        if (!isAvailable()) return
        try {
            val manager = managerClass!!
            val sc = manager.getMethod("getSurfaceControl", View::class.java).invoke(null, view) ?: return
            val scValid = sc.javaClass.getMethod("isValid").invoke(sc) as? Boolean ?: return
            if (!scValid) return
            val m = newMaterial() ?: return
            val blur = blurClass!!.getConstructor().newInstance()
            blurClass!!.getMethod("setRadius", Float::class.javaPrimitiveType).invoke(blur, radiusDp * density(view))
            blurClass!!.getMethod("setScale", Float::class.javaPrimitiveType).invoke(blur, 0.25f)
            blurClass!!.getMethod("setSaturation", Float::class.javaPrimitiveType).invoke(blur, 1.1f)
            blurClass!!.getMethod("setSigma", Float::class.javaPrimitiveType).invoke(blur, 2f)
            blurClass!!.getMethod("setBlurMode", Int::class.javaPrimitiveType).invoke(blur, 2)
            materialClass!!.getMethod("setBlurParamEx", blurClass).invoke(m, blur)
            val setWindow = manager.getMethod(
                "setWindowLiquidGlassEnable", sc.javaClass, Boolean::class.javaPrimitiveType, materialClass
            )
            setWindow.invoke(null, sc, true, m)
        } catch (t: Throwable) { /* firmware differs: universal glass stays */ }
    }

    /** Full liquid-glass material on a slab view (keyboard body / panel / popup). */
    // Cache keyed by (radiusDp, dark): both are baked into the constructed
    // material (shape radius + tint mask), so a material is reusable only
    // when BOTH match. A single entry (previous behaviour) could leak a
    // material built for one radius/darkness onto views needing another.
    private val bodyMaterialCache = LinkedHashMap<Pair<Int, Boolean>, Any>(8)

    @android.annotation.TargetApi(29)
    fun applyBodyMaterial(view: View, radiusDp: Int, dark: Boolean = true) {
        if (!isAvailable()) return
        try {
            val cacheKey = BodyMaterialCachePolicy.key(radiusDp, dark)
            val cached = bodyMaterialCache[cacheKey]
            if (cached != null) {
                setMaterial!!.invoke(null, view, cached, newOpt())
                return
            }
            val m = newMaterial() ?: return
            materialClass!!.getMethod("setShapeParamEx", shapeClass)
                .invoke(m, rectShape(radiusDp))
            val blur = blurClass!!.getConstructor().newInstance()
            // Honor BODY recipe: frost-derived radius, smoky blue-grey mask on dark glass.
            val frost = 0.6f
            val bodyBlur = 4f + frost * 76f
            blurClass!!.getMethod("setRadius", Float::class.javaPrimitiveType)
                .invoke(blur, bodyBlur * 0.25f * 1.4f)
            blurClass!!.getMethod("setScale", Float::class.javaPrimitiveType).invoke(blur, 0.25f)
            blurClass!!.getMethod("setSaturation", Float::class.javaPrimitiveType)
                .invoke(blur, if (dark) 1.1f else 1.5f)
            blurClass!!.getMethod("setSigma", Float::class.javaPrimitiveType).invoke(blur, 2f)
            blurClass!!.getMethod("setBlurMode", Int::class.javaPrimitiveType).invoke(blur, 2)
            val tint = 0.5f
            val a0 = minOf(235, (153 * tint * 1.15f).toInt())
            val a1 = minOf(200, (102 * tint * 1.15f).toInt())
            if (dark) {
                val smoke = 0x14161c
                val a0d = a0 * 3 / 4
                invokeMultiMask(blur, intArrayOf((a0d shl 24) or smoke, (a1 shl 24) or 0x4d4d4d), BlendMode.LUMINOSITY)
            } else {
                invokeMultiMask(blur, intArrayOf((a0 shl 24) or 0xffffff, (a1 shl 24) or 0xfcfcfc), BlendMode.LIGHTEN)
            }
            materialClass!!.getMethod("setBlurParamEx", blurClass).invoke(m, blur)
            val glass = glassClass!!.getConstructor().newInstance()
            val mask = minOf(0xd0, ((if (dark) 0x80 else 0x40) * tint * 1f).toInt())
            glassClass!!.getMethod("setMaskColor", Int::class.javaPrimitiveType).invoke(glass, mask shl 24)
            glassClass!!.getMethod("setRefraction", Float::class.javaPrimitiveType).invoke(glass, 0.3f * 0.35f)
            glassClass!!.getMethod("setThickness", Float::class.javaPrimitiveType).invoke(glass, 0.58f)
            glassClass!!.getMethod("setDepth", Float::class.javaPrimitiveType).invoke(glass, 0.53f)
            glassClass!!.getMethod("setDispersion", Float::class.javaPrimitiveType).invoke(glass, 0.15f * 0.35f)
            materialClass!!.getMethod("setGlassParamEx", glassClass).invoke(m, glass)
            // Honor's edge light at 235°: the lit rim around the slab.
            val edge = edgeClass!!.getConstructor(Int::class.javaPrimitiveType, Float::class.javaPrimitiveType)
                .newInstance(235, 5f)
            edgeClass!!.getMethod("setColor", Int::class.javaPrimitiveType)
                .invoke(edge, (if (dark) 0xc0 else 0xd8) shl 24 or 0xffffff)
            runCatching {
                val setMax = edgeClass!!.getMethod("setMaxLinearRatio", Float::class.javaPrimitiveType)
                val setSpread = edgeClass!!.getMethod("setSpreadRatio", Float::class.javaPrimitiveType)
                setMax.invoke(edge, 1.2f); setSpread.invoke(edge, 0.65f)
            }
            materialClass!!.getMethod("setEdgeLightParamEx", edgeClass).invoke(m, edge)
            setMaterial!!.invoke(null, view, m, newOpt())
            bodyMaterialCache[cacheKey] = m
        } catch (t: Throwable) { /* no-op */ }
    }

    /** Lens material on a single key: lifted dark cap, keys are lenses (Honor KEY kind). */
    // Cache keyed by (radiusDp, lifted): both are baked into the constructed
    // material (shape radius + lift mask), so a material is reusable only
    // when BOTH match. Keying on lifted alone (previous behaviour) let a
    // material built for one radius leak onto views that needed another.
    private val keyMaterialCache = LinkedHashMap<Pair<Int, Boolean>, Any>(8)

    @android.annotation.TargetApi(29)
    fun applyKeyMaterial(view: View, radiusDp: Int) {
        if (!isAvailable()) return
        try {
            val cacheKey = KeyMaterialCachePolicy.key(radiusDp, lifted)
            val cached = keyMaterialCache[cacheKey]
            if (cached != null) {
                setMaterial!!.invoke(null, view, cached, newOpt())
                return
            }
            val m = newMaterial() ?: return
            materialClass!!.getMethod("setShapeParamEx", shapeClass)
                .invoke(m, rectShape(radiusDp))
            val blur = blurClass!!.getConstructor().newInstance()
            blurClass!!.getMethod("setRadius", Float::class.javaPrimitiveType)
                .invoke(blur, (1f + 6f * 0.9f) * 0.25f)
            blurClass!!.getMethod("setScale", Float::class.javaPrimitiveType).invoke(blur, 0.3f)
            blurClass!!.getMethod("setSaturation", Float::class.javaPrimitiveType).invoke(blur, 1.25f)
            blurClass!!.getMethod("setSigma", Float::class.javaPrimitiveType).invoke(blur, 2f)
            blurClass!!.getMethod("setBlurMode", Int::class.javaPrimitiveType).invoke(blur, 2)
            val tint = 0.5f
            val a0 = minOf(90, (minOf(235, (153 * tint * 0.45f).toInt())) / 2)
            val a1 = minOf(200, (102 * tint * 0.45f).toInt())
            invokeMultiMask(blur, intArrayOf((a0 shl 24) or 0x5a5f6b, (a1 shl 24) or 0x4d4d4d), BlendMode.LUMINOSITY)
            materialClass!!.getMethod("setBlurParamEx", blurClass).invoke(m, blur)
            val glass = glassClass!!.getConstructor().newInstance()
            val lift = if (lifted) 0x5c else 0x34
            glassClass!!.getMethod("setMaskColor", Int::class.javaPrimitiveType)
                .invoke(glass, (lift shl 24) or 0xffffff)
            glassClass!!.getMethod("setRefraction", Float::class.javaPrimitiveType).invoke(glass, 0.38f)
            glassClass!!.getMethod("setThickness", Float::class.javaPrimitiveType).invoke(glass, 0.65f)
            glassClass!!.getMethod("setDepth", Float::class.javaPrimitiveType).invoke(glass, 0.6f)
            glassClass!!.getMethod("setDispersion", Float::class.javaPrimitiveType).invoke(glass, 0.2f)
            materialClass!!.getMethod("setGlassParamEx", glassClass).invoke(m, glass)
            setMaterial!!.invoke(null, view, m, newOpt())
            keyMaterialCache[cacheKey] = m
        } catch (t: Throwable) { /* no-op */ }
    }

    @android.annotation.TargetApi(29)
    private fun invokeMultiMask(blur: Any, colors: IntArray, mode: BlendMode) {
        val method = blurClass!!.methods.first {
            it.name == "setMultiMaskColors" && it.parameterTypes.size == 2
        }
        val modes = java.lang.reflect.Array.newInstance(BlendMode::class.java, colors.size)
        for (i in colors.indices) java.lang.reflect.Array.set(modes, i, mode)
        method.invoke(blur, colors, modes)
    }

    private fun density(view: View): Float = view.resources.displayMetrics.density

    // ---- Adaptive colour sampling (port of Tint.java) ----

    /**
     * Start cross-layer colour picking on the keyboard root. [pickAnchor]
     * should be a glassed key in the middle of the board so only what is
     * behind the keys counts (same calibration as LiquidGboard).
     */
    fun start(root: View, pickAnchor: View?) {
        if (!isAvailable()) return
        val target = pickAnchor ?: root
        if (pickStarted) {
            val cur = pickTarget?.get()
            if (cur === target) return
            stopSampling(reset = false)
        }
        try {
            val params = pickParamsClass!!.getConstructor().newInstance()
            setField(params, "frameInterval", 7)
            setField(params, "crossLayer", true)
            setField(params, "mode", enumValueOfField(pickParamsClass!!, "COLOR_PICK_MODE_VALUE", 0))
            setField(params, "needCallback", true)
            val handler = InvocationHandler { _, method, args ->
                if (method.name == "colorChangedEx" && args != null && args.size >= 2) {
                    val result = args[1]
                    val avg = getField(result, "avgValue") as? Int ?: -1
                    mainHandler.post { onSample(root, avg) }
                }
                null
            }
            val listener = Proxy.newProxyInstance(
                listenerClass!!.classLoader, arrayOf(listenerClass), handler
            )
            setColorPick!!.invoke(null, target, listener, params)
            pickStarted = true
            pickTarget = WeakReference(target)
            rootRef = WeakReference(root)
        } catch (t: Throwable) { pickStarted = false }
    }

    private fun setField(target: Any, name: String, value: Any?) {
        val f: Field = target.javaClass.getField(name)
        f.set(target, value)
    }

    private fun getField(target: Any, name: String): Any? = try {
        val f = target.javaClass.getField(name)
        f.get(target)
    } catch (t: Throwable) { null }

    private fun enumValueOfField(cls: Class<*>, name: String, fallback: Int): Any = try {
        cls.getField(name).get(null)
    } catch (t: Throwable) { fallback }

    fun stop() {
        stopSampling(reset = true)
    }

    private fun stopSampling(reset: Boolean) {
        if (reset) {
            blackLabels = null
            value = -1f
            lifted = false
            liftSince = 0L
            settle()
            labelColor = 0
        }
        if (!pickStarted) return
        val cur = pickTarget?.get()
        try {
            if (cur != null) removeColorPick?.invoke(null, cur)
        } catch (t: Throwable) { /* ignore */ }
        pickStarted = false
        pickTarget = null
        rootRef = null
    }

    /** Honor's recipe: one sample decides against the hysteresis band, the colour glides on a spring. */
    private fun onSample(root: View, raw: Int) {
        if (!pickStarted || pickTarget?.get() == null) return
        if (raw < 0 || raw > 100) return
        val v = raw / 100f
        value = v
        val want = when (blackLabels) {
            null -> v > (WHITE_BELOW + BLACK_ABOVE) / 2f
            else -> when {
                v >= BLACK_ABOVE -> true
                v <= WHITE_BELOW -> false
                else -> blackLabels!!
            }
        }
        if (blackLabels == null) {
            blackLabels = want
            mix = if (want) 1f else 0f
            vel = 0f
            labelColor = labelArgb()
            recolor(root)
        } else if (want != blackLabels) {
            blackLabels = want
            glide(root)
        }
        // Frosted lift over near-black restyles the keys' mask (Honor recipe).
        val liftWant = if (lifted) v < 0.18f else v < 0.10f
        if (liftWant != lifted) {
            val typing = SystemClock.uptimeMillis() - lastTouchAt < 700
            val hold = if (typing) 400L else 180L
            if (liftSince == 0L) liftSince = SystemClock.uptimeMillis()
            if (SystemClock.uptimeMillis() - liftSince < hold) return
            liftSince = 0L
            lifted = liftWant
            keyMaterialCache.clear()   // key mask depends on the lift state
        }
    }

    /** Re-register sampling after onStartInputView when the view tree survived. */
    fun resume(root: View) {
        if (!isAvailable() || pickStarted) return
        start(root, findCenterKey(root))
    }

    /** Set by the key-touch path so the lift hold ignores taps (port: Haptics.lastTouchAt). */
    @Volatile var lastTouchAt: Long = 0L

    private fun labelArgb(): Int {
        val decided = blackLabels ?: return 0
        val c = (255f * (1f - mix.coerceIn(0f, 1f))).toInt().coerceIn(0, 255)
        return if (decided || c > 0) Color.rgb(c, c, c) else Color.WHITE
    }

    private fun glide(root: View) {
        rootRef = WeakReference(root)
        if (animating) return
        animating = true
        lastFrameNs = 0L
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(ns: Long) {
            if (!animating) return
            try {
                val root = rootRef?.get()
                if (root == null || blackLabels == null || !root.isAttachedToWindow) {
                    settle(); return
                }
                val dt = if (lastFrameNs == 0L) 1f / 120f
                else minOf(0.05f, (ns - lastFrameNs) / 1e9f)
                lastFrameNs = ns
                val target = if (blackLabels!!) 1f else 0f
                var rem = dt
                while (rem > 0f) {
                    val h = minOf(0.004f, rem)
                    val acc = -STIFFNESS * (mix - target) - DAMPING * vel
                    vel += acc * h
                    mix += vel * h
                    rem -= h
                }
                val done = kotlin.math.abs(mix - target) < 0.004f && kotlin.math.abs(vel) < 0.05f
                if (done) { mix = target; vel = 0f }
                labelColor = labelArgb()
                recolor(root)
                if (done) { animating = false; return }
                Choreographer.getInstance().postFrameCallback(this)
            } catch (t: Throwable) {
                settle()
            }
        }
    }

    private fun settle() {
        animating = false
        try { Choreographer.getInstance().removeFrameCallback(frameCallback) } catch (ignored: RuntimeException) {}
        if (blackLabels != null) mix = if (blackLabels!!) 1f else 0f
        vel = 0f
    }

    private const val TAG_ORIG_TEXT = 0x6c6b0015
    private const val TAG_OURS_TEXT = 0x6c6b0016
    private const val TAG_ORIG_FILTER = 0x6c6b0017
    private const val TAG_KEEP_OWN_COLORS = 0x6c6b0018

    /**
     * Marks a view that shows real content (for example a clipboard image
     * thumbnail) so the adaptive label recolour leaves its colours untouched.
     */
    fun keepOwnColors(view: View) {
        view.setTag(TAG_KEEP_OWN_COLORS, true)
        if (view is ImageView) view.colorFilter = null
    }

    private fun keepsOwnColors(view: View): Boolean =
        view.getTag(TAG_KEEP_OWN_COLORS) == true

    /**
     * Repaint every label and icon under [root] with the current adaptive
     * colour (GlassLabels.paintLabels0): main labels full strength, hint
     * labels softer, icons via SRC_IN filter. Originals are tagged so the
     * colour can be restored if adaptive mode ever turns off.
     */
    fun recolor(root: View) {
        val col = labelColor
        try {
            walk(root, col)
            root.invalidate()
        } catch (t: Throwable) { /* keep keyboard alive */ }
    }

    private fun walk(v: View, col: Int) {
        when (v) {
            is TextView -> {
                if (col == 0) {
                    val orig = v.getTag(TAG_ORIG_TEXT)
                    if (orig is Int) {
                        v.setTextColor(orig)
                        v.setTag(TAG_ORIG_TEXT, null)
                        v.setTag(TAG_OURS_TEXT, null)
                    }
                    return
                }
                val ours = v.getTag(TAG_OURS_TEXT)
                val cur = v.currentTextColor
                if (ours == null || ours as? Int != cur) {
                    if (v.getTag(TAG_ORIG_TEXT) == null) v.setTag(TAG_ORIG_TEXT, cur)
                }
                if (cur != col) {
                    v.setTextColor(col)
                    v.setTag(TAG_OURS_TEXT, col)
                }
                if (v is EditText) {
                    val hint = (col and 0x00ffffff) or 0x8c000000.toInt()
                    if (v.currentHintTextColor != hint) v.setHintTextColor(hint)
                }
            }
            is ImageView -> {
                if (!AdaptiveLabelRecolorPolicy.shouldApplyLabelFilter(
                        isImageView = true,
                        keepOwnColors = keepsOwnColors(v)
                    )
                ) {
                    // Real content (e.g. a clipboard image thumbnail) keeps its
                    // own colours; an SRC_IN label filter would flatten it into
                    // a solid label-coloured block (a misleading blank tile).
                    if (v.colorFilter != null) v.colorFilter = null
                    v.setTag(TAG_ORIG_FILTER, null)
                    return
                }
                if (col == 0) {
                    val orig = v.getTag(TAG_ORIG_FILTER)
                    v.colorFilter = null
                    v.setTag(TAG_ORIG_FILTER, null)
                    return
                }
                if (v.getTag(TAG_ORIG_FILTER) == null) v.setTag(TAG_ORIG_FILTER, true)
                v.setColorFilter(col, android.graphics.PorterDuff.Mode.SRC_IN)
            }
            is android.view.ViewGroup -> {
                for (i in 0 until v.childCount) walk(v.getChildAt(i), col)
            }
        }
    }

    /** Reset colour tracking on a freshly built keyboard ( originals re-tagged on next recolor ). */
    fun onKeyboardRebuilt(root: View) {
        if (!isAvailable()) return
        // Re-apply the body material and restart sampling on the new view tree.
        applyBodyMaterial(root, 28)
        val anchor = findCenterKey(root)
        start(root, anchor)
        if (labelColor != 0) recolor(root)
    }

    private fun findCenterKey(v: View): View? {
        // A text key roughly in the middle rows: prefer a TextView with one character.
        if (v is TextView && v.text?.length == 1 && v.width > 0) {
            val loc = IntArray(2)
            v.getLocationInWindow(loc)
            return v
        }
        if (v is android.view.ViewGroup) {
            var best: View? = null
            var bestDist = Int.MAX_VALUE
            val displayH = v.resources.displayMetrics.heightPixels
            for (i in 0 until v.childCount) {
                val child = v.getChildAt(i)
                if (child.width == 0) continue
                val found = findCenterKey(child) ?: continue
                val loc = IntArray(2)
                found.getLocationInWindow(loc)
                val dist = kotlin.math.abs(loc[1] - displayH / 2)
                if (dist < bestDist) { bestDist = dist; best = found }
            }
            return best
        }
        return null
    }
}

/**
 * Pure, JVM-testable policy for the Honor key-material cache.
 *
 * The Honor liquid-glass material bakes [radiusDp] (shape corner radius) and
 * the [lifted] state (mask colour) into the constructed object, so a cached
 * material may be reused for a new view only when BOTH values match the
 * requested ones. This mirrors the cache logic in [HonorGlassBridge].
 */
internal object KeyMaterialCachePolicy {
    fun canReuse(
        cachedRadiusDp: Int?,
        cachedLifted: Boolean,
        requestedRadiusDp: Int,
        requestedLifted: Boolean
    ): Boolean =
        cachedRadiusDp != null &&
            cachedRadiusDp == requestedRadiusDp &&
            cachedLifted == requestedLifted

    fun key(radiusDp: Int, lifted: Boolean): Pair<Int, Boolean> = radiusDp to lifted
}

/**
 * Pure, JVM-testable policy for the Honor body-material cache.
 *
 * The Honor liquid-glass body material bakes [radiusDp] (shape corner radius)
 * and the [dark] flag (tint mask) into the constructed object, so a cached
 * material may be reused for a new view only when BOTH values match the
 * requested ones. This mirrors the cache logic in [HonorGlassBridge].
 */
internal object BodyMaterialCachePolicy {
    fun canReuse(
        cachedRadiusDp: Int?,
        cachedDark: Boolean,
        requestedRadiusDp: Int,
        requestedDark: Boolean
    ): Boolean =
        cachedRadiusDp != null &&
            cachedRadiusDp == requestedRadiusDp &&
            cachedDark == requestedDark

    fun key(radiusDp: Int, dark: Boolean): Pair<Int, Boolean> = radiusDp to dark
}

/**
 * Pure, JVM-testable rule for the Honor adaptive label recolour walk.
 *
 * The keyboard labels and decorative monochrome icons follow the sampled
 * backdrop brightness using a SRC_IN colour filter. Image views that show
 * real content (for example clipboard image thumbnails) must keep their own
 * colours: the same filter would replace the picture with a solid
 * label-coloured block while the underlying image stays valid.
 */
internal object AdaptiveLabelRecolorPolicy {
    fun shouldApplyLabelFilter(isImageView: Boolean, keepOwnColors: Boolean): Boolean =
        isImageView && !keepOwnColors
}
