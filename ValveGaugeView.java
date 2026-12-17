package lk.kdu.smartshunt;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Round dial showing the valve output-shaft angle from the encoder. 0° = up, clockwise. */
public class ValveGaugeView extends View {
    private float angle = 0;        // deg, may be > 360
    private float openDeg = 90;
    private int state = 0;          // 0 closed 1 open 2 moving 3 fault
    private boolean hasData = false;

    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint zone = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint needle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hub = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final float d;

    public ValveGaugeView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(3 * d);
        ring.setColor(0xFF334155);
        zone.setStyle(Paint.Style.FILL);
        zone.setColor(0x332DD4BF);
        tick.setColor(0xFF64748B);
        tick.setStrokeWidth(1.5f * d);
        needle.setStrokeWidth(4 * d);
        needle.setStrokeCap(Paint.Cap.ROUND);
        hub.setColor(0xFFE2E8F0);
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setColor(0xFFE2E8F0);
        txt.setFakeBoldText(true);
    }

    public void set(float angleDeg, int state, float openDeg) {
        this.angle = angleDeg;
        this.state = state;
        this.openDeg = openDeg;
        this.hasData = true;
        invalidate();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int size = Math.min(w, (int) (180 * d));
        setMeasuredDimension(w, size);
    }

    @Override
    protected void onDraw(Canvas c) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float r = Math.min(cx, cy) - 8 * d;
        oval.set(cx - r, cy - r, cx + r, cy + r);

        // open zone 0..openDeg (canvas 0° is 3 o'clock, so start at -90)
        c.drawArc(oval, -90, openDeg, true, zone);
        c.drawCircle(cx, cy, r, ring);
        for (int a = 0; a < 360; a += 30) {
            double rad = Math.toRadians(a - 90);
            float len = (a % 90 == 0) ? 12 * d : 6 * d;
            c.drawLine(cx + (float) Math.cos(rad) * (r - len), cy + (float) Math.sin(rad) * (r - len),
                    cx + (float) Math.cos(rad) * r, cy + (float) Math.sin(rad) * r, tick);
        }
        int col;
        switch (state) {
            case 1: col = 0xFF22C55E; break;
            case 2: col = 0xFFF59E0B; break;
            case 3: col = 0xFFEF4444; break;
            default: col = 0xFF60A5FA;
        }
        needle.setColor(hasData ? col : 0xFF334155);
        double rad = Math.toRadians((angle % 360) - 90);
        c.drawLine(cx, cy, cx + (float) Math.cos(rad) * (r - 18 * d),
                cy + (float) Math.sin(rad) * (r - 18 * d), needle);
        c.drawCircle(cx, cy, 6 * d, hub);

        txt.setTextSize(18 * d);
        c.drawText(hasData ? String.format(java.util.Locale.US, "%.1f°", angle) : "--°",
                cx, cy + r * 0.55f, txt);
    }
}
