package com.jasper.hop;

import android.app.Application;
import android.util.Log;

import java.security.Provider;

public class HopApp extends Application {
    /** Conscrypt provider, or null if its native library failed to load. */
    static Provider conscrypt;
    static String conscryptError;

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            conscrypt = org.conscrypt.Conscrypt.newProvider();
        } catch (Throwable t) {
            conscryptError = t.toString();
            Log.e("Hop", "Conscrypt failed to load", t);
        }
    }
}
