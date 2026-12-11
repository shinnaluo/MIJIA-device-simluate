package com.mijia.devicesim.ui;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/**
 * 系统栏适配的唯一入口（v520）。
 *
 * <p>以前主题里把状态栏/导航栏设成透明就收工，但代码里没有任何 insets 处理：
 * 内容还是靠窗口自动躲让，底部那一条（手势导航的「小白条」）只能看到系统给的一层灰底，
 * 和液态背景对不上。这里改成真 edge-to-edge：
 *
 * <ul>
 *   <li>状态栏/导航栏全透明，关掉导航栏对比遮罩（那层灰就是它刷的），图标保持深色；
 *   <li>顶栏（AppCompat 的 ActionBarContainer）吃状态栏高度当上边距，玻璃底线不再被状态栏切掉；
 *   <li>内容区吃左右（横屏刘海）与底部（导航栏或输入法，取大的那个）内边距；
 *   <li>窗口背景仍然铺满整屏，所以状态栏/小白条底下是渐变色，不是一块杂色条。
 * </ul>
 *
 * <p>insets 直接拦在 DecorView 上并消费掉：AppCompat 自己也挂了监听，两套一起跑会把
 * 状态栏高度加两遍。找不到 ActionBar 时退回系统自动躲让，行为与 v519 一致，不会更差。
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
        final View actionBar = findActionBar(decor);
        if (content == null) return;

        WindowCompat.setDecorFitsSystemWindows(window, false);

        ViewCompat.setOnApplyWindowInsetsListener(decor, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets cut = insets.getInsets(WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            int left = Math.max(bars.left, cut.left);
            int right = Math.max(bars.right, cut.right);
            int top = Math.max(bars.top, cut.top);
            int bottom = Math.max(Math.max(bars.bottom, cut.bottom), ime.bottom);

            // 顶栏：把状态栏高度加在 ActionBar 的上边距上，它自己高度不变，标题不会被压扁
            if (actionBar != null) {
                ViewGroup.LayoutParams raw = actionBar.getLayoutParams();
                if (raw instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) raw;
                    if (lp.topMargin != top) {
                        lp.topMargin = top;
                        actionBar.setLayoutParams(lp);
                    }
                }
            } else {
                // 没有顶栏：状态栏高度算进内容区
                content.setPadding(left, top, right, bottom);
                return WindowInsetsCompat.CONSUMED;
            }

            content.setPadding(left, 0, right, bottom);
            return WindowInsetsCompat.CONSUMED;
        });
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

    /**
     * 找 AppCompat 的顶栏容器。
     *
     * <p>不写死 id：不同 AppCompat 版本的布局里 id 有的是框架 id、有的是库内 id，
     * 按类名找更稳。找不到就返回 null，调用方退回自动躲让。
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
