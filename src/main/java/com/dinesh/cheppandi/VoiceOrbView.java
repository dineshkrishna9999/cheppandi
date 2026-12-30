package com.dinesh.cheppandi;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/** The round light that shows whether the TV listens or speaks. It grows with the person's voice. */
public final class VoiceOrbView extends View {

    private static final float REST = 0.45f;
    private static final float BREATH = 0.03f;
    private static final float BREATH_MS = 600f;
    private static final float SMOOTH = 0.2f;
    private static final int GLOW_ALPHA = 60;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private volatile float level;
    private float shown;

    public VoiceOrbView(Context context, AttributeSet attributes) {
        super(context, attributes);
    }

    void setColor(int color) {
        paint.setColor(color);
        invalidate();
    }

    /** Can be called from any thread. */
    void setLevel(float level) {
        this.level = level;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        shown += (level - shown) * SMOOTH;
        float breath = (float) Math.sin(getDrawingTime() / BREATH_MS) * BREATH;
        float centre = getWidth() / 2f;
        float radius = centre * (REST + breath);
        paint.setAlpha(GLOW_ALPHA);
        canvas.drawCircle(centre, centre, radius + (centre - radius) * Math.max(0.3f, shown), paint);
        paint.setAlpha(255);
        canvas.drawCircle(centre, centre, radius, paint);
        postInvalidateOnAnimation();
    }
}
