package com.jasper.hop;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

/** The journey's map on its own, full screen, so you can drag and zoom it. */
public class RouteMapActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        final Tfl.Journey j = JourneyActivity.mapJourney;
        if (j == null) { finish(); return; }
        final FrameLayout root = new FrameLayout(this);
        final MapView map = new MapView(this);
        map.setInteractive(true);
        JourneyActivity.drawOn(map, j);
        root.addView(map, new FrameLayout.LayoutParams(-1, -1));

        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP | Gravity.LEFT);
        bl.setMargins(dp(8), dp(8), 0, 0);
        root.addView(button(R.drawable.ic_back, new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        }), bl);

        LinearLayout zoom = new LinearLayout(this);
        zoom.setOrientation(LinearLayout.VERTICAL);
        zoom.addView(button(R.drawable.ic_plus, new View.OnClickListener() {
            @Override public void onClick(View v) { map.zoomBy(1); }
        }), new LinearLayout.LayoutParams(dp(40), dp(40)));
        View gap = new View(this);
        zoom.addView(gap, new LinearLayout.LayoutParams(1, dp(8)));
        zoom.addView(button(R.drawable.ic_minus, new View.OnClickListener() {
            @Override public void onClick(View v) { map.zoomBy(-1); }
        }), new LinearLayout.LayoutParams(dp(40), dp(40)));
        FrameLayout.LayoutParams zl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.RIGHT);
        zl.setMargins(0, 0, dp(10), dp(24));
        root.addView(zoom, zl);
        setContentView(root);

        root.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override public void onGlobalLayout() {
                if (root.getHeight() == 0) return;
                root.getViewTreeObserver().removeGlobalOnLayoutListener(this);
                map.fitRoute(dp(56));
            }
        });
        Loc.get(this, new Loc.Callback() {
            @Override public void done(Location loc) {
                if (loc != null && !isFinishing()) map.setMe(loc.getLatitude(), loc.getLongitude());
            }
        });
    }

    private ImageView button(int res, View.OnClickListener l) {
        ImageView b = Ui.icon(this, res, Ui.TEXT, 40);
        int p = dp(9);
        b.setPadding(p, p, p, p);
        GradientDrawable n = new GradientDrawable();
        n.setShape(GradientDrawable.OVAL);
        n.setColor(0xF2FFFFFF);
        n.setStroke(1, 0x33000000);
        b.setBackground(n);
        b.setClickable(true);
        b.setOnClickListener(l);
        return b;
    }

    private int dp(float v) { return Ui.dp(this, v); }
}
