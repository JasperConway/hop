package com.jasper.hop;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.concurrent.Callable;

/** Top bar + scrolling content + simple background work. */
abstract class BaseActivity extends Activity {
    protected LinearLayout topBar, fixed, content;
    protected ScrollView scroll;
    protected final Handler main = new Handler(Looper.getMainLooper());
    private int generation;

    interface Done<T> {
        void ok(T result);
    }

    protected void setUp(String title, boolean back) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(Ui.dp(this, back ? 4 : 16), 0, Ui.dp(this, 4), 0);
        topBar.setMinimumHeight(Ui.dp(this, 52));
        topBar.setBackgroundColor(Ui.ACCENT);
        if (back) {
            ImageView b = iconButton(R.drawable.ic_back);
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { finish(); }
            });
            topBar.addView(b);
        }
        TextView t = Ui.text(this, title, 20, 0xFFFFFFFF, true);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(Ui.dp(this, back ? 4 : 0), 0, 0, 0);
        topBar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(topBar);

        fixed = new LinearLayout(this);
        fixed.setOrientation(LinearLayout.VERTICAL);
        fixed.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        fixed.setBackgroundColor(Ui.ACCENT);   // forms sit inside the green header

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 16));
        if (formScrolls()) {
            // small screen: let the form scroll away with the results
            LinearLayout both = new LinearLayout(this);
            both.setOrientation(LinearLayout.VERTICAL);
            both.addView(fixed);
            both.addView(content);
            scroll.addView(both);
        } else {
            root.addView(fixed);
            scroll.addView(content);
        }
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        setContentView(root);
    }

    /** True to put the fixed area inside the scroll view. */
    protected boolean formScrolls() {
        return false;
    }

    protected ImageView iconButton(int res) {
        ImageView b = Ui.icon(this, res, 0xFFFFFFFF, 44);
        int p = Ui.dp(this, 10);
        b.setPadding(p, p, p, p);
        b.setBackground(Ui.pressable(this, 0x00000000, Ui.ACCENT_PRESSED, 22));
        b.setClickable(true);
        return b;
    }

    protected ImageView addAction(int res, View.OnClickListener l) {
        ImageView b = iconButton(res);
        b.setOnClickListener(l);
        topBar.addView(b);
        return b;
    }

    protected void message(String text) {
        content.removeAllViews();
        addMessage(text);
    }

    protected void addMessage(String text) {
        TextView t = Ui.text(this, text, 15, Ui.SUB, false);
        t.setPadding(Ui.dp(this, 6), Ui.dp(this, 18), Ui.dp(this, 6), Ui.dp(this, 18));
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        content.addView(t);
    }

    /** Runs work off the main thread; only the latest request's result is shown. */
    protected <T> void load(String loadingText, final Callable<T> work, final Done<T> done) {
        final int my = ++generation;
        if (loadingText != null) message(loadingText);
        new Thread(new Runnable() {
            @Override public void run() {
                T r = null;
                Throwable err = null;
                try { r = work.call(); } catch (Throwable t) { err = t; }
                final T result = r;
                final Throwable error = err;
                main.post(new Runnable() {
                    @Override public void run() {
                        if (isFinishing() || my != generation) return;
                        if (error != null) showError(error);
                        else done.ok(result);
                    }
                });
            }
        }).start();
    }

    protected void showError(Throwable e) {
        String human;
        if (e instanceof UnknownHostException) human = "No internet. Check mobile data is on.";
        else if (e instanceof SocketTimeoutException) human = "TfL is taking too long. Try again.";
        else if (e instanceof javax.net.ssl.SSLException) human = "Secure connection to TfL failed.";
        else if (e.getMessage() != null && e.getMessage().startsWith("TfL")) human = e.getMessage();
        else human = "Something went wrong talking to TfL.";
        content.removeAllViews();
        addMessage(human);
        TextView detail = Ui.text(this, e.toString()
                + (HopApp.conscryptError != null ? "\nTLS: " + HopApp.conscryptError : ""), 11, Ui.SUB, false);
        detail.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
        detail.setGravity(Gravity.CENTER_HORIZONTAL);
        content.addView(detail);
    }

    protected void cancelLoads() {
        generation++;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
    }
}
