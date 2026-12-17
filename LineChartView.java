package lk.kdu.smartshunt;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Minimal live line chart (ring buffer, several series, optional "normal" band). */
public class LineChartView extends View {
    private final int maxPoints;
    private final float[][] data;
    private final int[] colors;
    private int size = 0, head = 0;
    private float bandLow = Float.NaN, bandHigh = Float.NaN;
    private boolean minZero = false;

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint band = new Paint();
    private final Path path = new Path();
    private final float d;

    public LineChartView(Context c, int maxPoints, int... colors) {
        super(c);
        this.maxPoints = maxPoints;
        this.colors = colors;
        this.data = new float[colors.length][maxPoints];
        d = c.getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND);
        grid.setColor(0xFF1F2B44);
        grid.setStrokeWidth(d);
        text.setColor(0xFF8B9AB3);
        text.setTextSize(10 * d);
        band.setColor(0x2622C55E);
    }

    public void setBand(float low, float high) { bandLow = low; bandHigh = high; invalidate(); }

    public void setMinZero(boolean z) { minZero = z; }

    public void add(float... values) {
        for (int s = 0; s < data.length && s < values.length; s++) data[s][head] = values[s];
        head = (head + 1) % maxPoints;
        if (size < maxPoints) size++;
        invalidate();
    }

    public void clear() { size = 0; head = 0; invalidate(); }

    private float at(int s, int i) {           // i = 0 oldest .. size-1 newest
        int start = (head - size + maxPoints) % maxPoints;
        return data[s][(start + i) % maxPoints];
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float L = 36 * d, R = 6 * d, T = 6 * d, B = 6 * d;
        float pw = w - L - R, ph = h - T - B;
        if (size == 0) {
            c.drawText("waiting for data…", L, h / 2, text);
            return;
        }
        float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
        for (int s = 0; s < data.length; s++)
            for (int i = 0; i < size; i++) { float v = at(s, i); min = Math.min(min, v); max = Math.max(max, v); }
        if (!Float.isNaN(bandLow)) { min = Math.min(min, bandLow); max = Math.max(max, bandHigh); }
        if (minZero) min = Math.min(0, min);
        float pad = (max - min) * 0.1f;
        if (pad == 0) pad = 1;
        min -= pad; max += pad;
        final float fmin = min, frange = max - min;

        if (!Float.isNaN(bandLow)) {
            float y1 = T + ph - (bandHigh - fmin) / frange * ph;
            float y0 = T + ph - (bandLow - fmin) / frange * ph;
            c.drawRect(L, y1, w - R, y0, band);
        }
        for (int k = 0; k <= 4; k++) {
            float v = fmin + frange * k / 4f;
            float y = T + ph - (v - fmin) / frange * ph;
            c.drawLine(L, y, w - R, y, grid);
            c.drawText(String.format(java.util.Locale.US, "%.1f", v), 2 * d, y + 3 * d, text);
        }
        for (int s = 0; s < data.length; s++) {
            line.setColor(colors[s]);
            line.setStrokeWidth((s == data.length - 1 && data.length > 1 ? 2.5f : 1.8f) * d);
            path.reset();
            int off = maxPoints - size;
            for (int i = 0; i < size; i++) {
                float x = L + (i + off) / (float) (maxPoints - 1) * pw;
                float y = T + ph - (at(s, i) - fmin) / frange * ph;
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            c.drawPath(path, line);
        }
    }
}
