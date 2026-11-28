package com.jasper.hop;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentUris;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * "Where to?" screen. Empty box: Recent / Saved / Calendar tabs with your places.
 * Typing: live suggestions (stations, postcodes, places). Returns name + value.
 */
public class SearchActivity extends Activity {
    static final int REQUEST_FROM = 1, REQUEST_TO = 2;
    private static final int PANEL = 0xFF41709A;
    private static final int PANEL_DARK = 0xFF365F84;
    private static final int TAB = 0xFF3A6690;
    private static final int TAB_ON = 0xFF2A4A68;

    private EditText field;
    private TextView label;
    private ImageView clear, swap;
    private LinearLayout list, tabsRow;
    private final List<View> tabViews = new ArrayList<>();
    private boolean isFrom;
    private int tab = 1;                 // 0 recent, 1 saved, 2 calendar
    private String savingAs;             // naming a place: the next pick becomes its address
    private final Handler main = new Handler(Looper.getMainLooper());
    private int generation;
    private List<Suggest.Item> stations, places, postcodes;
    private String searching;
    private boolean touching, renderPending;
    private List<String[]> events;       // calendar rows: title, when, location

    static void open(Activity from, boolean isFrom, String current) {
        Intent i = new Intent(from, SearchActivity.class);
        i.putExtra("isFrom", isFrom);
        i.putExtra("text", current);
        from.startActivityForResult(i, isFrom ? REQUEST_FROM : REQUEST_TO);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        isFrom = getIntent().getBooleanExtra("isFrom", false);
        if (Store.places(this).isEmpty() && !Store.recents(this).isEmpty()) tab = 0;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(PANEL);
        root.addView(header(), new LinearLayout.LayoutParams(-1, Ui.dp(this, 124)));

        tabsRow = new LinearLayout(this);
        tabsRow.setPadding(Ui.dp(this, 7), Ui.dp(this, 2), Ui.dp(this, 7), Ui.dp(this, 4));
        int[] icons = {R.drawable.ic_clock, R.drawable.ic_star_on, R.drawable.ic_calendar};
        for (int i = 0; i < 3; i++) {
            final int which = i;
            FrameLayout t = new FrameLayout(this);
            ImageView iv = Ui.icon(this, icons[i], 0xFFFFFFFF, 24);
            t.addView(iv, new FrameLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24), Gravity.CENTER));
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { tab = which; render(); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1);
            lp.leftMargin = lp.rightMargin = Ui.dp(this, 3);
            tabsRow.addView(t, lp);
            tabViews.add(t);
        }
        root.addView(tabsRow);

        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), Ui.dp(this, 16));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        String start = getIntent().getStringExtra("text");
        boolean typed = start != null && start.length() > 0 && !start.equals(PlanActivity.MY_LOCATION);
        if (typed) {
            field.setText(start);
            field.setSelection(start.length());
        }
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { schedule(); }
        });
        field.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int id, KeyEvent e) {
                String t = field.getText().toString().trim();
                if (t.length() > 0) choose(t, null, null);   // let the planner work it out
                return true;
            }
        });
        if (typed) {
            field.requestFocus();
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        schedule();
    }

    // ---------- header: map, back, search card ----------

    private View header() {
        FrameLayout h = new FrameLayout(this);
        MapView map = new MapView(this);
        double[] near = lastPosition();
        map.setCentre(near[0], near[1], getSharedPreferences("hop", MODE_PRIVATE).contains("lastPos"));
        loadMapStops(map, near);
        h.addView(map, new FrameLayout.LayoutParams(-1, Ui.dp(this, 96)));

        View sheet = new View(this);
        float r = Ui.dp(this, 16);
        GradientDrawable sg = new GradientDrawable();
        sg.setColor(PANEL);
        sg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sheet.setBackground(sg);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-1, -1);
        sl.topMargin = Ui.dp(this, 84);
        h.addView(sheet, sl);

        ImageView back = Ui.icon(this, R.drawable.ic_back, 0xFF33373D, 42);
        int p = Ui.dp(this, 10);
        back.setPadding(p, p, p, p);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xF7FFFFFF);
        bg.setStroke(Math.max(1, Ui.dp(this, 1)), 0xFFD0D3D8);
        back.setBackground(bg);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onBackPressed(); }
        });
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42));
        bl.leftMargin = bl.topMargin = Ui.dp(this, 10);
        h.addView(back, bl);

        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable cg = Ui.round(this, 0xFFFFFFFF, 10);
        cg.setStroke(Math.max(1, Ui.dp(this, 1)), 0xFFDDE1E6);
        card.setBackground(cg);
        card.setPadding(Ui.dp(this, 12), 0, 0, 0);
        card.addView(Ui.icon(this, R.drawable.ic_search, PANEL, 22));
        label = Ui.text(this, "", 17, PANEL, true);
        label.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 6), 0);
        label.setSingleLine(true);
        card.addView(label);

        field = new EditText(this);
        field.setBackground(null);
        field.setTextColor(Ui.TEXT);
        field.setHintTextColor(0xFFB4B9C0);
        field.setTextSize(16);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        field.setImeOptions(EditorInfo.IME_ACTION_GO);
        field.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        card.addView(field, new LinearLayout.LayoutParams(0, -2, 1));

        clear = Ui.icon(this, R.drawable.ic_close, 0xFF9AA0A8, 44);
        int cp = Ui.dp(this, 12);
        clear.setPadding(cp, cp, cp, cp);
        clear.setBackground(Ui.pressable(this, 0x00000000, Ui.CARD_PRESSED, 10));
        clear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { field.setText(""); }
        });
        card.addView(clear);

        swap = Ui.icon(this, R.drawable.ic_swap, PANEL, 48);
        swap.setPadding(cp, cp, cp, cp);
        swap.setBackground(Ui.pressable(this, 0x00000000, Ui.CARD_PRESSED, 10));
        swap.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                isFrom = !isFrom;
                render();
            }
        });
        card.addView(swap);

        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-1, Ui.dp(this, 52));
        cl.leftMargin = cl.rightMargin = Ui.dp(this, 10);
        cl.topMargin = Ui.dp(this, 62);
        h.addView(card, cl);
        return h;
    }

    private void loadMapStops(final MapView map, final double[] near) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final List<Tfl.Stop> s = StopDb.mapStops(getApplicationContext(), near[0], near[1], 400, true);
                    main.post(new Runnable() { @Override public void run() { map.setStops(s); } });
                } catch (Exception ignored) {}
            }
        }).start();
    }

    // ---------- searching ----------

    private final Runnable run = new Runnable() {
        @Override public void run() { search(); }
    };

    private void schedule() {
        main.removeCallbacks(run);
        String q = field.getText().toString().trim();
        if (q.length() < 2) {
            generation++;
            stations = places = postcodes = null;
            searching = null;
            render();
            return;
        }
        render();                     // show matching recents straight away
        main.postDelayed(run, 300);   // wait for a pause in typing
    }

    private void search() {
        final String q = field.getText().toString().trim();
        final int my = ++generation;
        searching = q;
        stations = places = postcodes = null;
        render();
        final Context c = getApplicationContext();
        final double[] near = lastPosition();

        background(my, new Job() {
            @Override public void run() throws Exception {
                final List<Suggest.Item> r = Suggest.stations(c, q);
                deliver(my, new Runnable() { @Override public void run() { stations = r; } });
            }
        });
        background(my, new Job() {
            @Override public void run() throws Exception {
                final List<Suggest.Item> r = Suggest.places(c, q, near[0], near[1]);
                deliver(my, new Runnable() { @Override public void run() { places = r; } });
            }
        });
        if (Suggest.looksLikePostcode(q)) {
            background(my, new Job() {
                @Override public void run() throws Exception {
                    final List<Suggest.Item> r = Suggest.postcodes(c, q);
                    deliver(my, new Runnable() { @Override public void run() { postcodes = r; } });
                }
            });
        }
    }

    private interface Job {
        void run() throws Exception;
    }

    private void background(final int my, final Job job) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    job.run();
                } catch (Exception e) {
                    deliver(my, new Runnable() { @Override public void run() {
                        if (stations == null) stations = new ArrayList<>();
                        if (places == null) places = new ArrayList<>();
                        if (postcodes == null) postcodes = new ArrayList<>();
                    } });
                }
            }
        }).start();
    }

    private void deliver(final int my, final Runnable apply) {
        main.post(new Runnable() {
            @Override public void run() {
                if (my != generation || isFinishing()) return;
                apply.run();
                requestRender();
            }
        });
    }

    /** Never rebuild the list under a finger: that's what swallowed taps while results arrived. */
    private void requestRender() {
        if (touching) renderPending = true;
        else render();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) touching = true;
        boolean handled = super.dispatchTouchEvent(e);
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            touching = false;
            if (renderPending) {
                renderPending = false;
                main.postDelayed(new Runnable() {
                    @Override public void run() { if (!touching && !isFinishing()) render(); }
                }, 250);
            }
        }
        return handled;
    }

    private double[] lastPosition() {
        String last = getSharedPreferences("hop", MODE_PRIVATE).getString("lastPos", null);
        if (last != null) {
            try {
                String[] p = last.split(",");
                return new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1])};
            } catch (Exception ignored) {}
        }
        return new double[]{51.5074, -0.1278};
    }

    // ---------- rendering ----------

    private void render() {
        list.removeAllViews();
        String q = field.getText().toString().trim();
        boolean empty = q.length() < 2;
        String forced = getIntent().getStringExtra("label");
        label.setText(savingAs != null ? Store.display(this, savingAs) : forced != null ? forced : isFrom ? "Start" : "End");
        field.setHint(savingAs != null ? "Search for its address" : "");
        clear.setVisibility(q.length() > 0 ? View.VISIBLE : View.GONE);
        swap.setVisibility(q.length() == 0 && savingAs == null ? View.VISIBLE : View.GONE);
        tabsRow.setVisibility(empty && savingAs == null ? View.VISIBLE : View.GONE);

        if (empty) {
            if (savingAs != null) {
                note("Type the address, postcode or station for “" + Store.display(this, savingAs) + "”.");
                return;
            }
            for (int i = 0; i < tabViews.size(); i++) {
                tabViews.get(i).setBackground(Ui.pressable(this, i == tab ? TAB_ON : TAB, TAB_ON, 10));
            }
            if (tab == 0) renderRecent();
            else if (tab == 1) renderSaved();
            else renderCalendar();
            return;
        }

        // recents and saved places that match what's typed, before the live results
        List<Suggest.Item> mine = new ArrayList<>();
        String lq = q.toLowerCase(Locale.UK);
        if (savingAs == null) {
            for (Store.Place p : Store.places(this)) {
                if (p.name.toLowerCase(Locale.UK).contains(lq) || p.address.toLowerCase(Locale.UK).contains(lq)) {
                    mine.add(item(kindOf(p.name), p.name, describe(p), p.value));
                }
            }
            for (Store.Place p : Store.recents(this)) {
                if (mine.size() >= 4) break;
                if (p.name.toLowerCase(Locale.UK).contains(lq)) mine.add(item("recent", p.name, p.address, p.value));
            }
        }
        if (!mine.isEmpty()) section("Recent and saved", mine);
        if (stations != null && !stations.isEmpty()) section("Stations", stations);
        if (postcodes != null && !postcodes.isEmpty()) section("Postcodes", postcodes);
        if (places != null && !places.isEmpty()) section("Results", places);

        boolean waiting = stations == null || places == null
                || (Suggest.looksLikePostcode(q) && postcodes == null);
        if (waiting) note("Searching…");
        else if (list.getChildCount() == 0) note("No matches. Press Go on the keyboard to search for \"" + q + "\" anyway.");
    }

    private void renderRecent() {
        List<Suggest.Item> rows = new ArrayList<>();
        if (isFrom) rows.add(item("mine", PlanActivity.MY_LOCATION, "Where you are now", null));
        for (Store.Place p : Store.recents(this)) rows.add(item("recent", p.name, p.address, p.value));
        if (rows.isEmpty()) {
            note("Places you search for show up here.");
            return;
        }
        placeCard(rows, false);
    }

    private void renderSaved() {
        List<Suggest.Item> rows = new ArrayList<>();
        if (isFrom) rows.add(item("mine", PlanActivity.MY_LOCATION, "Where you are now", null));
        Store.Place home = null, work = null;
        List<Store.Place> others = new ArrayList<>();
        for (Store.Place p : Store.places(this)) {
            if (p.name.equals(MainActivity.HOME)) home = p;
            else if (p.name.equals(MainActivity.WORK)) work = p;
            else others.add(p);
        }
        rows.add(home != null ? item("home", home.name, describe(home), home.value) : item("home", MainActivity.HOME, "Tap to set your address", null));
        rows.add(work != null ? item("work", work.name, describe(work), work.value) : item("work", MainActivity.WORK, "Tap to set your address", null));
        for (Store.Place p : others) rows.add(item("saved", p.name, describe(p), p.value));
        placeCard(rows, true);

        LinearLayout add = new LinearLayout(this);
        add.setGravity(Gravity.CENTER_VERTICAL);
        add.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        add.setBackground(Ui.pressable(this, 0xFFFFFFFF, Ui.CARD_PRESSED, 12));
        ImageView plus = new ImageView(this);
        plus.setImageResource(R.drawable.ic_add_circle);
        add.addView(plus, new LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32)));
        TextView t = Ui.text(this, "Save New Place", 18, PANEL, true);
        t.setPadding(Ui.dp(this, 14), 0, 0, 0);
        add.addView(t);
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { askName(null); }
        });
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, Ui.dp(this, 60));
        al.topMargin = Ui.dp(this, 14);
        list.addView(add, al);
    }

    private void renderCalendar() {
        if (events == null) {
            note("Looking at your calendar…");
            new Thread(new Runnable() {
                @Override public void run() {
                    final List<String[]> got = readCalendar();
                    main.post(new Runnable() {
                        @Override public void run() {
                            events = got;
                            if (!isFinishing() && tab == 2) requestRender();
                        }
                    });
                }
            }).start();
            return;
        }
        if (events.isEmpty()) {
            note("Events in the next week that have a location show up here.");
            return;
        }
        List<Suggest.Item> rows = new ArrayList<>();
        for (String[] e : events) {
            Suggest.Item it = item("event", e[0], e[1] + "  ·  " + e[2], null);
            it.modes.add(e[2]);   // the location is what we plan to
            rows.add(it);
        }
        placeCard(rows, false);
    }

    private List<String[]> readCalendar() {
        List<String[]> out = new ArrayList<>();
        Cursor c = null;
        try {
            long now = System.currentTimeMillis();
            Uri.Builder u = android.provider.CalendarContract.Instances.CONTENT_URI.buildUpon();
            ContentUris.appendId(u, now);
            ContentUris.appendId(u, now + 7L * 24 * 3600 * 1000);
            c = getContentResolver().query(u.build(),
                    new String[]{"title", "eventLocation", "begin"},
                    "eventLocation IS NOT NULL AND eventLocation != ''", null, "begin ASC");
            SimpleDateFormat f = new SimpleDateFormat("EEE HH:mm", Locale.UK);
            while (c != null && c.moveToNext() && out.size() < 15) {
                String title = c.getString(0);
                out.add(new String[]{title == null || title.length() == 0 ? "Event" : title,
                        f.format(new Date(c.getLong(2))), c.getString(1)});
            }
        } catch (Exception ignored) {
            // no calendar on the phone, or no permission
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    private Suggest.Item item(String kind, String name, String sub, String value) {
        Suggest.Item it = new Suggest.Item();
        it.kind = kind;
        it.name = name;
        it.sub = sub;
        it.value = value;
        return it;
    }

    private static String kindOf(String name) {
        return name.equals(MainActivity.HOME) ? "home" : name.equals(MainActivity.WORK) ? "work" : "saved";
    }

    /** The grey line under a saved place. */
    private static String describe(Store.Place p) {
        if (p.address != null && p.address.length() > 0) return p.address;
        String v = p.value == null ? "" : p.value;
        if (v.matches("^-?\\d+\\.\\d+,-?\\d+\\.\\d+$")) return "Dropped pin";
        if (v.matches("^\\d+$")) return "Station";
        return v;
    }

    private void note(String s) {
        TextView t = Ui.text(this, s, 14, 0xFFE3ECF5, false);
        t.setPadding(Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 6), 0);
        list.addView(t);
    }

    /** White card of pin rows, like the saved places list. */
    private void placeCard(List<Suggest.Item> rows, boolean menus) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(this, 0xFFFFFFFF, 12));
        card.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 2));
        for (int i = 0; i < rows.size(); i++) {
            if (i > 0) {
                View d = new View(this);
                d.setBackgroundColor(Ui.DIVIDER);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(this, 1)));
                lp.leftMargin = lp.rightMargin = Ui.dp(this, 12);
                card.addView(d, lp);
            }
            card.addView(pinRow(rows.get(i), menus));
        }
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
        cl.topMargin = Ui.dp(this, 10);
        list.addView(card, cl);
    }

    private View pinRow(final Suggest.Item it, boolean menus) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(Ui.dp(this, 60));
        r.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), 0, Ui.dp(this, 6));
        r.setBackground(Ui.pressable(this, 0x00000000, Ui.CARD_PRESSED, 12));
        ImageView pin = new ImageView(this);
        int res;
        switch (it.kind) {
            case "home": res = R.drawable.ic_pin_home; break;
            case "work": res = Store.secondPin(this); break;
            case "recent": res = R.drawable.ic_pin_recent; break;
            case "event": res = R.drawable.ic_pin_event; break;
            case "mine": res = 0; break;
            default: res = R.drawable.ic_pin; break;
        }
        if (res == 0) {
            r.addView(badge(it));
        } else {
            pin.setImageResource(res);
            r.addView(pin, new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34)));
        }

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 6), 0);
        TextView name = Ui.text(this, Store.display(this, it.name), 17, 0xFF3A3E45, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(name);
        if (it.sub != null && it.sub.length() > 0) {
            TextView sub = Ui.text(this, it.sub, 14, 0xFF8C9199, false);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(sub);
        }
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));

        if (menus && !"mine".equals(it.kind)) {
            ImageView more = Ui.icon(this, R.drawable.ic_more, 0xFF9AA0A8, 48);
            int p = Ui.dp(this, 13);
            more.setPadding(p, p, p, p);
            more.setBackground(Ui.pressable(this, 0x00000000, Ui.CARD_PRESSED, 24));
            more.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { placeMenu(it); }
            });
            r.addView(more);
        }

        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if ("mine".equals(it.kind)) choose(PlanActivity.MY_LOCATION, null, null);
                else if (("home".equals(it.kind) || "work".equals(it.kind)) && it.value == null) startSaving(it.name);
                else if ("event".equals(it.kind)) choose(it.modes.get(0), null, it.name);
                else choose(it.name, it.value, it.sub);
            }
        });
        return r;
    }

    private void placeMenu(final Suggest.Item it) {
        final boolean fixed = "home".equals(it.kind) || "work".equals(it.kind);
        final boolean second = "work".equals(it.kind);
        final String[] opts = second ? new String[]{"Change address", "Change to work, school, uni\u2026", "Remove address"}
                : fixed ? new String[]{"Change address", "Remove address"}
                : new String[]{"Rename", "Change address", "Delete"};
        new AlertDialog.Builder(this)
                .setTitle(Store.display(this, it.name))
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        String o = opts[which];
                        if (o.equals("Change address")) startSaving(it.name);
                        else if (o.startsWith("Change to")) MainActivity.chooseSecondPlace(SearchActivity.this, new Runnable() {
                            @Override public void run() { render(); }
                        });
                        else if (o.equals("Rename")) askName(it.name);
                        else confirmDelete(it.name, fixed);
                    }
                })
                .show();
    }

    private void confirmDelete(final String name, boolean fixed) {
        new AlertDialog.Builder(this)
                .setMessage(fixed ? "Remove the address for " + Store.display(this, name) + "?" : "Delete “" + name + "” from your places?")
                .setPositiveButton(fixed ? "Remove" : "Delete", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        Store.removePlace(SearchActivity.this, name);
                        render();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** rename == null: new place. Otherwise rename that place. */
    private void askName(final String rename) {
        final EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        e.setHint("Gym, Grandma's, School…");
        if (rename != null) {
            e.setText(rename);
            e.setSelection(rename.length());
        }
        new AlertDialog.Builder(this)
                .setTitle(rename == null ? "Name this place" : "Rename")
                .setView(e)
                .setPositiveButton(rename == null ? "Next" : "Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String n = e.getText().toString().trim();
                        if (n.length() == 0) return;
                        if (rename != null) {
                            Store.renamePlace(SearchActivity.this, rename, n);
                            render();
                        } else {
                            startSaving(n);
                        }
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void startSaving(String name) {
        savingAs = name;
        field.setText("");
        render();
        field.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
    }

    // ---------- suggestion rows (while typing) ----------

    private void section(String title, List<Suggest.Item> items) {
        TextView h = Ui.text(this, title, 17, 0xFFFFFFFF, true);
        h.setPadding(Ui.dp(this, 6), Ui.dp(this, 12), 0, Ui.dp(this, 8));
        list.addView(h);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(this, 0xFFFFFFFF, 10));
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                View d = new View(this);
                d.setBackgroundColor(Ui.DIVIDER);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(this, 1)));
                lp.leftMargin = Ui.dp(this, 56);
                card.addView(d, lp);
            }
            card.addView(row(items.get(i)));
        }
        list.addView(card);
    }

    private View row(final Suggest.Item it) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(Ui.dp(this, 54));
        r.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), 0, Ui.dp(this, 6));
        r.setBackground(Ui.pressable(this, 0x00000000, Ui.CARD_PRESSED, 10));
        r.addView(badge(it));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 10), 0, 0, 0);
        TextView name = Ui.text(this, Store.display(this, it.name), 16, Ui.TEXT, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(name);
        if ("station".equals(it.kind) && !it.modes.isEmpty()) {
            LinearLayout chips = new LinearLayout(this);
            chips.setPadding(0, Ui.dp(this, 3), 0, 0);
            for (String m : it.modes) {
                View c = Ui.chip(this, modeName(m), Ui.lineColor(null, m), 0);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.rightMargin = Ui.dp(this, 4);
                chips.addView(c, lp);
            }
            col.addView(chips);
        } else if (it.sub != null && it.sub.length() > 0) {
            TextView sub = Ui.text(this, it.sub, 13, Ui.SUB, false);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(sub);
        }
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));

        // the arrow copies the name into the box so you can keep typing
        if ("station".equals(it.kind) || "place".equals(it.kind) || "postcode".equals(it.kind)) {
            ImageView fill = Ui.icon(this, R.drawable.ic_fill, 0xFF9AA0A8, 44);
            int p = Ui.dp(this, 11);
            fill.setPadding(p, p, p, p);
            fill.setBackground(Ui.pressable(this, 0x00000000, Ui.CARD_PRESSED, 22));
            fill.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    field.setText(it.name + " ");
                    field.setSelection(field.getText().length());
                }
            });
            r.addView(fill);
        }

        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String sub = it.sub;
                if ("station".equals(it.kind)) sub = it.modes.isEmpty() ? "Station" : modeName(it.modes.get(0)) + " station";
                choose(it.name, it.value, sub);
            }
        });
        return r;
    }

    private View badge(Suggest.Item it) {
        int color, icon;
        switch (it.kind) {
            case "station":
                String m = it.modes.isEmpty() ? "tube" : it.modes.get(0);
                color = Ui.lineColor(null, m);
                icon = "bus".equals(m) ? R.drawable.ic_bus : R.drawable.ic_train;
                break;
            case "postcode": color = PANEL; icon = R.drawable.ic_near; break;
            case "mine": color = 0xFF3D8BFD; icon = R.drawable.ic_location; break;
            case "home": color = 0xFF3FA34D; icon = R.drawable.ic_home; break;
            case "work": color = 0xFF3FA34D; icon = Store.secondIcon(this); break;
            case "saved": color = PANEL; icon = R.drawable.ic_star_on; break;
            case "recent": color = 0xFF8A9AAB; icon = R.drawable.ic_clock; break;
            default: color = PANEL; icon = R.drawable.ic_place; break;
        }
        LinearLayout b = new LinearLayout(this);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.round(this, color, 8));
        b.addView(Ui.icon(this, icon, 0xFFFFFFFF, 20));
        b.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36)));
        return b;
    }

    private static String modeName(String m) {
        switch (m) {
            case "tube": return "Tube";
            case "overground": return "Overground";
            case "elizabeth-line": return "Elizabeth";
            case "dlr": return "DLR";
            case "tram": return "Tram";
            case "national-rail": return "Rail";
            case "bus": return "Bus";
            default: return m;
        }
    }

    // ---------- finishing ----------

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(field.getWindowToken(), 0);
        field.clearFocus();
    }

    /** A place was picked: save it (when naming one) or hand it back to the planner. */
    private void choose(String name, String value, String sub) {
        if (savingAs != null) {
            String n = savingAs;
            Store.addPlace(this, n, value != null ? value : name, sub != null && sub.length() > 0 ? name + ", " + sub : name);
            Toast.makeText(this, "Saved " + n, Toast.LENGTH_SHORT).show();
            savingAs = null;
            tab = 1;
            hideKeyboard();
            field.setText("");
            render();
            return;
        }
        if (!PlanActivity.MY_LOCATION.equals(name)) Store.addRecent(this, name, value, sub == null ? "" : sub);
        hideKeyboard();
        Intent r = new Intent();
        r.putExtra("name", name);
        r.putExtra("value", value);
        r.putExtra("isFrom", isFrom);
        setResult(RESULT_OK, r);
        finish();
    }

    @Override public void onBackPressed() {
        if (savingAs != null) {
            savingAs = null;
            field.setText("");
            hideKeyboard();
            render();
            return;
        }
        hideKeyboard();
        super.onBackPressed();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacksAndMessages(null);
        generation++;
    }
}
