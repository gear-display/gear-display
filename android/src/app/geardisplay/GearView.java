package app.geardisplay;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.view.View;

/** Draws the gear as large as the space allows. */
final class GearView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect digits = new Rect();
    private String text = "";
    private String[] widest = {};

    GearView(Context context) {
        super(context);
        paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setFontFeatureSettings("tnum");
    }

    /** The size follows the widest labels, so digits don't change size between shifts. */
    void show(String text, int color, boolean stale, String... widest) {
        this.text = text;
        this.widest = widest;
        paint.setColor(color);
        paint.setAlpha(stale ? 77 : 255);   // an old number must not look live
        setContentDescription(text.isEmpty() ? null : "Gear " + text);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (text.isEmpty()) return;
        paint.setTextSize(100);
        float width = paint.measureText(text);
        for (String w : widest) width = Math.max(width, paint.measureText(w));
        paint.getTextBounds("0", 0, 1, digits);
        paint.setTextSize(100 * Math.min(getWidth() * 0.94f / width, getHeight() * 0.92f / digits.height()));
        paint.getTextBounds("0", 0, 1, digits);
        canvas.drawText(text, getWidth() / 2f, getHeight() / 2f - digits.exactCenterY(), paint);
    }
}
