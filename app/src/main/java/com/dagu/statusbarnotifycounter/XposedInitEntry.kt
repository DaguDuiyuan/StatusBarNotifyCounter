package com.dagu.statusbarnotifycounter

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.lang.reflect.Field
import java.lang.reflect.Method
import kotlin.math.max
import kotlin.math.roundToInt

class XposedInitEntry : XposedModule() {
    private var maxIconsField: Field? = null
    private var isShowingOverflowDotField: Field? = null
    private var iconStatesField: Field? = null
    private var getDrawableMethod: Method? = null
    private var setImageDrawableMethod: Method? = null
    private var setVisibleStateMethod: Method? = null
    private var currentSetColorField: Field? = null
    private var drawableColorField: Field? = null
    private var iconColorField: Field? = null
    private var decorColorField: Field? = null
    private var dozeAmountField: Field? = null

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        sBase = this
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        super.onPackageReady(param)
        if (!param.isFirstPackage || param.packageName != SYSTEM_UI) {
            return
        }
        hookNotificationIconContainer(param.classLoader)
        hookStatusBarIconView(param.classLoader)
    }

    @SuppressLint("PrivateApi")
    private fun hookNotificationIconContainer(classLoader: ClassLoader) {
        try {
            val containerClass = Class.forName(CONTAINER_CLASS, false, classLoader)
            maxIconsField = containerClass.declaredFieldOrNull("mMaxIcons")
            isShowingOverflowDotField = containerClass.declaredFieldOrNull("mIsShowingOverflowDot")
            iconStatesField = containerClass.declaredFieldOrNull("mIconStates")
            val onMeasure = containerClass.getDeclaredMethod(
                "onMeasure",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
            val applyIconStates = containerClass.getDeclaredMethod("applyIconStates")

            sBase.hook(onMeasure)
                .setPriority(PRIORITY_DEFAULT)
                .intercept { chain ->
                    val result = chain.proceed()
                    updateCounterIcon(chain.thisObject)
                    result
                }

            sBase.hook(applyIconStates)
                .setPriority(PRIORITY_DEFAULT)
                .intercept { chain ->
                    val result = chain.proceed()
                    updateCounterIcon(chain.thisObject)
                    result
                }
        } catch (t: Throwable) {
            log(LOG_ERROR, TAG, "Failed to hook $CONTAINER_CLASS", t)
        }
    }

    @SuppressLint("PrivateApi")
    private fun hookStatusBarIconView(classLoader: ClassLoader) {
        try {
            val iconViewClass = Class.forName(ICON_VIEW_CLASS, false, classLoader)
            getDrawableMethod = iconViewClass.methodOrNull("getDrawable")
            setImageDrawableMethod = iconViewClass.methodOrNull("setImageDrawable", Drawable::class.java)
            setVisibleStateMethod = iconViewClass.methodOrNull(
                "setVisibleState",
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
            )
            currentSetColorField = iconViewClass.declaredFieldOrNull("mCurrentSetColor")
            drawableColorField = iconViewClass.declaredFieldOrNull("mDrawableColor")
            iconColorField = iconViewClass.declaredFieldOrNull("mIconColor")
            decorColorField = iconViewClass.declaredFieldOrNull("mDecorColor")
            dozeAmountField = iconViewClass.declaredFieldOrNull("mDozeAmount")

            hookIconColorMethod(iconViewClass, "setStaticDrawableColor", Int::class.javaPrimitiveType!!)
            hookIconColorMethod(
                iconViewClass,
                "setStaticDrawableColor",
                Int::class.javaPrimitiveType!!,
                Int::class.javaPrimitiveType!!,
            )
            hookIconColorMethod(iconViewClass, "setDecorColor", Int::class.javaPrimitiveType!!)
            hookIconColorMethod(
                iconViewClass,
                "setIconColor",
                Int::class.javaPrimitiveType!!,
                Boolean::class.javaPrimitiveType!!,
            )
            hookIconColorMethod(iconViewClass, "setTintAlpha", Float::class.javaPrimitiveType!!)
            hookIconColorMethod(iconViewClass, "updateIconColor")
        } catch (t: Throwable) {
            log(LOG_ERROR, TAG, "Failed to hook $ICON_VIEW_CLASS", t)
        }
    }

    private fun hookIconColorMethod(
        iconViewClass: Class<*>,
        name: String,
        vararg parameterTypes: Class<*>,
    ) {
        try {
            val method = iconViewClass.getDeclaredMethod(name, *parameterTypes)
            sBase.hook(method)
                .setPriority(PRIORITY_LOWEST)
                .intercept { chain ->
                    val result = chain.proceed()
                    syncCounterDrawableColor(chain.thisObject)
                    result
                }
        } catch (_: NoSuchMethodException) {
        } catch (t: Throwable) {
            log(LOG_ERROR, TAG, "Failed to hook $ICON_VIEW_CLASS#$name", t)
        }
    }

    private fun updateCounterIcon(containerObject: Any?) {
        val container = containerObject as? ViewGroup ?: return
        try {
            val maxIcons = getIntField(maxIconsField, containerObject, Int.MAX_VALUE)
            if (maxIcons != 1) {
                restoreNotificationIcons(container)
                return
            }

            val count = container.childCount
            if (count <= 0) {
                return
            }

            val first = container.getChildAt(0)
            val current = getCurrentDrawable(first)
            val color = getCurrentIconColor(first)
            val counter = if (current is CountDrawable) {
                current.update(first, count, color)
                current
            } else {
                if (current != null && first.getTag(R.id.tag_original_notification_icon) == null) {
                    first.setTag(R.id.tag_original_notification_icon, current)
                }
                CountDrawable(first, count, color).also { setIconDrawable(first, it) }
            }

            val officialState = getIconStateVisibleState(containerObject, first)
            val viewWidth = currentWidth(first)
            val baselineWidth = if (officialState == null || officialState == STATE_ICON) {
                counter.observeFullWidth(viewWidth)
            } else {
                counter.fullWidth
            }
            val widthInsufficient = (officialState != null && officialState != STATE_ICON) ||
                (baselineWidth > 1 && viewWidth > 0 && viewWidth + 1 < baselineWidth)

            if (widthInsufficient) {
                hideIcon(containerObject, first)
                for (i in 1 until count) {
                    hideIcon(containerObject, container.getChildAt(i))
                }
                setBooleanField(isShowingOverflowDotField, containerObject, false)
                return
            }

            setVisibleState(first, STATE_ICON)
            setIconStateVisibleState(containerObject, first, STATE_ICON)
            if (first.visibility != View.VISIBLE) {
                first.visibility = View.VISIBLE
            }
            if (first.alpha != 1.0f) {
                first.alpha = 1.0f
            }

            for (i in 1 until count) {
                hideIcon(containerObject, container.getChildAt(i))
            }

            setBooleanField(isShowingOverflowDotField, containerObject, false)
        } catch (t: Throwable) {
            log(LOG_ERROR, TAG, "Failed to update notification counter icon", t)
        }
    }

    private fun syncCounterDrawableColor(viewObject: Any?) {
        val view = viewObject as? View ?: return
        val drawable = getCurrentDrawable(view)
        if (drawable is CountDrawable) {
            drawable.setTextColor(getCurrentIconColor(view))
            view.invalidate()
        }
    }

    private fun restoreNotificationIcons(container: ViewGroup) {
        for (i in 0 until container.childCount) {
            restoreOriginalIconIfNeeded(container.getChildAt(i))
        }
    }

    private fun restoreOriginalIconIfNeeded(view: View) {
        val original = view.getTag(R.id.tag_original_notification_icon)
        if (original is Drawable) {
            setIconDrawable(view, original)
            view.setTag(R.id.tag_original_notification_icon, null)
            view.alpha = 1.0f
            view.visibility = View.VISIBLE
        }
    }

    private fun hideIcon(containerObject: Any, child: View) {
        setVisibleState(child, STATE_HIDDEN)
        setIconStateVisibleState(containerObject, child, STATE_HIDDEN)
        if (child.visibility != View.INVISIBLE) {
            child.visibility = View.INVISIBLE
        }
        if (child.alpha != 0.0f) {
            child.alpha = 0.0f
        }
    }

    private fun currentWidth(view: View): Int {
        return if (view.measuredWidth > 0) view.measuredWidth else view.width
    }

    private fun getIconStateVisibleState(container: Any, child: View): Int? {
        return try {
            val field = iconStatesField ?: container.javaClass.declaredFieldOrNull("mIconStates")
            if (field == null) {
                return null
            }
            val states = field.get(container) as? Map<*, *> ?: return null
            val iconState = states[child] ?: return null
            val visibleState = iconState.javaClass.getDeclaredField("visibleState")
            visibleState.isAccessible = true
            visibleState.getInt(iconState)
        } catch (_: Throwable) {
            null
        }
    }

    private fun getCurrentDrawable(view: View): Drawable? {
        return try {
            val method = getDrawableMethod ?: view.javaClass.getMethod("getDrawable")
            method.invoke(view) as? Drawable
        } catch (_: Throwable) {
            null
        }
    }

    private fun setIconDrawable(view: View, drawable: Drawable) {
        try {
            val method = setImageDrawableMethod
                ?: view.javaClass.getMethod("setImageDrawable", Drawable::class.java)
            method.invoke(view, drawable)
            view.invalidate()
        } catch (t: Throwable) {
            log(LOG_ERROR, TAG, "Failed to set notification icon drawable on ${view.javaClass.name}", t)
        }
    }

    private fun setVisibleState(view: View, state: Int) {
        try {
            val method = setVisibleStateMethod ?: view.javaClass.getMethod(
                    "setVisibleState",
                    Int::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                )
            method.invoke(view, state, false)
        } catch (_: Throwable) {
        }
    }

    private fun setIconStateVisibleState(container: Any, child: View, state: Int) {
        try {
            val field = iconStatesField ?: container.javaClass.declaredFieldOrNull("mIconStates")
            if (field == null) {
                return
            }
            val states = field.get(container) as? Map<*, *> ?: return
            val iconState = states[child] ?: return
            val visibleState = iconState.javaClass.getDeclaredField("visibleState")
            visibleState.isAccessible = true
            visibleState.setInt(iconState, state)
        } catch (_: Throwable) {
        }
    }

    private fun getIntField(field: Field?, target: Any, fallback: Int): Int {
        return try {
            field?.getInt(target) ?: fallback
        } catch (_: Throwable) {
            fallback
        }
    }

    private fun getFloatField(field: Field?, target: Any, fallback: Float): Float {
        return try {
            field?.getFloat(target) ?: fallback
        } catch (_: Throwable) {
            fallback
        }
    }

    private fun getCurrentIconColor(view: View): Int {
        var color = getIntField(currentSetColorField, view, 0)
        if (color == 0) {
            color = getIntField(drawableColorField, view, 0)
        }
        if (color == 0) {
            color = getIntField(iconColorField, view, 0)
        }
        if (color == 0) {
            color = getIntField(decorColorField, view, 0)
        }
        if (color == 0) {
            return FALLBACK_ICON_COLOR
        }

        val dozeAmount = getFloatField(dozeAmountField, view, 0.0f)
        return if (dozeAmount > 0.0f) {
            interpolateColors(dozeAmount, color, Color.WHITE)
        } else {
            color
        }
    }

    private fun setBooleanField(field: Field?, target: Any, value: Boolean) {
        try {
            field?.setBoolean(target, value)
        } catch (_: Throwable) {
        }
    }

    private class CountDrawable(view: View, count: Int, color: Int) : Drawable() {
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        private var label = ""
        private var intrinsicSize = 1
        private var alpha = 255
        private var textColor = 0
        private var baselineWidth = 1

        val fullWidth: Int
            get() = baselineWidth

        fun observeFullWidth(width: Int): Int {
            if (width > baselineWidth) {
                baselineWidth = width
            }
            return baselineWidth
        }

        init {
            update(view, count, color)
        }

        fun update(view: View, count: Int, color: Int) {
            val nextLabel = labelFor(count)
            val width = if (view.measuredWidth > 0) view.measuredWidth else view.width
            val height = if (view.measuredHeight > 0) view.measuredHeight else view.height
            val candidateSize = max(1, max(width, height))
            // Keep the original full size; when the view is squeezed narrower we hide it
            // instead of shrinking the counter.
            val nextIntrinsicSize = max(intrinsicSize, candidateSize)
            if (label == nextLabel && intrinsicSize == nextIntrinsicSize && textColor == color) {
                return
            }

            label = nextLabel
            intrinsicSize = nextIntrinsicSize
            textPaint.textSize = intrinsicSize * 1.05f
            textColor = color
            textPaint.color = color
            textPaint.alpha = alpha
            invalidateSelf()
        }

        fun setTextColor(color: Int) {
            if (textColor == color && textPaint.alpha == alpha) {
                return
            }
            textColor = color
            textPaint.color = color
            textPaint.alpha = alpha
            invalidateSelf()
        }

        override fun draw(canvas: Canvas) {
            val bounds = bounds
            val metrics = textPaint.fontMetrics
            val x = bounds.exactCenterX()
            val y = bounds.exactCenterY() - ((metrics.ascent + metrics.descent) / 2f)
            canvas.drawText(label, x, y, textPaint)
        }

        override fun setAlpha(alpha: Int) {
            if (this.alpha == alpha) {
                return
            }
            this.alpha = alpha
            textPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        override fun getIntrinsicWidth(): Int = intrinsicSize

        override fun getIntrinsicHeight(): Int = intrinsicSize
    }

    companion object {
        private const val SYSTEM_UI = "com.android.systemui"
        private const val TAG = "StatusBarNotifyCounter"
        private const val LOG_ERROR = 6
        private const val CONTAINER_CLASS =
            "com.android.systemui.statusbar.phone.NotificationIconContainer"
        private const val ICON_VIEW_CLASS = "com.android.systemui.statusbar.StatusBarIconView"
        private const val FALLBACK_ICON_COLOR = -657931
        private const val STATE_ICON = 0
        private const val STATE_HIDDEN = 2

        private lateinit var sBase: XposedInterface

        private fun labelFor(count: Int): String {
            val value = count.coerceIn(1, 20)
            return if (value <= 10) {
                String(Character.toChars(0x2776 + value - 1))
            } else {
                String(Character.toChars(0x24EB + value - 11))
            }
        }

        private fun interpolateColors(amount: Float, from: Int, to: Int): Int {
            val fraction = amount.coerceIn(0.0f, 1.0f)
            return Color.argb(
                lerp(Color.alpha(from), Color.alpha(to), fraction),
                lerp(Color.red(from), Color.red(to), fraction),
                lerp(Color.green(from), Color.green(to), fraction),
                lerp(Color.blue(from), Color.blue(to), fraction),
            )
        }

        private fun lerp(from: Int, to: Int, fraction: Float): Int {
            return (from + ((to - from) * fraction)).roundToInt()
        }

        private fun Class<*>.declaredFieldOrNull(name: String): Field? {
            return try {
                getDeclaredField(name).apply { isAccessible = true }
            } catch (_: Throwable) {
                null
            }
        }

        private fun Class<*>.methodOrNull(name: String, vararg parameterTypes: Class<*>?): Method? {
            return try {
                getMethod(name, *parameterTypes).apply { isAccessible = true }
            } catch (_: Throwable) {
                null
            }
        }
    }
}
