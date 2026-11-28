package com.jasper.hop;

import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;

/** Tube, Elizabeth line, Overground, DLR and tram status. Tap a line for details. */
public class StatusActivity extends BaseActivity {

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setUp("Line status", true);
        addAction(R.drawable.ic_refresh, new View.OnClickListener() {
            @Override public void onClick(View v) { refresh(); }
        });
        refresh();
    }

    private void refresh() {
        load("Checking the lines…", new Callable<List<Tfl.LineStatus>>() {
            @Override public List<Tfl.LineStatus> call() throws Exception { return Tfl.status(StatusActivity.this); }
        }, new Done<List<Tfl.LineStatus>>() {
            @Override public void ok(List<Tfl.LineStatus> r) { render(r); }
        });
    }

    private void render(List<Tfl.LineStatus> lines) {
        content.removeAllViews();
        int bad = 0;
        for (Tfl.LineStatus l : lines) if (l.severity < 10) bad++;
        TextView summary = Ui.text(this, bad == 0 ? "Good service on all lines"
                : bad + (bad == 1 ? " line has" : " lines have") + " problems", 15, bad == 0 ? Ui.ACCENT : Ui.AMBER, true);
        summary.setPadding(Ui.dp(this, 4), 0, 0, Ui.dp(this, 8));
        content.addView(summary);

        for (final Tfl.LineStatus l : lines) {
            final LinearLayout card = Ui.card(this, true);
            LinearLayout top = new LinearLayout(this);
            top.setGravity(android.view.Gravity.CENTER_VERTICAL);

            int color = Ui.lineColor(l.id, l.mode);
            View bar = new View(this);
            android.graphics.drawable.GradientDrawable g = Ui.round(this, color, 3);
            bar.setBackground(g);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(Ui.dp(this, 6), Ui.dp(this, 30));
            bp.rightMargin = Ui.dp(this, 10);
            top.addView(bar, bp);

            top.addView(Ui.text(this, l.name, 16, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
            int sc = l.severity >= 10 ? Ui.SUB : l.severity <= 6 ? Ui.RED : Ui.AMBER;
            TextView st = Ui.text(this, l.status, 13, sc, l.severity < 10);
            st.setGravity(android.view.Gravity.RIGHT);
            st.setMaxWidth(Ui.dp(this, 150));
            top.addView(st);
            card.addView(top);

            if (l.reason != null && l.reason.length() > 0) {
                final TextView reason = Ui.text(this, l.reason, 13, Ui.SUB, false);
                reason.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), 0, 0);
                reason.setVisibility(View.GONE);
                card.addView(reason);
                card.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        reason.setVisibility(reason.getVisibility() == View.GONE ? View.VISIBLE : View.GONE);
                    }
                });
            } else {
                card.setClickable(false);
            }
            content.addView(card);
        }

        String now = new SimpleDateFormat("HH:mm", Locale.UK).format(new Date());
        TextView upd = Ui.text(this, "Updated " + now + "  ·  tap a line for details", 12, Ui.SUB, false);
        upd.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        upd.setPadding(0, Ui.dp(this, 10), 0, 0);
        content.addView(upd);
    }
}
