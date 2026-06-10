package com.dagu.statusbarnotifycounter

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.lang.reflect.Method
import kotlin.math.max
import kotlin.math.roundToInt

class XposedInitEntry : XposedModule() {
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
                    updateCounterIcon(chain.getThisObject())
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
            val maxIcons = getIntField(containerObject, "mMaxIcons", Int.MAX_VALUE)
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
            if (current is CountDrawable) {
                current.update(first, count, color)
            } else {
                if (current != null && first.getTag(R.id.tag_original_notification_icon) == null) {
                    first.setTag(R.id.tag_original_notification_icon, current)
                }
                setIconDrawable(first, CountDrawable(first, count, color))
            }

            syncCounterDrawableColor(first)
            setVisibleState(first, STATE_ICON)
            setIconStateVisibleState(containerObject, first, STATE_ICON)
            first.visibility = View.VISIBLE
            first.alpha = 1.0f

            for (i in 1 until count) {
                val child = container.getChildAt(i)
                setVisibleState(child, STATE_HIDDEN)
                setIconStateVisibleState(containerObject, child, STATE_HIDDEN)
                child.visibility = View.INVISIBLE
                child.alpha = 0.0f
            }

            setBooleanField(containerObject, "mIsShowingOverflowDot", false)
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
        }
    }

    private fun getCurrentDrawable(view: View): Drawable? {
        return try {
            val method = view.javaClass.getMethod("getDrawable")
            method.invoke(view) as? Drawable
        } catch (_: Throwable) {
            null
        }
    }

    private fun setIconDrawable(view: View, drawable: Drawable) {
        try {
            val method = view.javaClass.getMethod("setImageDrawable", Drawable::class.java)
            method.invoke(view, drawable)
            view.invalidate()
        } catch (t: Throwable) {
            log(LOG_ERROR, TAG, "Failed to set notification icon drawable on ${view.javaClass.name}", t)
        }
    }

    private fun setVisibleState(view: View, state: Int) {
        try {
            val method = view.javaClass.getMethod(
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
            val field = container.javaClass.getDeclaredField("mIconStates")
            field.isAccessible = true
            val states = field.get(container) as? Map<*, *> ?: return
            val iconState = states[child] ?: return
            val visibleState = iconState.javaClass.getDeclaredField("visibleState")
            visibleState.isAccessible = true
            visibleState.setInt(iconState, state)
        } catch (_: Throwable) {
        }
    }

    private fun getIntField(target: Any, name: String, fallback: Int): Int {
        return try {
            val field = target.javaClass.getDeclaredField(name)
            field.isAccessible = true
            field.getInt(target)
        } catch (_: Throwable) {
            fallback
        }
    }

    private fun getFloatField(target: Any, name: String, fallback: Float): Float {
        return try {
            val field = target.javaClass.getDeclaredField(name)
            field.isAccessible = true
            field.getFloat(target)
        } catch (_: Throwable) {
            fallback
        }
    }

    private fun getCurrentIconColor(view: View): Int {
        var color = getIntField(view, "mCurrentSetColor", 0)
        if (color == 0) {
            color = getIntField(view, "mDrawableColor", 0)
        }
        if (color == 0) {
            color = getIntField(view, "mIconColor", 0)
        }
        if (color == 0) {
            color = getIntField(view, "mDecorColor", 0)
        }
        if (color == 0) {
            return FALLBACK_ICON_COLOR
        }

        val dozeAmount = getFloatField(view, "mDozeAmount", 0.0f)
        return if (dozeAmount > 0.0f) {
            interpolateColors(dozeAmount, color, Color.WHITE)
        } else {
            color
        }
    }

    private fun setBooleanField(target: Any, name: String, value: Boolean) {
        try {
            val field = target.javaClass.getDeclaredField(name)
            field.isAccessible = true
            field.setBoolean(target, value)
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

        init {
            update(view, count, color)
        }

        fun update(view: View, count: Int, color: Int) {
            label = labelFor(count)
            val width = max(view.width, view.measuredWidth)
            val height = max(view.height, view.measuredHeight)
            intrinsicSize = max(1, max(width, height))
            setTextColor(color)
            textPaint.textSize = intrinsicSize * 1.05f
        }

        fun setTextColor(color: Int) {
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
            this.alpha = alpha
            textPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            invalidateSelf()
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
    }
}
