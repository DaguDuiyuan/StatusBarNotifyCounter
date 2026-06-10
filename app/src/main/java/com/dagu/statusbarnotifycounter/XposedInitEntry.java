package com.dagu.statusbarnotifycounter;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint.FontMetrics;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

public class XposedInitEntry extends XposedModule {
    private static final String SYSTEM_UI = "com.android.systemui";
    private static final String TAG = "StatusBarNotifyCounter";
    private static final int LOG_ERROR = 6;
    private static final String CONTAINER_CLASS =
        "com.android.systemui.statusbar.phone.NotificationIconContainer";
    private static final int STATE_ICON = 0;
    private static final int STATE_HIDDEN = 2;

    private static XposedInterface sBase;

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        sBase = this;
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        super.onPackageReady(param);
        if (!param.isFirstPackage() || !SYSTEM_UI.equals(param.getPackageName())) {
            return;
        }
        hookNotificationIconContainer(param.getClassLoader());
    }

    private void hookNotificationIconContainer(ClassLoader classLoader) {
        try {
            Class<?> containerClass = Class.forName(CONTAINER_CLASS, false, classLoader);
            Method onMeasure = containerClass.getDeclaredMethod("onMeasure", int.class, int.class);
            Method applyIconStates = containerClass.getDeclaredMethod("applyIconStates");

            sBase.hook(onMeasure)
                .setPriority(XposedInterface.PRIORITY_DEFAULT)
                .intercept(chain -> {
                    Object result = chain.proceed();
                    updateCounterIcon(chain.getThisObject());
                    return result;
                });

            sBase.hook(applyIconStates)
                .setPriority(XposedInterface.PRIORITY_DEFAULT)
                .intercept(chain -> {
                    Object result = chain.proceed();
                    updateCounterIcon(chain.getThisObject());
                    return result;
                });
        } catch (Throwable t) {
            log(LOG_ERROR, TAG, "Failed to hook " + CONTAINER_CLASS, t);
        }

    }

    private void updateCounterIcon(Object containerObject) {
        if (!(containerObject instanceof ViewGroup container)) {
            return;
        }
        try {
            int maxIcons = getIntField(containerObject, "mMaxIcons", Integer.MAX_VALUE);
            if (maxIcons != 1) {
                restoreNotificationIcons(container);
                return;
            }

            int count = container.getChildCount();
            if (count <= 0) {
                return;
            }

            View first = container.getChildAt(0);
            restoreOriginalIconIfNeeded(first);
            Drawable original = getCurrentDrawable(first);
            if (original != null && first.getTag(R.id.tag_original_notification_icon) == null) {
                first.setTag(R.id.tag_original_notification_icon, original);
            }

            setIconDrawable(first, new CountDrawable(first, count));
            setVisibleState(first, STATE_ICON);
            setIconStateVisibleState(containerObject, first, STATE_ICON);
            first.setVisibility(View.VISIBLE);
            first.setAlpha(1.0f);

            for (int i = 1; i < count; i++) {
                View child = container.getChildAt(i);
                setVisibleState(child, STATE_HIDDEN);
                setIconStateVisibleState(containerObject, child, STATE_HIDDEN);
                child.setVisibility(View.INVISIBLE);
                child.setAlpha(0.0f);
            }

            setBooleanField(containerObject, "mIsShowingOverflowDot", false);
        } catch (Throwable t) {
            log(LOG_ERROR, TAG, "Failed to update notification counter icon", t);
        }
    }

    private void restoreNotificationIcons(ViewGroup container) {
        for (int i = 0; i < container.getChildCount(); i++) {
            restoreOriginalIconIfNeeded(container.getChildAt(i));
        }
    }

    private void restoreOriginalIconIfNeeded(View view) {
        Object original = view.getTag(R.id.tag_original_notification_icon);
        if (original instanceof Drawable drawable) {
            setIconDrawable(view, drawable);
            view.setTag(R.id.tag_original_notification_icon, null);
            view.setAlpha(1.0f);
        }
    }

    private Drawable getCurrentDrawable(View view) {
        try {
            Method method = view.getClass().getMethod("getDrawable");
            Object drawable = method.invoke(view);
            return drawable instanceof Drawable ? (Drawable) drawable : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void setIconDrawable(View view, Drawable drawable) {
        try {
            Method method = view.getClass().getMethod("setImageDrawable", Drawable.class);
            method.invoke(view, drawable);
            view.invalidate();
        } catch (Throwable t) {
            log(LOG_ERROR, TAG,
                "Failed to set notification icon drawable on " + view.getClass().getName(), t);
        }
    }

    private void setVisibleState(View view, int state) {
        try {
            Method method = view.getClass().getMethod("setVisibleState", int.class, boolean.class);
            method.invoke(view, state, false);
        } catch (Throwable ignored) {
        }
    }

    private void setIconStateVisibleState(Object container, View child, int state) {
        try {
            Field field = container.getClass().getDeclaredField("mIconStates");
            field.setAccessible(true);
            Object states = field.get(container);
            if (!(states instanceof java.util.Map<?, ?> map)) {
                return;
            }
            Object iconState = map.get(child);
            if (iconState == null) {
                return;
            }
            Field visibleState = iconState.getClass().getDeclaredField("visibleState");
            visibleState.setAccessible(true);
            visibleState.setInt(iconState, state);
        } catch (Throwable ignored) {
        }
    }

    private int getIntField(Object target, String name, int fallback) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.getInt(target);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private void setBooleanField(Object target, String name, boolean value) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.setBoolean(target, value);
        } catch (Throwable ignored) {
        }
    }

    private static String labelFor(int count) {
        int value = Math.max(1, Math.min(20, count));
        if (value <= 10) {
            return new String(Character.toChars(0x2776 + value - 1));
        }
        return new String(Character.toChars(0x24EB + value - 11));
    }

    private static final class CountDrawable extends Drawable {
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        private final String label;
        private final int intrinsicSize;

        CountDrawable(View view, int count) {
            label = labelFor(count);
            int width = Math.max(view.getWidth(), view.getMeasuredWidth());
            int height = Math.max(view.getHeight(), view.getMeasuredHeight());
            intrinsicSize = Math.max(1, Math.max(width, height));
            textPaint.setColor(0xfff5f5f5);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setTextSize(intrinsicSize * 1.05f);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            FontMetrics metrics = textPaint.getFontMetrics();
            float x = bounds.exactCenterX();
            float y = bounds.exactCenterY() - ((metrics.ascent + metrics.descent) / 2f);
            canvas.drawText(label, x, y, textPaint);
        }

        @Override
        public void setAlpha(int alpha) {
            textPaint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            textPaint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override
        public int getIntrinsicWidth() {
            return intrinsicSize;
        }

        @Override
        public int getIntrinsicHeight() {
            return intrinsicSize;
        }
    }
}
