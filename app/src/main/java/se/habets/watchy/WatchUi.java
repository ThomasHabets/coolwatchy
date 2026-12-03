package se.habets.watchy;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.*;

final class WatchUi {
    static final int INK = Color.rgb(16, 40, 32);
    static final int MUTED = Color.rgb(71, 88, 77);
    static final int MINT = Color.rgb(197, 237, 175);
    private static final int PAPER = Color.rgb(239, 243, 234);
    private static final int CARD = Color.rgb(253, 254, 250);
    private final Activity activity;

    WatchUi(Activity activity) { this.activity = activity; }

    int dp(int value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }

    LinearLayout column() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    LinearLayout page() {
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(PAPER);
        LinearLayout content = column();
        scroll.addView(content);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            content.setPadding(dp(20) + insets.getSystemWindowInsetLeft(),
                dp(12) + insets.getSystemWindowInsetTop(),
                dp(20) + insets.getSystemWindowInsetRight(),
                dp(24) + insets.getSystemWindowInsetBottom());
            return insets;
        });
        activity.setContentView(scroll);
        return content;
    }

    GradientDrawable shape(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    LinearLayout card(LinearLayout parent) {
        LinearLayout card = column();
        card.setBackground(shape(CARD, 20));
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        add(parent, card, 14);
        return card;
    }

    void add(LinearLayout parent, android.view.View view, int marginTop) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(marginTop);
        parent.addView(view, params);
    }

    TextView text(CharSequence value, int size, int color) {
        TextView text = new TextView(activity);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        return text;
    }

    TextView heading(CharSequence value, int size, int color) {
        TextView text = text(value, size, color);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return text;
    }

    void header(LinearLayout parent, String title, String detail) {
        LinearLayout panel = new LinearLayout(activity);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setBackground(shape(INK, 22));
        panel.setPadding(dp(14), dp(16), dp(14), dp(16));
        ImageView icon = new ImageView(activity);
        icon.setImageResource(R.drawable.watchy_logo);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        panel.addView(icon, new LinearLayout.LayoutParams(dp(60), dp(60)));
        LinearLayout message = column();
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.leftMargin = dp(10);
        panel.addView(message, params);
        message.addView(heading(title, 23, Color.WHITE));
        if (!detail.isEmpty()) add(message, text(detail, 13, MINT), 3);
        add(parent, panel, 0);
    }

    Button button(LinearLayout parent, String title, boolean primary) {
        Button button = new Button(activity);
        button.setText(title);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTextColor(new ColorStateList(
            new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}},
            new int[]{MUTED, INK}));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x230f2a18),
            shape(primary ? MINT : PAPER, 12), null));
        button.setMinHeight(dp(48));
        add(parent, button, 8);
        return button;
    }
}
