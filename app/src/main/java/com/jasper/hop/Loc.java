package com.jasper.hop;

import android.content.Context;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/** One-shot location: a recent fix if there is one, else waits up to 20s. */
final class Loc {
    interface Callback {
        /** loc is null if nothing could be found. */
        void done(Location loc);
    }

    private static final long FRESH_MS = 2 * 60 * 1000;

    static void get(Context c, final Callback cb) {
        final LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) { cb.done(null); return; }

        Location best = null;
        for (String p : lm.getAllProviders()) {
            Location l;
            try { l = lm.getLastKnownLocation(p); } catch (Exception e) { l = null; }
            if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
        }
        if (best != null && System.currentTimeMillis() - best.getTime() < FRESH_MS) {
            cb.done(best);
            return;
        }

        final Location fallback = best;
        final Handler h = new Handler(Looper.getMainLooper());
        final boolean[] finished = {false};
        final LocationListener[] holder = new LocationListener[1];
        final Runnable timeout = new Runnable() {
            @Override public void run() {
                if (finished[0]) return;
                finished[0] = true;
                try { lm.removeUpdates(holder[0]); } catch (Exception ignored) {}
                cb.done(fallback);
            }
        };
        holder[0] = new LocationListener() {
            @Override public void onLocationChanged(Location l) {
                if (finished[0]) return;
                finished[0] = true;
                h.removeCallbacks(timeout);
                try { lm.removeUpdates(this); } catch (Exception ignored) {}
                cb.done(l);
            }
            @Override public void onStatusChanged(String p, int s, Bundle b) {}
            @Override public void onProviderEnabled(String p) {}
            @Override public void onProviderDisabled(String p) {}
        };

        boolean any = false;
        for (String p : new String[]{LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER}) {
            try {
                if (lm.isProviderEnabled(p)) {
                    lm.requestLocationUpdates(p, 0, 0, holder[0], Looper.getMainLooper());
                    any = true;
                }
            } catch (Exception ignored) {}
        }
        if (!any) { cb.done(fallback); return; }
        h.postDelayed(timeout, 20000);
    }

    static boolean enabled(Context c) {
        LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return false;
        try {
            return lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
                    || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        } catch (Exception e) {
            return false;
        }
    }

    private Loc() {}
}
