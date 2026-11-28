package com.jasper.hop;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.Locale;

/** Hop's own settings page: your icon, places, GO, map, updates, about. */
public class SettingsActivity extends BaseActivity {
    private static final int SET_HOME = 21, SET_WORK = 22;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setUp("Settings", true);
        build();
    }

    @Override protected void onResume() {
        super.onResume();
        build();
    }

    private void build() {
        content.removeAllViews();

        // ----- your icon -----
        content.addView(Ui.header(this, "Your icon"));
        LinearLayout you = group();
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(14), dp(14), dp(14), dp(6));
        top.addView(new Face(this, Emoji.code(this), 52, false), new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout tc = new LinearLayout(this);
        tc.setOrientation(LinearLayout.VERTICAL);
        tc.setPadding(dp(14), 0, 0, 0);
        tc.addView(Ui.text(this, Emoji.code(this).length() == 0 ? "Blue dot" : "Looking good", 17, Ui.TEXT, true));
        tc.addView(Ui.text(this, "Shows where you are on every map", 13, Ui.SUB, false));
        top.addView(tc, new LinearLayout.LayoutParams(0, -2, 1));
        you.addView(top);
        you.addView(emojiGrid());
        content.addView(you);

        // ----- places -----
        content.addView(Ui.header(this, "Your places"));
        LinearLayout places = group();
        add(places, row(R.drawable.ic_home, Ui.BLUE, "Home", placeText(MainActivity.HOME), null, new View.OnClickListener() {
            @Override public void onClick(View v) { pickPlace(SET_HOME, "Home"); }
        }));
        add(places, row(Store.secondIcon(this), 0xFF8E5BD9, Store.secondLabel(this), placeText(MainActivity.WORK), null, new View.OnClickListener() {
            @Override public void onClick(View v) { pickPlace(SET_WORK, Store.secondLabel(SettingsActivity.this)); }
        }));
        LinearLayout callIt = new LinearLayout(this);
        callIt.setOrientation(LinearLayout.VERTICAL);
        callIt.setPadding(dp(14), dp(10), dp(14), dp(12));
        callIt.addView(Ui.text(this, "Your second place is", 13, Ui.SUB, false));
        callIt.addView(labelChips());
        add(places, callIt);
        content.addView(places);

        // ----- trips -----
        content.addView(Ui.header(this, "Trips"));
        LinearLayout trips = group();
        final SharedPreferences hop = getSharedPreferences("hop", Context.MODE_PRIVATE);
        add(trips, toggleRow(R.drawable.ic_go, Ui.ACCENT, "Buzz before my stop", "In GO, about a minute before you get off",
                hop.getBoolean("goBuzz", true), new Toggle.Changed() {
                    @Override public void changed(boolean on) { hop.edit().putBoolean("goBuzz", on).apply(); }
                }));
        content.addView(trips);

        // ----- map -----
        content.addView(Ui.header(this, "Map"));
        LinearLayout mapG = group();
        final File tiles = new File(getCacheDir(), "map-tiles");
        add(mapG, row(R.drawable.ic_location, 0xFF5B6B7C, "Clear saved map", size(tiles) + " of map pictures saved for offline", null, new View.OnClickListener() {
            @Override public void onClick(View v) {
                File[] fs = tiles.listFiles();
                if (fs != null) for (File f : fs) f.delete();
                Toast.makeText(SettingsActivity.this, "Map cleared", Toast.LENGTH_SHORT).show();
                build();
            }
        }));
        content.addView(mapG);

        // ----- updates -----
        content.addView(Ui.header(this, "Updates"));
        LinearLayout up = group();
        final SharedPreferences upd = getSharedPreferences("updater", Context.MODE_PRIVATE);
        add(up, row(R.drawable.ic_refresh, 0xFF2F7D3A, "Check for updates", "You have Hop " + Updater.currentName(this), null, new View.OnClickListener() {
            @Override public void onClick(View v) { Updater.checkNow(SettingsActivity.this); }
        }));
        add(up, toggleRow(R.drawable.ic_clock, 0xFF5B6B7C, "Check automatically", "When Hop opens, every few hours",
                upd.getBoolean("auto", true), new Toggle.Changed() {
                    @Override public void changed(boolean on) { upd.edit().putBoolean("auto", on).apply(); }
                }));
        content.addView(up);

        // ----- about -----
        content.addView(Ui.header(this, "About"));
        LinearLayout ab = group();
        TextView t = Ui.text(this, "Hop " + Updater.currentName(this) + "\n\n"
                + "Live times, routes and line status from TfL open data. Map by Esri (Esri, HERE, Garmin, © OpenStreetMap contributors). "
                + "Place search by Photon (komoot). Postcodes from postcodes.io. Emoji by Twemoji (CC-BY 4.0).", 13, Ui.SUB, false);
        t.setLineSpacing(0, 1.15f);
        t.setPadding(dp(14), dp(12), dp(14), dp(14));
        ab.addView(t);
        content.addView(ab);
    }

    // ---------- your icon ----------

    private View emojiGrid() {
        final int cols = 7;
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(dp(8), dp(4), dp(8), dp(10));
        String mine = Emoji.code(this);
        int total = Emoji.CODES.length + 1;
        LinearLayout r = null;
        for (int i = 0; i < total; i++) {
            if (i % cols == 0) {
                r = new LinearLayout(this);
                grid.addView(r);
            }
            final String code = i == 0 ? "" : Emoji.CODES[i - 1];
            Face f = new Face(this, code, 28, code.equals(mine));
            f.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Emoji.set(SettingsActivity.this, code);
                    build();
                }
            });
            r.addView(f, new LinearLayout.LayoutParams(0, dp(42), 1));
        }
        int left = total % cols == 0 ? 0 : cols - total % cols;
        for (int i = 0; i < left; i++) r.addView(new View(this), new LinearLayout.LayoutParams(0, dp(42), 1));
        return grid;
    }

    /** One emoji (or the blue dot when code is ""), optionally ringed in green when it's yours. */
    static final class Face extends View {
        private final String code;
        private final boolean chosen, big;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final float d;
        private final int sizeDp;

        Face(Context c, String code, int sizeDp, boolean chosen) {
            super(c);
            this.code = code;
            this.chosen = chosen;
            this.sizeDp = sizeDp;
            this.big = sizeDp > 40;
            d = c.getResources().getDisplayMetrics().density;
            setClickable(!big);
        }

        @Override protected void onDraw(Canvas c) {
            float x = getWidth() / 2f, y = getHeight() / 2f;
            float r = Math.min(x, y) - d;
            if (big) {
                p.setColor(0xFFE8F0FB);
                c.drawCircle(x, y, r, p);
            } else if (chosen) {
                p.setColor(0xFFE3F2E5);
                c.drawCircle(x, y, r, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2 * d);
                p.setColor(Ui.ACCENT);
                c.drawCircle(x, y, r - d, p);
                p.setStyle(Paint.Style.FILL);
            } else if (isPressed()) {
                p.setColor(Ui.CARD_PRESSED);
                c.drawCircle(x, y, r, p);
            }
            float h = sizeDp * d / 2 * (big ? 0.62f : 0.78f);
            if (code.length() == 0) {
                p.setColor(0xFFD5DAE0);
                c.drawCircle(x, y, h * 0.8f + d, p);
                p.setColor(0xFFFFFFFF);
                c.drawCircle(x, y, h * 0.8f, p);
                p.setColor(0xFF2F80ED);
                c.drawCircle(x, y, h * 0.56f, p);
                return;
            }
            Bitmap b = Emoji.bitmap(getContext(), code);
            if (b != null) c.drawBitmap(b, null, new RectF(x - h, y - h, x + h, y + h), p);
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }
    }

    // ---------- places ----------

    private String placeText(String key) {
        for (Store.Place pl : Store.places(this)) {
            if (pl.name.equals(key)) return pl.address.length() > 0 ? pl.address : pl.value;
        }
        return "Not set yet. Tap to choose";
    }

    private void pickPlace(int request, String label) {
        Intent i = new Intent(this, SearchActivity.class);
        i.putExtra("isFrom", false);
        i.putExtra("text", "");
        i.putExtra("label", label);
        startActivityForResult(i, request);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) return;
        String name = data.getStringExtra("name"), value = data.getStringExtra("value");
        if (name == null || PlanActivity.MY_LOCATION.equals(name)) return;
        String key = request == SET_HOME ? MainActivity.HOME : MainActivity.WORK;
        Store.addPlace(this, key, value != null ? value : name, name);
        Toast.makeText(this, Store.display(this, key) + " saved", Toast.LENGTH_SHORT).show();
    }

    private View labelChips() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        String now = Store.secondLabel(this);
        boolean custom = true;
        for (String o : MainActivity.SECOND_OPTIONS) if (o.equals(now)) custom = false;
        String[] opts = new String[MainActivity.SECOND_OPTIONS.length + 1];
        System.arraycopy(MainActivity.SECOND_OPTIONS, 0, opts, 0, MainActivity.SECOND_OPTIONS.length);
        opts[opts.length - 1] = custom ? now : "Other…";
        LinearLayout r = null;
        for (int i = 0; i < opts.length; i++) {
            if (i % 3 == 0) {
                r = new LinearLayout(this);
                r.setPadding(0, dp(6), 0, 0);
                wrap.addView(r);
            }
            final String o = opts[i];
            final boolean isOther = i == opts.length - 1;
            boolean on = isOther ? custom : o.equals(now);
            TextView chip = Ui.text(this, o, 14, on ? 0xFFFFFFFF : Ui.TEXT, true);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            chip.setBackground(on ? Ui.pressable(this, Ui.ACCENT, Ui.ACCENT_PRESSED, 17) : Ui.pressable(this, Ui.BG, Ui.CARD_PRESSED, 17));
            chip.setClickable(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (isOther) {
                        MainActivity.chooseSecondPlace(SettingsActivity.this, new Runnable() {
                            @Override public void run() { build(); }
                        });
                    } else {
                        Store.setSecondLabel(SettingsActivity.this, o);
                        build();
                    }
                }
            });
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, dp(34), 1);
            cl.rightMargin = i % 3 == 2 ? 0 : dp(6);
            r.addView(chip, cl);
        }
        return wrap;
    }

    // ---------- rows ----------

    private LinearLayout group() {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setBackground(Ui.round(this, Ui.CARD, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(4);
        g.setLayoutParams(lp);
        return g;
    }

    private void add(LinearLayout group, View row) {
        if (group.getChildCount() > 0) {
            View d = new View(this);
            d.setBackgroundColor(Ui.DIVIDER);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, 1);
            dl.leftMargin = dp(60);
            group.addView(d, dl);
        }
        group.addView(row);
    }

    private LinearLayout row(int icon, int color, String title, String sub, View right, View.OnClickListener click) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(14), dp(11), dp(10), dp(11));
        r.setMinimumHeight(dp(58));
        FrameLayout tile = new FrameLayout(this);
        tile.setBackground(Ui.round(this, color, 9));
        tile.addView(Ui.icon(this, icon, 0xFFFFFFFF, 19), new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER));
        r.addView(tile, new LinearLayout.LayoutParams(dp(32), dp(32)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), 0, dp(8), 0);
        col.addView(Ui.text(this, title, 16, Ui.TEXT, true));
        if (sub != null) {
            TextView s = Ui.text(this, sub, 13, Ui.SUB, false);
            s.setMaxLines(2);
            s.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(s);
        }
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        if (right != null) r.addView(right);
        else if (click != null) r.addView(Ui.icon(this, R.drawable.ic_chev_right, 0xFFB0B5BC, 22));
        if (click != null) {
            r.setBackground(Ui.pressable(this, 0x00000000, Ui.CARD_PRESSED, 14));
            r.setOnClickListener(click);
        }
        return r;
    }

    private View toggleRow(int icon, int color, String title, String sub, boolean on, Toggle.Changed changed) {
        final Toggle t = new Toggle(this, on, changed);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(dp(46), dp(28));
        t.setLayoutParams(tl);
        return row(icon, color, title, sub, t, new View.OnClickListener() {
            @Override public void onClick(View v) { t.flip(); }
        });
    }

    /** A rounded on/off switch in Hop's green. */
    static final class Toggle extends View {
        interface Changed { void changed(boolean on); }
        private boolean on;
        private final Changed listener;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;

        Toggle(Context c, boolean on, Changed l) {
            super(c);
            this.on = on;
            listener = l;
            d = c.getResources().getDisplayMetrics().density;
            setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { flip(); }
            });
        }

        void flip() {
            on = !on;
            invalidate();
            if (listener != null) listener.changed(on);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = h / 2;
            p.setColor(on ? Ui.ACCENT : 0xFFC9CED4);
            c.drawRoundRect(new RectF(0, 0, w, h), r, r, p);
            p.setColor(0xFFFFFFFF);
            c.drawCircle(on ? w - r : r, r, r - 3 * d, p);
        }
    }

    private static String size(File dir) {
        long t = 0;
        File[] fs = dir.listFiles();
        if (fs != null) for (File f : fs) t += f.length();
        return t >= 1048576 ? String.format(Locale.UK, "%.1f MB", t / 1048576.0) : (t / 1024) + " KB";
    }

    private int dp(float v) { return Ui.dp(this, v); }
}
