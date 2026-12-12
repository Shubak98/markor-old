/*#######################################################
 *
 *   License of this file: Apache 2.0
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
#########################################################*/
package net.gsantner.markor.ai_assistant;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

public final class AiFullscreenHelper {
    private Activity activity;
    private Window window;
    private FrameLayout root;
    private WebView webView;
    private View bottomBar;
    private View aiButton;
    private View toolbar;
    private ViewGroup toolbarParent;
    private ViewGroup.LayoutParams toolbarParentLayoutParams;
    private int toolbarParentHeight;
    private int toolbarVisibility;
    private ActionBar actionBar;
    private boolean actionBarWasShowing;
    private int bottomBarVisibility;
    private int aiButtonVisibility;
    private ViewGroup.LayoutParams webViewLayoutParams;
    private int webViewBottomMargin;
    private int systemUiVisibility;
    private TextView exitButton;

    public boolean isFullscreen() {
        return root != null;
    }

    public String getMenuTitle() {
        return isFullscreen() ? "Exit Fullscreen" : "Fullscreen";
    }

    public boolean handleBackPressed(final boolean isStandaloneHtml, final WebView webView) {
        if (!isFullscreen()) {
            return false;
        }
        if (isStandaloneHtml && webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            exit();
        }
        return true;
    }

    public void toggle(final Activity activity, final View rootView, final WebView webView,
                       final View toolbar, final View bottomBar, final View aiButton) {
        if (isFullscreen()) {
            exit();
        } else {
            enter(activity, rootView, webView, toolbar, bottomBar, aiButton);
        }
    }

    public void exit() {
        if (!isFullscreen()) {
            return;
        }

        final Activity previousActivity = activity;
        final Window previousWindow = window;
        if (exitButton.getParent() instanceof ViewGroup) {
            ((ViewGroup) exitButton.getParent()).removeView(exitButton);
        }
        exitButton = null;

        if (bottomBar != null) {
            bottomBar.setVisibility(bottomBarVisibility);
        }
        if (webView != null && webViewLayoutParams instanceof ViewGroup.MarginLayoutParams) {
            ((ViewGroup.MarginLayoutParams) webViewLayoutParams).bottomMargin = webViewBottomMargin;
            webView.setLayoutParams(webViewLayoutParams);
        }
        if (toolbarParent != null && toolbarParentLayoutParams != null) {
            toolbarParentLayoutParams.height = toolbarParentHeight;
            toolbarParent.setLayoutParams(toolbarParentLayoutParams);
        }
        if (toolbar != null) {
            toolbar.setVisibility(toolbarVisibility);
        }
        if (actionBar != null) {
            if (actionBarWasShowing) {
                actionBar.show();
            } else {
                actionBar.hide();
            }
        }
        if (aiButton != null) {
            aiButton.setVisibility(aiButtonVisibility);
        }
        if (previousWindow != null) {
            WindowCompat.setDecorFitsSystemWindows(previousWindow, true);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                final WindowInsetsControllerCompat controller =
                        WindowCompat.getInsetsController(previousWindow, previousWindow.getDecorView());
                controller.setSystemBarsBehavior(0);
                controller.show(WindowInsetsCompat.Type.systemBars());
            }
            previousWindow.getDecorView().setSystemUiVisibility(systemUiVisibility);
        }
        clearState();
        invalidateMenu(previousActivity);
    }

    private void enter(final Activity activity, final View rootView, final WebView webView,
                       final View toolbar, final View bottomBar, final View aiButton) {
        if (activity == null || !(rootView instanceof FrameLayout) || webView == null) {
            return;
        }

        this.activity = activity;
        this.window = activity.getWindow();
        this.root = (FrameLayout) rootView;
        this.webView = webView;
        this.toolbar = toolbar;
        this.bottomBar = bottomBar;
        this.aiButton = aiButton;
        this.systemUiVisibility = window.getDecorView().getSystemUiVisibility();

        if (toolbar != null) {
            toolbarVisibility = toolbar.getVisibility();
            if (toolbar.getParent() instanceof ViewGroup) {
                toolbarParent = (ViewGroup) toolbar.getParent();
                toolbarParentLayoutParams = toolbarParent.getLayoutParams();
                toolbarParentHeight = toolbarParentLayoutParams.height;
            }
        }
        if (activity instanceof AppCompatActivity) {
            actionBar = ((AppCompatActivity) activity).getSupportActionBar();
            actionBarWasShowing = actionBar != null && actionBar.isShowing();
        }
        if (bottomBar != null) {
            bottomBarVisibility = bottomBar.getVisibility();
        }
        if (aiButton != null) {
            aiButtonVisibility = aiButton.getVisibility();
        }
        webViewLayoutParams = webView.getLayoutParams();
        if (webViewLayoutParams instanceof ViewGroup.MarginLayoutParams) {
            final ViewGroup.MarginLayoutParams params =
                    (ViewGroup.MarginLayoutParams) webViewLayoutParams;
            webViewBottomMargin = params.bottomMargin;
            params.bottomMargin = 0;
            webView.setLayoutParams(params);
        }

        exitButton = createExitButton(activity);
        root.addView(exitButton, new FrameLayout.LayoutParams(
                dp(activity, 32), dp(activity, 32), Gravity.TOP | Gravity.RIGHT));
        final FrameLayout.LayoutParams exitParams =
                (FrameLayout.LayoutParams) exitButton.getLayoutParams();
        exitParams.setMargins(0, dp(activity, 12), dp(activity, 12), 0);
        exitButton.setLayoutParams(exitParams);
        exitButton.setOnClickListener(view -> exit());
        exitButton.bringToFront();

        if (bottomBar != null) {
            bottomBar.setVisibility(View.GONE);
        }
        if (aiButton != null) {
            aiButton.setVisibility(View.INVISIBLE);
        }
        if (toolbarParentLayoutParams != null) {
            toolbarParentLayoutParams.height = 0;
            toolbarParent.setLayoutParams(toolbarParentLayoutParams);
        }
        if (toolbar != null) {
            toolbar.setVisibility(View.GONE);
        }
        if (actionBar != null) {
            actionBar.hide();
        }

        WindowCompat.setDecorFitsSystemWindows(window, false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            final WindowInsetsControllerCompat controller =
                    WindowCompat.getInsetsController(window, window.getDecorView());
            controller.setSystemBarsBehavior(
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            controller.hide(WindowInsetsCompat.Type.systemBars());
        } else {
            window.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        invalidateMenu(activity);
    }

    private static TextView createExitButton(final Activity activity) {
        final TextView button = new TextView(activity);
        button.setText("✕");
        button.setTextColor(Color.WHITE);
        button.setTextSize(14);
        button.setGravity(Gravity.CENTER);
        button.setContentDescription("Exit Fullscreen");
        button.setFocusable(true);
        button.setClickable(true);
        button.setAlpha(0.35f);
        final GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.OVAL);
        background.setColor(Color.parseColor("#660D0D10"));
        button.setBackground(background);
        return button;
    }

    private static int dp(final Activity activity, final int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private void clearState() {
        activity = null;
        window = null;
        root = null;
        webView = null;
        bottomBar = null;
        aiButton = null;
        toolbar = null;
        toolbarParent = null;
        toolbarParentLayoutParams = null;
        actionBar = null;
        webViewLayoutParams = null;
    }

    private static void invalidateMenu(final Activity activity) {
        if (activity instanceof AppCompatActivity) {
            ((AppCompatActivity) activity).supportInvalidateOptionsMenu();
        } else if (activity != null) {
            activity.invalidateOptionsMenu();
        }
    }

}
