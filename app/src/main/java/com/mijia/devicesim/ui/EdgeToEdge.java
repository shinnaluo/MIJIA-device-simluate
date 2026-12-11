package com.mijia.devicesim.ui;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/**
 * 系统栏适配的唯一入口（v520 起）。
 *
 * <p>以前主题里把状态栏/导航栏设成透明就收工，但代码里没有任何 insets 处理：
 * 内容还是靠窗口自动躲让，底部那一条（手势导航的「小白条」）只能看到系统刷的一层灰底，
 * 和液态背景对不上。这里改成真 edge-to-edge：
 *
 * <ul>
 *   <li>状态栏/导航栏全透明，关掉导航栏对比遮罩，图标保持深色；
 *   <li>顶栏（AppCompat 的 ActionBarContainer）吃状态栏高度当上边距；
 *   <li>内容区吃左右（横屏刘海）与底部（导航栏或输入法，取大的那个）内边距；
 *   <li>窗口背景仍然铺满整屏，所以状态栏/小白条底下是渐变色，不是一块杂色条。
 * </ul>
 *
 * <p>insets 直接拦在 DecorView 上并消费掉：AppCompat 自己也挂了监听，两套一起跑会把
 * 状态栏高度加两遍。
 *
 * <p>v521：标题压正文。AppCompat 的 ActionBarOverlayLayout 布局时把所有子 View 都摆在
 * paddingTop + 自己的 marginTop 上，不会因为顶栏高就自动把内容往下推；之前内容顶内边距只写了
 * 状态栏高度，于是内容从顶栏底下往上顶了整整一个标题栏，页面第一行被标题盖住。
 * 现在顶内边距 = 状态栏高度 + 顶栏实际高度，并且跟着布局（顶栏量完高度、转屏、输入法弹收）重算。
 */
public final class EdgeToEdge {

    private EdgeToEdge() {
    }

    /** 给一个 Activity 打开 edge-to-edge。onCreate 里 setContentView 之后调一次。*/
    public static void apply(Activity act) {
        if (act == null) return;
        Window window = act.getWindow();
        if (window == null) return;

        prepareBars(window);

        final View decor = window.getDecorView();
        final View content = act.findViewById(android.R.id.content);
        if (content == null) return;
        final View actionBar = findActionBar(decor);

        WindowCompat.setDecorFitsSystemWindows(window, false);

        ViewCompat.setOnApplyWindowInsetsListener(decor, (v, insets) -> {
            relayout(act, content, actionBar, v, insets);
            // 顶栏是布局时才量出高度的，insets 回调里拿不到，补一次
            v.post(() -> relayout(act, content, actionBar, v, ViewCompat.getRootWindowInsets(v)));
            return WindowInsetsCompat.CONSUMED;
        });

        // 顶栏量出高度、转屏、页面切换都会再走一次布局，这里按实际位置重算，防止顶内边距偏小
        content.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or_, ob) ->
                relayout(act, content, actionBar, decor, ViewCompat.getRootWindowInsets(decor)));

        ViewCompat.requestApplyInsets(decor);
    }

    /** 透明系统栏 + 深色图标 + 关掉导航栏对比遮罩。弹窗也走这里。*/
    public static void prepareBars(Window window) {
        if (window == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            // 手势导航绘制的会话没有分隔线，不关掉会有一条浅色描边
            window.setNavigationBarDividerColor(Color.TRANSPARENT);
            // 有的 ROM 会无视主题里的 enforceNavigationBarContrast，这里再钉一次
            window.setNavigationBarContrastEnforced(false);
        }
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window, window.getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(true);
            controller.setAppearanceLightNavigationBars(true);
        }
    }

    /** 按 insets 给顶栏和内容让位。会被多次调用，值没变就不动，避免布局死循环。*/
    private static void relayout(Activity act, View content, View actionBar, View decor, WindowInsetsCompat insets) {
        if (insets == null || content == null) return;
        Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
        Insets cut = insets.getInsets(WindowInsetsCompat.Type.displayCutout());
        Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
        int left = Math.max(bars.left, cut.left);
        int right = Math.max(bars.right, cut.right);
        int top = Math.max(bars.top, cut.top);
        int bottom = Math.max(Math.max(bars.bottom, cut.bottom), ime.bottom);
        int barHeight = actionBar == null ? 0 : barHeight(act, actionBar);

        if (actionBar != null) {
            ViewGroup.LayoutParams raw = actionBar.getLayoutParams();
            if (raw instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) raw;
                if (lp.topMargin != top) {
                    lp.topMargin = top;
                    actionBar.setLayoutParams(lp);
                }
            }
        }

        int topPad = top + barHeight;
        if (content.getPaddingLeft() != left || content.getPaddingTop() != topPad
                || content.getPaddingRight() != right || content.getPaddingBottom() != bottom) {
            content.setPadding(left, topPad, right, bottom);
        }
    }

    /** 顶栏实际高度：优先量出来的，其次布局参数，最后退回主题里的 actionBarSize。*/
    private static int barHeight(Activity act, View actionBar) {
        int measured = actionBar.getHeight();
        if (measured > 0) return measured;
        ViewGroup.LayoutParams lp = actionBar.getLayoutParams();
        if (lp != null && lp.height > 0) return lp.height;
        if (act == null) return 0;
        TypedValue tv = new TypedValue();
        if (act.getTheme().resolveAttribute(android.R.attr.actionBarSize, tv, true)) {
            return TypedValue.complexToDimensionPixelSize(tv.data, act.getResources().getDisplayMetrics());
        }
        return 0;
    }

    /**
     * 找 AppCompat 的顶栏容器。
     *
     * <p>不写死 id：不同 AppCompat 版本的布局里 id 有的是框架 id、有的是库内 id，
     * 按类名找更稳。找不到就返回 null，内容只让状态栏高度。
     */
    private static View findActionBar(View decor) {
        if (decor == null) return null;
        return findActionBar(decor, 0);
    }

    private static View findActionBar(View view, int depth) {
        if (view == null || depth > 6) return null;
        if (view.getClass().getSimpleName().contains("ActionBarContainer")) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View hit = findActionBar(group.getChildAt(i), depth + 1);
                if (hit != null) return hit;
            }
        }
        return null;
    }
}
