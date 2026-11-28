package com.jasper.hop;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Views built in code: dark, high-contrast, big touch targets for a 3.5" screen. */
final class Ui {
    // light theme with green headers
    static final int BG = 0xFFEEF0F2;
    static final int CARD = 0xFFFFFFFF;
    static final int CARD_PRESSED = 0xFFE3E6EA;
    static final int FIELD = 0xFFFFFFFF;
    static final int TEXT = 0xFF1D2025;
    static final int SUB = 0xFF6B7078;
    static final int DIVIDER = 0xFFE1E4E8;
    static final int ACCENT = 0xFF3FA34D;          // header green
    static final int ACCENT_PRESSED = 0xFF358A41;
    static final int ACCENT_DARK = 0xFF2F7D3A;     // tiles on the green panel
    static final int ACCENT_DARK_PRESSED = 0xFF276A31;
    static final int AMBER = 0xFFB86E00;           // readable on white
    static final int AMBER_ICON = 0xFFF2A516;
    static final int RED = 0xFFD32F2F;
    static final int BLUE = 0xFF3D6FA6;

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable round(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    static Drawable pressable(Context c, int normal, int pressed, float radiusDp) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, round(c, pressed, radiusDp));
        s.addState(new int[]{}, round(c, normal, radiusDp));
        return s;
    }

    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static ImageView icon(Context c, int res, int color, int sizeDp) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return v;
    }

    /** A tappable card row container. */
    static LinearLayout card(Context c, boolean vertical) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        l.setBackground(pressable(c, CARD, CARD_PRESSED, 10));
        int p = dp(c, 12);
        l.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(c, 8);
        l.setLayoutParams(lp);
        if (!vertical) l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static TextView button(Context c, String label, boolean primary) {
        TextView b = text(c, label, 17, primary ? Color.WHITE : TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(primary ? pressable(c, ACCENT, ACCENT_PRESSED, 10) : pressable(c, CARD, CARD_PRESSED, 10));
        b.setMinHeight(dp(c, 48));
        int p = dp(c, 12);
        b.setPadding(p, 0, p, 0);
        b.setClickable(true);
        return b;
    }

    /** Button that sits on the green header. */
    static TextView headerButton(Context c, String label, boolean solid) {
        TextView b = text(c, label, 16, solid ? ACCENT_DARK : 0xFFFFFFFF, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(solid ? pressable(c, 0xFFFFFFFF, 0xFFE8F3EA, 10) : pressable(c, ACCENT_DARK, ACCENT_DARK_PRESSED, 10));
        b.setMinHeight(dp(c, 44));
        int p = dp(c, 12);
        b.setPadding(p, 0, p, 0);
        b.setClickable(true);
        return b;
    }

    static TextView header(Context c, String s) {
        TextView t = text(c, s.toUpperCase(), 12, SUB, true);
        t.setPadding(dp(c, 4), dp(c, 14), 0, dp(c, 6));
        return t;
    }

    /** Coloured pill with an optional mode icon, e.g. [bus 134] or [Northern]. */
    static View chip(Context c, String label, int bg, int iconRes) {
        int fg = onColor(bg);
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable g = round(c, bg, 5);
        l.setBackground(g);
        l.setPadding(dp(c, 5), dp(c, 2), dp(c, 6), dp(c, 2));
        if (iconRes != 0) {
            ImageView i = icon(c, iconRes, fg, 14);
            l.addView(i);
        }
        if (label != null && label.length() > 0) {
            TextView t = text(c, label, 13, fg, true);
            t.setPadding(iconRes != 0 ? dp(c, 3) : dp(c, 1), 0, 0, 0);
            t.setSingleLine(true);
            l.addView(t);
        }
        return l;
    }

    static int modeIcon(String mode) {
        if (mode == null) return 0;
        if (mode.equals("walking")) return R.drawable.ic_walk;
        if (mode.equals("bus") || mode.equals("coach")) return R.drawable.ic_bus;
        if (mode.equals("cycle")) return 0;
        return R.drawable.ic_train;
    }

    /** Full-colour mode picture (show untinted). */
    static int modeTile(String mode) {
        if (mode == null) return R.drawable.ic_m_rail;
        if (mode.equals("tube")) return R.drawable.ic_m_tube;
        if (mode.equals("dlr")) return R.drawable.ic_m_dlr;
        if (mode.equals("tram")) return R.drawable.ic_m_tram;
        if (mode.equals("bus") || mode.equals("coach")) return R.drawable.ic_m_bus;
        if (mode.equals("walking")) return R.drawable.ic_m_walk;
        if (mode.equals("cycle")) return R.drawable.ic_m_cycle;
        return R.drawable.ic_m_rail;
    }

    static int lineColor(String lineId, String mode) {
        String id = lineId == null ? "" : lineId;
        switch (id) {
            case "bakerloo": return 0xFFB36305;
            case "central": return 0xFFE32017;
            case "circle": return 0xFFFFD300;
            case "district": return 0xFF00782A;
            case "hammersmith-city": return 0xFFF3A9BB;
            case "jubilee": return 0xFFA0A5A9;
            case "metropolitan": return 0xFF9B0056;
            case "northern": return 0xFF000000;
            case "piccadilly": return 0xFF003688;
            case "victoria": return 0xFF0098D4;
            case "waterloo-city": return 0xFF95CDBA;
            case "elizabeth": return 0xFF6950A1;
            case "dlr": return 0xFF00A4A7;
            case "tram": return 0xFF84B817;
            case "liberty": return 0xFF61686B;
            case "lioness": return 0xFFFAA61A;
            case "mildmay": return 0xFF0077AD;
            case "suffragette": return 0xFF18A95D;
            case "weaver": return 0xFF9B0058;
            case "windrush": return 0xFFEF4D5E;
            default: break;
        }
        String m = mode == null ? "" : mode;
        switch (m) {
            case "bus": case "coach": return 0xFFDC241F;
            case "tube": return 0xFF003688;
            case "overground": return 0xFFEE7C0E;
            case "elizabeth-line": return 0xFF6950A1;
            case "dlr": return 0xFF00A4A7;
            case "tram": return 0xFF84B817;
            case "national-rail": return 0xFF4A4D55;
            case "cable-car": return 0xFFE21836;
            case "river-bus": return 0xFF0099CC;
            case "walking": return 0xFF8A9099;
            default: return 0xFF4A4D55;
        }
    }

    static int onColor(int bg) {
        double lum = (0.299 * Color.red(bg) + 0.587 * Color.green(bg) + 0.114 * Color.blue(bg)) / 255;
        return lum > 0.62 ? 0xFF111214 : Color.WHITE;
    }

    static String mins(int seconds) {
        int m = seconds / 60;
        return m <= 0 ? "Due" : m + " min";
    }

    static String money(int pence) {
        return String.format(java.util.Locale.UK, "£%d.%02d", pence / 100, pence % 100);
    }

    private Ui() {}
}
