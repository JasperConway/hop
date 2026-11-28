package com.jasper.hop;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.InsetDrawable;
import android.location.Location;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Home: map up top, a "where to" card, and a green panel of mode shortcuts. */
public class MainActivity extends Activity {
    static final String HOME = "Home", WORK = "Work";
    static final String[] SECOND_OPTIONS = {"Work", "School", "College", "Uni", "Gym"};
    private LinearLayout workBtn;

    private MapView map;
    private int generation;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        int cardOverlap = Ui.dp(this, 56);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Ui.ACCENT);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(root);

        map = new MapView(this);
        map.setBottomCover(cardOverlap);
        map.setPreviewTap(new Runnable() {
            @Override public void run() { MapActivity.open(MainActivity.this, map); }
        });
        android.widget.FrameLayout mapFrame = new android.widget.FrameLayout(this);
        mapFrame.addView(map, new android.widget.FrameLayout.LayoutParams(-1, -1));
        ImageView gear = Ui.icon(this, R.drawable.ic_gear, 0xFF4A4F57, 44);
        int gp = Ui.dp(this, 10);
        gear.setPadding(gp, gp, gp, gp);
        android.graphics.drawable.GradientDrawable gbg = new android.graphics.drawable.GradientDrawable();
        gbg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        gbg.setColor(0xF2FFFFFF);
        gbg.setStroke(Math.max(1, Ui.dp(this, 1)), 0xFFD5D8DD);
        gear.setBackground(gbg);
        gear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { settings(); }
        });
        android.widget.FrameLayout.LayoutParams glp = new android.widget.FrameLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44));
        glp.leftMargin = Ui.dp(this, 10);
        glp.topMargin = Ui.dp(this, 10);
        mapFrame.addView(gear, glp);
        root.addView(mapFrame, new LinearLayout.LayoutParams(-1, Ui.dp(this, 180)));

        // green panel that starts halfway down the card, so the card overlaps the map
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(new InsetDrawable(new ColorDrawable(Ui.ACCENT), 0, cardOverlap, 0, 0));
        int side = Ui.dp(this, 10);
        panel.setPadding(side, 0, side, Ui.dp(this, 12));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
        pp.topMargin = -cardOverlap;
        root.addView(panel, pp);

        panel.addView(card());
        panel.addView(tiles());

        setContentView(scroll);
        restoreLastPosition();
    }

    @Override protected void onResume() {
        super.onResume();
        refreshWork();
        locate();
        loadIssues();
        Updater.checkSoon(this);
    }

    @Override protected void onPause() {
        super.onPause();
        generation++;
    }

    // ---------- the white card ----------

    private View card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(this, Ui.CARD, 12));

        // "Get me somewhere"
        LinearLayout search = new LinearLayout(this);
        search.setGravity(Gravity.CENTER_VERTICAL);
        search.setBackground(Ui.pressable(this, 0x00000000, Ui.CARD_PRESSED, 12));
        search.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
        search.setMinimumHeight(Ui.dp(this, 56));
        search.addView(circleIcon(R.drawable.ic_search, 36));
        TextView q = Ui.text(this, "Get Me Somewhere", 18, 0xFF4A4F57, true);
        q.setGravity(Gravity.CENTER);
        search.addView(q, new LinearLayout.LayoutParams(0, -2, 1));
        View pad = new View(this);
        search.addView(pad, new LinearLayout.LayoutParams(Ui.dp(this, 36), 1));
        search.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, PlanActivity.class));
            }
        });
        card.addView(search);
        card.addView(divider(true));

        // "Get me home" | Work | Places
        LinearLayout row = new LinearLayout(this);
        row.setMinimumHeight(Ui.dp(this, 60));

        LinearLayout home = new LinearLayout(this);
        home.setGravity(Gravity.CENTER_VERTICAL);
        home.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 6), 0);
        home.setBackground(Ui.pressable(this, 0x00000000, Ui.CARD_PRESSED, 12));
        home.addView(circleIcon(R.drawable.ic_home, 36));
        TextView ht = Ui.text(this, "Get Me Home", 16, 0xFF4A4F57, true);
        ht.setSingleLine(true);
        ht.setPadding(Ui.dp(this, 9), 0, 0, 0);
        home.addView(ht);
        placeClicks(home, HOME);
        row.addView(home, new LinearLayout.LayoutParams(0, -1, 1));

        row.addView(divider(false));
        workBtn = (LinearLayout) smallButton(Store.secondIcon(this), Store.secondLabel(this));
        placeClicks(workBtn, WORK);
        row.addView(workBtn, new LinearLayout.LayoutParams(Ui.dp(this, 60), -1));

        row.addView(divider(false));
        View places = smallButton(R.drawable.ic_star_on, "Places");
        places.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(MainActivity.this, PlanActivity.class)); }
        });
        row.addView(places, new LinearLayout.LayoutParams(Ui.dp(this, 60), -1));
        card.addView(row, new LinearLayout.LayoutParams(-1, Ui.dp(this, 60)));
        return card;
    }

    private View circleIcon(int res, int sizeDp) {
        LinearLayout c = new LinearLayout(this);
        c.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(Ui.BLUE);
        c.setBackground(g);
        c.addView(Ui.icon(this, res, 0xFFFFFFFF, sizeDp / 2 + 2));
        c.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, sizeDp), Ui.dp(this, sizeDp)));
        return c;
    }

    private View smallButton(int icon, String label) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.pressable(this, 0x00000000, Ui.CARD_PRESSED, 12));
        fillSmall(b, icon, label);
        return b;
    }

    private void fillSmall(LinearLayout b, int icon, String label) {
        b.removeAllViews();
        b.addView(circleIcon(icon, 30));
        TextView t = Ui.text(this, label, 12, Ui.SUB, true);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(Ui.dp(this, 2), Ui.dp(this, 2), Ui.dp(this, 2), 0);
        b.addView(t);
    }

    private void refreshWork() {
        if (workBtn != null) fillSmall(workBtn, Store.secondIcon(this), Store.secondLabel(this));
    }

    /** Pick what the second place is: Work, School, Uni... or any name. */
    static void chooseSecondPlace(final Activity a, final Runnable done) {
        final String[] opts = new String[SECOND_OPTIONS.length + 1];
        System.arraycopy(SECOND_OPTIONS, 0, opts, 0, SECOND_OPTIONS.length);
        opts[opts.length - 1] = "Something else\u2026";
        new AlertDialog.Builder(a)
                .setTitle("What is your second place?")
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which < SECOND_OPTIONS.length) {
                            Store.setSecondLabel(a, SECOND_OPTIONS[which]);
                            if (done != null) done.run();
                            return;
                        }
                        final EditText e = new EditText(a);
                        e.setSingleLine(true);
                        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
                        e.setHint("Football, Grandma's, Library\u2026");
                        new AlertDialog.Builder(a)
                                .setTitle("Call it")
                                .setView(e)
                                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d2, int w) {
                                        String n = e.getText().toString().trim();
                                        if (n.length() == 0) return;
                                        Store.setSecondLabel(a, n);
                                        if (done != null) done.run();
                                    }
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                    }
                })
                .show();
    }

    private void workMenu() {
        final String label = Store.secondLabel(this);
        new AlertDialog.Builder(this)
                .setTitle(label)
                .setItems(new String[]{"Change address", "Change to work, school, uni\u2026"}, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == 0) askPlace(WORK);
                        else chooseSecondPlace(MainActivity.this, new Runnable() {
                            @Override public void run() { refreshWork(); }
                        });
                    }
                })
                .show();
    }

    private View divider(boolean horizontal) {
        View d = new View(this);
        d.setBackgroundColor(Ui.DIVIDER);
        d.setLayoutParams(horizontal ? new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(this, 1)))
                : new LinearLayout.LayoutParams(Math.max(1, Ui.dp(this, 1)), -1));
        return d;
    }

    // ---------- mode tiles ----------

    private TextView issuesBadge;

    private View tiles() {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(0, Ui.dp(this, 10), 0, 0);
        LinearLayout r1 = tileRow(), r2 = tileRow();
        r1.addView(tile(R.drawable.ic_m_all, "All", live(null, "Near me", 600)));
        r1.addView(tile(R.drawable.ic_m_walk, "Walk", plan("walking")));
        r1.addView(tile(R.drawable.ic_m_cycle, "Cycle", plan("cycle")));
        r1.addView(tile(R.drawable.ic_m_saved, "Saved", new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(MainActivity.this, LiveActivity.class);
                i.putExtra("title", "Saved stops");
                startActivity(i);
            }
        }));
        View issues = tile(R.drawable.ic_m_issues, "Issues", new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(MainActivity.this, StatusActivity.class)); }
        });
        r1.addView(issues);
        r2.addView(tile(R.drawable.ic_m_bus, "Bus", live("bus", "Buses near me", 500)));
        r2.addView(tile(R.drawable.ic_m_tube, "Tube", live("tube", "Tube near me", 1500)));
        r2.addView(tile(R.drawable.ic_m_rail, "Rail", live("overground,elizabeth-line,national-rail", "Rail near me", 3000)));
        r2.addView(tile(R.drawable.ic_m_dlr, "DLR", live("dlr", "DLR near me", 4000)));
        r2.addView(tile(R.drawable.ic_m_tram, "Tram", live("tram", "Trams near me", 5000)));
        grid.addView(r1);
        grid.addView(r2);
        return grid;
    }

    private LinearLayout tileRow() {
        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, 0, 0, Ui.dp(this, 7));
        return r;
    }

    private View.OnClickListener plan(final String onlyMode) {
        return new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(MainActivity.this, PlanActivity.class);
                i.putExtra("onlyMode", onlyMode);
                startActivity(i);
            }
        };
    }

    private View.OnClickListener live(final String mode, final String title, final int radius) {
        return new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(MainActivity.this, LiveActivity.class);
                i.putExtra("mode", mode);
                i.putExtra("title", title);
                i.putExtra("radius", radius);
                i.putExtra("auto", true);
                startActivity(i);
            }
        };
    }

    /** Green tile with a full-colour icon (no tint) and a label. */
    private View tile(int icon, String label, View.OnClickListener click) {
        android.widget.FrameLayout f = new android.widget.FrameLayout(this);
        f.setBackground(Ui.pressable(this, Ui.ACCENT_DARK, Ui.ACCENT_DARK_PRESSED, 10));

        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 5));
        ImageView iv = new ImageView(this);
        iv.setImageResource(icon);
        t.addView(iv, new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30)));
        TextView tv = Ui.text(this, label, 12, 0xFFFFFFFF, false);
        tv.setSingleLine(true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, Ui.dp(this, 3), 0, 0);
        t.addView(tv);
        f.addView(t, new android.widget.FrameLayout.LayoutParams(-1, -1));

        if ("Issues".equals(label)) {
            issuesBadge = Ui.text(this, "", 10, 0xFFFFFFFF, true);
            issuesBadge.setGravity(Gravity.CENTER);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            g.setColor(0xFFF57C00);
            issuesBadge.setBackground(g);
            issuesBadge.setVisibility(View.GONE);
            android.widget.FrameLayout.LayoutParams bl = new android.widget.FrameLayout.LayoutParams(Ui.dp(this, 17), Ui.dp(this, 17));
            bl.gravity = Gravity.TOP | Gravity.RIGHT;
            bl.topMargin = Ui.dp(this, 5);
            bl.rightMargin = Ui.dp(this, 7);
            f.addView(issuesBadge, bl);
        }
        f.setOnClickListener(click);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 60), 1);
        lp.leftMargin = Ui.dp(this, 3);
        lp.rightMargin = Ui.dp(this, 3);
        f.setLayoutParams(lp);
        return f;
    }

    /** Count of lines with problems, shown on the Issues tile. */
    private void loadIssues() {
        final int my = generation;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final List<Tfl.LineStatus> all = Tfl.status(MainActivity.this);
                    int bad = 0;
                    for (Tfl.LineStatus l : all) if (l.severity < 10) bad++;
                    final int n = bad;
                    map.post(new Runnable() {
                        @Override public void run() {
                            if (my != generation || issuesBadge == null) return;
                            issuesBadge.setText(String.valueOf(n));
                            issuesBadge.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
                        }
                    });
                } catch (Exception ignored) {}
            }
        }).start();
    }

    private void settings() {
        new AlertDialog.Builder(this)
                .setTitle("Settings")
                .setItems(new String[]{"Set home", "Set " + Store.inSentence(this), "Change what \u201C" + Store.secondLabel(this) + "\u201D is", "Clear saved map tiles", "Check for updates", "About Hop"}, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == 0) askPlace(HOME);
                        else if (which == 1) askPlace(WORK);
                        else if (which == 2) chooseSecondPlace(MainActivity.this, new Runnable() {
                            @Override public void run() { refreshWork(); }
                        });
                        else if (which == 3) {
                            java.io.File dir = new java.io.File(getCacheDir(), "map-tiles");
                            java.io.File[] fs = dir.listFiles();
                            if (fs != null) for (java.io.File f : fs) f.delete();
                            Toast.makeText(MainActivity.this, "Map tiles cleared", Toast.LENGTH_SHORT).show();
                        } else if (which == 4) {
                            Updater.checkNow(MainActivity.this);
                        } else {
                            new AlertDialog.Builder(MainActivity.this)
                                    .setTitle("Hop " + Updater.currentName(MainActivity.this))
                                    .setMessage("Live times, routes and line status from TfL open data.\n\nMap tiles powered by Esri (Esri, HERE, Garmin, \u00A9 OpenStreetMap contributors). Place search by Photon (komoot). Postcodes from postcodes.io.")
                                    .setPositiveButton("OK", null)
                                    .show();
                        }
                    }
                })
                .show();
    }

    // ---------- Home / Work / Places ----------

    private void placeClicks(View v, final String key) {
        v.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View x) { goTo(key); }
        });
        v.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View x) {
                if (WORK.equals(key)) workMenu();
                else askPlace(key);
                return true;
            }
        });
    }

    private void goTo(String key) {
        Store.Place p = find(key);
        if (p == null) {
            askPlace(key);
            return;
        }
        Intent i = new Intent(this, PlanActivity.class);
        i.putExtra("toName", p.name);
        i.putExtra("toValue", p.value);
        i.putExtra("placeKey", key);
        i.putExtra("go", true);
        startActivity(i);
    }

    private Store.Place find(String key) {
        for (Store.Place p : Store.places(this)) if (p.name.equals(key)) return p;
        return null;
    }

    private void askPlace(final String key) {
        final EditText e = new EditText(this);
        e.setHint("Postcode or address");
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        e.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle(HOME.equals(key) ? "Where's home?" : "Where's " + Store.inSentence(this) + "?")
                .setView(e)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String v = e.getText().toString().trim();
                        if (v.length() == 0) return;
                        Store.addPlace(MainActivity.this, key, v);
                        goTo(key);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showPlaces() {
        final List<Store.Place> list = new ArrayList<>();
        for (Store.Place p : Store.places(this)) {
            if (!p.name.equals(HOME) && !p.name.equals(WORK)) list.add(p);
        }
        if (list.isEmpty()) {
            Toast.makeText(this, "Plan a trip, open a route and tap the star to save a place.", Toast.LENGTH_LONG).show();
            return;
        }
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) names[i] = list.get(i).name;
        new AlertDialog.Builder(this)
                .setTitle("Your places")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        Store.Place p = list.get(which);
                        Intent i = new Intent(MainActivity.this, PlanActivity.class);
                        i.putExtra("toName", p.name);
                        i.putExtra("toValue", p.value);
                        i.putExtra("go", true);
                        startActivity(i);
                    }
                })
                .setNeutralButton("Edit", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { removePlaces(list); }
                })
                .show();
    }

    private void removePlaces(final List<Store.Place> list) {
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) names[i] = "Remove " + list.get(i).name;
        new AlertDialog.Builder(this)
                .setTitle("Remove a place")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        Store.removePlace(MainActivity.this, list.get(which).name);
                    }
                })
                .setNegativeButton("Done", null)
                .show();
    }

    // ---------- location + map ----------

    private SharedPreferences prefs() {
        return getSharedPreferences("hop", Context.MODE_PRIVATE);
    }

    private void restoreLastPosition() {
        String last = prefs().getString("lastPos", null);
        if (last == null) return;
        String[] p = last.split(",");
        try {
            map.setCentre(Double.parseDouble(p[0]), Double.parseDouble(p[1]), false);
        } catch (Exception ignored) {}
    }

    private void locate() {
        if (!Loc.enabled(this)) return;
        final int my = ++generation;
        Loc.get(this, new Loc.Callback() {
            @Override public void done(final Location l) {
                if (l == null || isFinishing() || my != generation) return;
                map.setCentre(l.getLatitude(), l.getLongitude(), true);
                prefs().edit().putString("lastPos", l.getLatitude() + "," + l.getLongitude()).apply();
                new Thread(new Runnable() {
                    @Override public void run() {
                        try {
                            final List<Tfl.Stop> stops = StopDb.mapStops(MainActivity.this, l.getLatitude(), l.getLongitude(), 450, true);
                            map.post(new Runnable() {
                                @Override public void run() {
                                    if (my == generation) map.setStops(stops);
                                }
                            });
                        } catch (Exception ignored) {
                            // the map still works without markers
                        }
                    }
                }).start();
            }
        });
    }
}
