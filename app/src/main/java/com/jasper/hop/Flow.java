package com.jasper.hop;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Lays children left to right, wrapping onto new lines. */
final class Flow extends ViewGroup {
    private final int gapX, gapY;

    Flow(Context c) {
        super(c);
        gapX = Ui.dp(c, 4);
        gapY = Ui.dp(c, 5);
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int maxW = MeasureSpec.getSize(wSpec) - getPaddingLeft() - getPaddingRight();
        if (MeasureSpec.getMode(wSpec) == MeasureSpec.UNSPECIFIED) maxW = Integer.MAX_VALUE;
        int x = 0, y = 0, rowH = 0, widest = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            v.measure(MeasureSpec.makeMeasureSpec(Math.max(0, maxW), MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int w = v.getMeasuredWidth(), h = v.getMeasuredHeight();
            if (x > 0 && x + w > maxW) {
                x = 0;
                y += rowH + gapY;
                rowH = 0;
            }
            x += w + gapX;
            rowH = Math.max(rowH, h);
            widest = Math.max(widest, x - gapX);
        }
        int totalH = y + rowH + getPaddingTop() + getPaddingBottom();
        int totalW = MeasureSpec.getMode(wSpec) == MeasureSpec.EXACTLY
                ? MeasureSpec.getSize(wSpec) : widest + getPaddingLeft() + getPaddingRight();
        setMeasuredDimension(totalW, resolveSize(totalH, hSpec));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int maxW = r - l - getPaddingLeft() - getPaddingRight();
        int n = getChildCount();
        int i = 0, y = getPaddingTop();
        while (i < n) {
            // collect one row
            int end = i, x = 0, rowH = 0;
            while (end < n) {
                View v = getChildAt(end);
                if (v.getVisibility() != GONE) {
                    int w = v.getMeasuredWidth();
                    if (x > 0 && x + w > maxW) break;
                    x += w + gapX;
                    rowH = Math.max(rowH, v.getMeasuredHeight());
                }
                end++;
            }
            // place it, centred vertically
            x = getPaddingLeft();
            for (int j = i; j < end; j++) {
                View v = getChildAt(j);
                if (v.getVisibility() == GONE) continue;
                int w = v.getMeasuredWidth(), h = v.getMeasuredHeight();
                int top = y + (rowH - h) / 2;
                v.layout(x, top, x + w, top + h);
                x += w + gapX;
            }
            y += rowH + gapY;
            i = end;
        }
    }
}
