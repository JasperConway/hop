package com.jasper.hop;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.location.Location;
import android.os.Bundle;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.concurrent.Callable;

/** Pick a stop: saved, nearby, or searched. */
public class LiveActivity extends BaseActivity {
    private EditText search;
    private boolean showingSaved = true;
    private String mode;      // null = every mode
    private int radius;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        mode = getIntent().getStringExtra("mode");
        radius = getIntent().getIntExtra("radius", 600);
        String title = getIntent().getStringExtra("title");
        final boolean auto = getIntent().getBooleanExtra("auto", false);
        setUp(title != null ? title : "Live times", true);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.round(this, Ui.FIELD, 8));
        search = new EditText(this);
        search.setHint("Search a stop or station");
        search.setHintTextColor(Ui.SUB);
        search.setTextColor(Ui.TEXT);
        search.setTextSize(16);
        search.setSingleLine(true);
        search.setBackground(null);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), 0, Ui.dp(this, 10));
        search.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int id, KeyEvent e) {
                doSearch();
                return true;
            }
        });
        row.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageView go = Ui.icon(this, R.drawable.ic_search, Ui.SUB, 40);
        int p = Ui.dp(this, 9);
        go.setPadding(p, p, p, p);
        go.setBackground(Ui.pressable(this, 0x00000000, Ui.CARD_PRESSED, 8));
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { doSearch(); }
        });
        row.addView(go);
        fixed.addView(row);

        TextView near = Ui.headerButton(this, auto ? "Refresh" : "Stops near me", true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(this, 8);
        lp.bottomMargin = Ui.dp(this, 10);
        near.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { nearby(); }
        });
        fixed.addView(near, lp);
        if (auto) {
            showingSaved = false;
            nearby();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (showingSaved) showSaved();   // keep nearby/search results when coming back
    }

    private void showSaved() {
        showingSaved = true;
        content.removeAllViews();
        List<Tfl.Stop> saved = Store.stops(this);
        if (saved.isEmpty()) {
            addMessage("Your saved stops appear here. Open a stop and tap the star to save it.");
            return;
        }
        content.addView(Ui.header(this, "Saved stops"));
        for (Tfl.Stop s : saved) content.addView(stopRow(s, true));
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
        search.clearFocus();
    }

    private void doSearch() {
        hideKeyboard();
        final String q = search.getText().toString().trim();
        if (q.length() == 0) {
            if (getIntent().getBooleanExtra("auto", false)) nearby(); else showSaved();
            return;
        }
        showingSaved = false;
        load("Searching…", new Callable<List<Tfl.Stop>>() {
            @Override public List<Tfl.Stop> call() throws Exception { return Tfl.searchStops(LiveActivity.this, q); }
        }, new Done<List<Tfl.Stop>>() {
            @Override public void ok(List<Tfl.Stop> r) { list(r, "No stops match \"" + q + "\"."); }
        });
    }

    private void nearby() {
        hideKeyboard();
        if (!Loc.enabled(this)) {
            message("Location is off. Turn on GPS in Settings, or search for a stop.");
            return;
        }
        message("Finding where you are…");
        Loc.get(this, new Loc.Callback() {
            @Override public void done(final Location l) {
                if (isFinishing()) return;
                if (l == null) {
                    message("Couldn't get your location. Try searching for the stop instead.");
                    return;
                }
                load("Finding nearby stops…", new Callable<List<Tfl.Stop>>() {
                    @Override public List<Tfl.Stop> call() throws Exception {
                        try {
                            List<Tfl.Stop> local = StopDb.nearby(LiveActivity.this, l.getLatitude(), l.getLongitude(), mode, radius, 25);
                            if (!local.isEmpty()) return local;
                        } catch (Exception ignored) {
                            // fall back to asking TfL
                        }
                        return Tfl.nearby(LiveActivity.this, l.getLatitude(), l.getLongitude(), mode, radius);
                    }
                }, new Done<List<Tfl.Stop>>() {
                    @Override public void ok(List<Tfl.Stop> r) {
                        String far = radius >= 1000 ? (radius / 1000) + " km" : radius + " m";
                        list(r, "Nothing within " + far + ".");
                        // "Nearby" also shows your saved stops first
                        List<Tfl.Stop> saved = Store.stops(LiveActivity.this);
                        if (mode == null && !saved.isEmpty() && !r.isEmpty()) {
                            int i = 0;
                            content.addView(Ui.header(LiveActivity.this, "Saved"), i++);
                            for (Tfl.Stop s : saved) content.addView(stopRow(s, true), i++);
                            content.addView(Ui.header(LiveActivity.this, "Nearby"), i);
                        }
                    }
                });
            }
        });
    }

    private void list(List<Tfl.Stop> stops, String empty) {
        showingSaved = false;
        content.removeAllViews();
        if (stops.isEmpty()) { addMessage(empty); return; }
        for (Tfl.Stop s : stops) content.addView(stopRow(s, false));
        scroll.scrollTo(0, 0);
    }

    private View stopRow(final Tfl.Stop s, final boolean saved) {
        LinearLayout card = Ui.card(this, false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(this, s.name, 16, Ui.TEXT, true));
        if (s.sub != null && s.sub.length() > 0) col.addView(Ui.text(this, s.sub, 13, Ui.SUB, false));
        if (s.lines != null && s.lines.length() > 0) col.addView(Ui.text(this, s.lines, 13, Ui.TEXT, false));
        card.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        if (s.distance >= 0) {
            String d = s.distance >= 1000 ? String.format(java.util.Locale.UK, "%.1f km", s.distance / 1000f) : s.distance + " m";
            card.addView(Ui.text(this, d, 13, Ui.SUB, false));
        }
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (s.ids != null && s.ids.size() > 1) pickFrom(s);
                else ArrivalsActivity.open(LiveActivity.this, s);
            }
        });
        if (saved) {
            card.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    new AlertDialog.Builder(LiveActivity.this)
                            .setTitle("Remove " + s.name + "?")
                            .setPositiveButton("Remove", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d, int w) {
                                    Store.toggleStop(LiveActivity.this, s);
                                    showSaved();
                                }
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                    return true;
                }
            });
        }
        return card;
    }

    /** Several stops share this name: show each with its letter and direction. */
    private void pickFrom(final Tfl.Stop group) {
        load("Loading stops\u2026", new Callable<List<Tfl.Stop>>() {
            @Override public List<Tfl.Stop> call() throws Exception {
                return Tfl.byIds(LiveActivity.this, group.ids);
            }
        }, new Done<List<Tfl.Stop>>() {
            @Override public void ok(List<Tfl.Stop> r) { list(r, "No stops found."); }
        });
    }
}
