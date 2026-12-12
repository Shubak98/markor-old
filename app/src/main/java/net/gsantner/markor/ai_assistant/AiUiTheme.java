package net.gsantner.markor.ai_assistant;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.WeakHashMap;

public final class AiUiTheme {
    public static final int SURFACE = Color.rgb(13, 13, 16);
    public static final int SURFACE_BORDER = Color.rgb(46, 22, 27);
    public static final int INPUT = Color.rgb(22, 22, 27);
    public static final int INPUT_BORDER = Color.rgb(42, 42, 50);
    public static final int ACCENT = Color.rgb(229, 57, 53);
    public static final int ACCENT_PRESSED = Color.rgb(183, 28, 28);
    public static final int SECONDARY = Color.rgb(27, 27, 34);
    public static final int SECONDARY_BORDER = Color.rgb(58, 32, 38);
    public static final int PRIMARY_TEXT = Color.rgb(244, 244, 246);
    public static final int SECONDARY_TEXT = Color.rgb(154, 154, 166);
    public static final int DIVIDER = Color.rgb(36, 36, 44);
    public static final int ADDED_BACKGROUND = Color.rgb(16, 42, 30);
    public static final int ADDED_TEXT = Color.rgb(110, 231, 183);
    public static final int REMOVED_BACKGROUND = Color.rgb(50, 18, 24);
    public static final int REMOVED_TEXT = Color.rgb(255, 138, 138);
    public static final int UNCHANGED_BACKGROUND = Color.rgb(20, 20, 25);
    public static final int UNCHANGED_TEXT = Color.rgb(194, 194, 204);

    public enum ButtonKind {
        PRIMARY,
        SECONDARY,
        MIC
    }

    public interface TeacherStyleListener {
        void onSelected(AiVoiceTeacherHelper.TeacherStyle style);
    }

    public interface DialogLifecycleHandler {
        void onCreate(Dialog dialog, String label);

        void onMinimize(Dialog dialog, String label);

        void onDismiss(Dialog dialog);

        void onSwitchToTools(Dialog dialog, String label);
    }

    public static final class MinimizableDialog extends Dialog {
        private Runnable onMinimize = () -> { };
        private Runnable onResume;
        private Runnable onHide;
        private boolean minimized;
        private boolean dismissed;

        public MinimizableDialog(final Context context) {
            super(context);
            setCancelable(true);
            setCanceledOnTouchOutside(true);
        }

        public void setOnMinimize(final Runnable onMinimize) {
            this.onMinimize = onMinimize == null ? () -> { } : onMinimize;
        }

        public void setOnResume(final Runnable onResume) {
            this.onResume = onResume;
        }

        public void setOnHide(final Runnable onHide) {
            this.onHide = onHide;
        }

        public boolean isMinimized() {
            return minimized;
        }

        public void markMinimized() {
            minimized = true;
        }

        public boolean isDismissed() {
            return dismissed;
        }

        @Override
        public void cancel() {
            onMinimize.run();
        }

        @Override
        public void onBackPressed() {
            onMinimize.run();
        }

        @Override
        public void show() {
            final boolean wasMinimized = minimized;
            minimized = false;
            super.show();
            if (wasMinimized && onResume != null) {
                final Runnable resumeCallback = onResume;
                onResume = null;
                resumeCallback.run();
            }
        }

        @Override
        public void hide() {
            if (onHide != null) {
                onHide.run();
            }
            super.hide();
        }

        @Override
        public void dismiss() {
            dismissed = true;
            minimized = false;
            super.dismiss();
        }

        public void forceDismiss() {
            dismiss();
        }
    }

    private static DialogLifecycleHandler dialogLifecycleHandler;
    private static final WeakHashMap<Dialog, DialogLifecycleHandler> dialogLifecycleHandlers =
            new WeakHashMap<>();

    private AiUiTheme() {
    }

    public static void setDialogLifecycleHandler(final DialogLifecycleHandler handler) {
        dialogLifecycleHandler = handler;
    }

    public static void clearDialogLifecycleHandler(final DialogLifecycleHandler handler) {
        if (dialogLifecycleHandler == handler) {
            dialogLifecycleHandler = null;
        }
    }

    public static void setOnDismissListener(final Dialog dialog,
            final DialogInterface.OnDismissListener listener) {
        final DialogLifecycleHandler handler = lifecycleHandlerFor(dialog);
        dialog.setOnDismissListener(dismissed -> {
            if (handler != null) {
                handler.onDismiss(dialog);
            }
            dialogLifecycleHandlers.remove(dialog);
            if (listener != null) {
                listener.onDismiss(dismissed);
            }
        });
    }

    public static void registerDialog(final Dialog dialog, final String label) {
        final DialogLifecycleHandler handler = lifecycleHandlerFor(dialog);
        if (handler != null) {
            handler.onCreate(dialog, label);
        }
    }

    public static TextView toolsAction(final Context context, final Dialog dialog,
            final String label) {
        final TextView action = headerPill(context, "⇄ Tools");
        action.setContentDescription("Switch tools from " + label);
        bindToolsAction(action, dialog);
        return action;
    }

    public static void bindToolsAction(final View action, final Dialog dialog) {
        action.setTag(dialog);
        action.setOnClickListener(view -> {
            final Object target = view.getTag();
            final Dialog targetDialog = target instanceof Dialog ? (Dialog) target : null;
            final DialogLifecycleHandler handler = lifecycleHandlerFor(targetDialog);
            if (handler != null) {
                handler.onSwitchToTools(targetDialog, String.valueOf(view.getContentDescription())
                        .replace("Switch tools from ", ""));
            }
        });
    }

    public static void minimizeDialog(final Context context, final Dialog dialog,
            final String label) {
        if (dialog == null) {
            return;
        }
        if (dialog instanceof MinimizableDialog) {
            ((MinimizableDialog) dialog).markMinimized();
        }
        final DialogLifecycleHandler handler = lifecycleHandlerFor(dialog);
        if (handler != null) {
            handler.onMinimize(dialog, label);
        } else {
            dialog.hide();
            Toast.makeText(context, "Minimized — tap AI button to resume",
                    Toast.LENGTH_SHORT).show();
        }
    }

    public static TextView minimizeAction(final Context context, final Dialog dialog,
            final String label) {
        final TextView action = windowAction(context, "—", "Minimize " + label, ACCENT);
        action.setOnClickListener(view -> minimizeDialog(context, dialog, label));
        return action;
    }

    public static void runWhenResumed(final MinimizableDialog dialog, final Runnable action) {
        if (dialog.isDismissed()) {
            return;
        }
        if (dialog.isMinimized()) {
            dialog.setOnResume(action);
        } else if (dialog.isShowing()) {
            action.run();
        }
    }

    private static DialogLifecycleHandler lifecycleHandlerFor(final Dialog dialog) {
        DialogLifecycleHandler handler = dialogLifecycleHandlers.get(dialog);
        if (handler == null) {
            handler = dialogLifecycleHandler;
            if (handler != null) {
                dialogLifecycleHandlers.put(dialog, handler);
            }
        }
        return handler;
    }

    public static Dialog showDialog(final Context context, final String title, final View body,
            final View footer, final View headerAction) {
        return showDialog(context, (CharSequence) title, body, footer, headerAction);
    }

    public static Dialog showDialog(final Context context, final CharSequence title, final View body,
            final View footer, final View headerAction) {
        final String dialogTitle = lifecycleLabel(title);
        final MinimizableDialog dialog = new MinimizableDialog(context);
        dialog.setOnMinimize(() -> minimizeDialog(context, dialog, dialogTitle));
        setOnDismissListener(dialog, null);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        final LinearLayout shell = new LinearLayout(context);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackground(rounded(SURFACE, dp(context, 20), SURFACE_BORDER, dp(context, 1)));
        shell.setClipToOutline(true);
        shell.addView(createHeader(context, title, headerAction, dialog),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));

        final ScrollView bodyScroll = new ScrollView(context);
        bodyScroll.setFillViewport(false);
        bodyScroll.setClipToPadding(false);
        bodyScroll.setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 8));
        bodyScroll.addView(body, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        shell.addView(bodyScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        final LinearLayout stickyFooter = new LinearLayout(context);
        stickyFooter.setOrientation(LinearLayout.VERTICAL);
        stickyFooter.addView(divider(context), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1)));
        final LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        footerParams.setMargins(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 12));
        stickyFooter.addView(footer, footerParams);
        shell.addView(stickyFooter, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        dialog.setContentView(shell);
        final Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.64f);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        registerDialog(dialog, dialogTitle);
        dialog.show();
        if (window != null) {
            final DisplayMetrics metrics = context.getResources().getDisplayMetrics();
            window.setLayout((int) (metrics.widthPixels * 0.92f), (int) (metrics.heightPixels * 0.84f));
            window.setGravity(Gravity.CENTER);
        }
        return dialog;
    }

    public static MinimizableDialog showCompactDialog(final Context context, final String title,
            final View body, final View footer) {
        final MinimizableDialog dialog = new MinimizableDialog(context);
        dialog.setOnMinimize(() -> minimizeDialog(context, dialog, title));
        setOnDismissListener(dialog, null);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        final LinearLayout shell = new LinearLayout(context);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackground(rounded(SURFACE, dp(context, 20), SURFACE_BORDER, dp(context, 1)));
        shell.setClipToOutline(true);
        shell.addView(createHeader(context, title, null, dialog),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        body.setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12));
        shell.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        shell.addView(divider(context), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1)));
        final LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        footerParams.setMargins(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 12));
        shell.addView(footer, footerParams);

        dialog.setContentView(shell);
        final Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.64f);
        }
        registerDialog(dialog, title);
        dialog.show();
        if (window != null) {
            final DisplayMetrics metrics = context.getResources().getDisplayMetrics();
            window.setLayout((int) (metrics.widthPixels * 0.92f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.CENTER);
        }
        return dialog;
    }

    public static GradientDrawable cardBackground(final Context context) {
        return rounded(SURFACE, dp(context, 20), SURFACE_BORDER, dp(context, 1));
    }

    public static GradientDrawable inputBackground(final Context context) {
        return rounded(INPUT, dp(context, 14), INPUT_BORDER, dp(context, 1));
    }

    public static GradientDrawable rounded(final int color, final int radius, final int borderColor,
            final int borderWidth) {
        final GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        if (borderWidth > 0) {
            drawable.setStroke(borderWidth, borderColor);
        }
        return drawable;
    }

    public static Button button(final Context context, final String label, final ButtonKind kind) {
        final Button button = new Button(context);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        button.setMinHeight(dp(context, 44));
        button.setMinWidth(dp(context, 72));
        button.setPadding(dp(context, 14), dp(context, 8), dp(context, 14), dp(context, 8));
        styleButton(button, kind);
        return button;
    }

    public static void styleButton(final Button button, final ButtonKind kind) {
        final Context context = button.getContext();
        button.setSingleLine(true);
        button.setMaxLines(1);
        final int fill;
        final int border;
        final int text;
        final int ripple;
        if (kind == ButtonKind.PRIMARY) {
            fill = ACCENT;
            border = ACCENT;
            text = Color.WHITE;
            ripple = ACCENT_PRESSED;
        } else if (kind == ButtonKind.MIC) {
            fill = Color.rgb(36, 19, 23);
            border = ACCENT;
            text = ACCENT;
            ripple = Color.rgb(75, 20, 27);
        } else {
            fill = SECONDARY;
            border = SECONDARY_BORDER;
            text = Color.rgb(242, 242, 245);
            ripple = Color.rgb(55, 33, 39);
        }
        final GradientDrawable shape = rounded(fill, dp(context, 22), border, dp(context, 1));
        button.setTextColor(text);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), shape, null));
    }

    public static HorizontalScrollView teacherStyleSelector(final Context context,
            final AiVoiceTeacherHelper.TeacherStyle selectedStyle,
            final TeacherStyleListener listener) {
        final HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        final LinearLayout row = actionRow(context);
        final TextView[] chips = new TextView[AiVoiceTeacherHelper.TeacherStyle.values().length];
        final AiVoiceTeacherHelper.TeacherStyle[] styles =
                AiVoiceTeacherHelper.TeacherStyle.values();
        for (int index = 0; index < styles.length; index++) {
            final AiVoiceTeacherHelper.TeacherStyle style = styles[index];
            final TextView chip = label(context, style.getLabel(), 12);
            chips[index] = chip;
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setMaxLines(1);
            chip.setFocusable(true);
            chip.setClickable(true);
            styleChip(chip, style == selectedStyle);
            chip.setPadding(dp(context, 9), dp(context, 6), dp(context, 9), dp(context, 6));
            final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.setMargins(0, 0, dp(context, 6), 0);
            row.addView(chip, params);
            chip.setOnClickListener(view -> {
                for (int chipIndex = 0; chipIndex < chips.length; chipIndex++) {
                    styleChip(chips[chipIndex], styles[chipIndex] == style);
                    chips[chipIndex].setPadding(dp(context, 9), dp(context, 6),
                            dp(context, 9), dp(context, 6));
                }
                if (listener != null) {
                    listener.onSelected(style);
                }
            });
        }
        scroll.addView(row, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    public static void styleChip(final TextView chip, final boolean selected) {
        final Context context = chip.getContext();
        chip.setTextColor(selected ? Color.WHITE : Color.rgb(184, 184, 194));
        chip.setTypeface(android.graphics.Typeface.DEFAULT,
                selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        chip.setBackground(new RippleDrawable(
                ColorStateList.valueOf(selected ? ACCENT_PRESSED : Color.rgb(48, 48, 58)),
                rounded(selected ? ACCENT : Color.rgb(26, 26, 33), dp(context, 24),
                        selected ? ACCENT : Color.rgb(48, 48, 58), dp(context, 1)),
                null));
        chip.setPadding(dp(context, 13), dp(context, 7), dp(context, 13), dp(context, 7));
    }

    public static LinearLayout actionRow(final Context context) {
        final LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    public static TextView headerAction(final Context context, final String label) {
        final TextView action = new TextView(context);
        action.setText(label);
        action.setTextColor(SECONDARY_TEXT);
        action.setTextSize(20);
        action.setGravity(Gravity.CENTER);
        action.setPadding(dp(context, 12), dp(context, 4), dp(context, 4), dp(context, 4));
        action.setClickable(true);
        action.setFocusable(true);
        action.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Color.rgb(55, 33, 39)),
                rounded(SECONDARY, dp(context, 16), SECONDARY_BORDER, dp(context, 1)), null));
        return action;
    }

    public static TextView headerPill(final Context context, final String label) {
        final TextView action = windowAction(context, label, label, ACCENT);
        action.setTextSize(12);
        action.setPadding(dp(context, 10), 0, dp(context, 10), 0);
        return action;
    }

    public static TextView label(final Context context, final String text, final int size) {
        final TextView label = new TextView(context);
        label.setText(text);
        label.setTextColor(PRIMARY_TEXT);
        label.setTextSize(size);
        return label;
    }

    public static View divider(final Context context) {
        final View divider = new View(context);
        divider.setBackgroundColor(DIVIDER);
        return divider;
    }

    public static LinearLayout.LayoutParams weightedButtonParams(final Context context) {
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        params.setMargins(dp(context, 4), 0, dp(context, 4), 0);
        return params;
    }

    public static int dp(final Context context, final int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    private static LinearLayout createHeader(final Context context, final CharSequence title,
            final View headerAction, final Dialog dialog) {
        final String dialogTitle = lifecycleLabel(title);
        final LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(context, 20), dp(context, 13), dp(context, 16), dp(context, 12));
        final View accent = new View(context);
        accent.setBackground(rounded(ACCENT, dp(context, 4), ACCENT, 0));
        row.addView(accent, new LinearLayout.LayoutParams(dp(context, 8), dp(context, 8)));
        final TextView titleView = label(context, dialogTitle, 19);
        titleView.setText(title);
        titleView.setTextColor(Color.WHITE);
        titleView.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        final LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        titleParams.setMargins(dp(context, 10), 0, dp(context, 8), 0);
        row.addView(titleView, titleParams);
        if (dialog != null) {
            if (isSessionToolLabel(dialogTitle) && !"AI Assistant".equals(dialogTitle)) {
                addHeaderAction(context, row, toolsAction(context, dialog, dialogTitle));
            }
            addHeaderAction(context, row, minimizeAction(context, dialog, dialogTitle));
        }
        header.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (headerAction != null) {
            final HorizontalScrollView actionScroll = new HorizontalScrollView(context);
            actionScroll.setHorizontalScrollBarEnabled(false);
            actionScroll.setPadding(dp(context, 16), 0, dp(context, 12), dp(context, 8));
            actionScroll.addView(headerAction, new HorizontalScrollView.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            header.addView(actionScroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        header.addView(divider(context), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1)));
        return header;
    }

    private static boolean isSessionToolLabel(final String label) {
        return "AI Assistant".equals(label) || "AI Voice Teacher".equals(label)
                || "Mnemonics".equals(label) || "Tutor Chat".equals(label)
                || "Mnemonic Preview".equals(label) || "Mnemonic Generator".equals(label)
                || "MCQ Quiz".equals(label) || "Anki CSV Preview".equals(label)
                || "Diff Preview".equals(label) || "AI Answer".equals(label)
                || "GitHub Notes Sync".equals(label) || "All Diffs".equals(label)
                || "AI Tasks".equals(label);
    }

    private static String lifecycleLabel(final CharSequence title) {
        final String label = title == null ? "" : title.toString();
        return label.startsWith("AI Assistant   HTML") ? "AI Assistant" : label;
    }

    private static TextView windowAction(final Context context, final String text,
            final String contentDescription, final int borderColor) {
        final TextView action = label(context, text, 16);
        action.setTextColor(PRIMARY_TEXT);
        action.setGravity(Gravity.CENTER);
        action.setSingleLine(true);
        action.setMaxLines(1);
        action.setContentDescription(contentDescription);
        action.setFocusable(true);
        action.setClickable(true);
        action.setMinWidth(dp(context, 36));
        action.setMinHeight(dp(context, 36));
        action.setPadding(dp(context, 9), 0, dp(context, 9), 0);
        action.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Color.rgb(55, 33, 39)),
                rounded(SECONDARY, dp(context, 18), borderColor, dp(context, 1)), null));
        return action;
    }

    private static void addHeaderAction(final Context context, final LinearLayout row,
            final View action) {
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(context, 36));
        params.setMargins(dp(context, 5), 0, 0, 0);
        row.addView(action, params);
    }
}
