package com.ccs.statisticstudio.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class StatChartView extends View {
    private String plotType = "scatter"; // "scatter", "histogram", "line", "box"
    private String xLabel = "X";
    private String yLabel = "Y";
    private String title = "";

    private List<Double> xData = new ArrayList<>();
    private List<Double> yData = new ArrayList<>();

    private boolean hasFitLine = false;
    private double fitSlope = 0.0;
    private double fitIntercept = 0.0;

    private Paint axisPaint;
    private Paint gridPaint;
    private Paint textPaint;
    private Paint titlePaint;
    private Paint pointPaint;
    private Paint linePaint;
    private Paint barPaint;
    private Paint barStrokePaint;
    private Paint boxPaint;
    private Paint boxStrokePaint;
    private Paint medianPaint;
    private Paint outlierPaint;

    // Pinch-to-zoom & Pan
    private ScaleGestureDetector scaleDetector;
    private float scaleFactor = 1.0f;
    private float lastTouchX, lastTouchY;
    private float posX = 0f, posY = 0f;
    private boolean isDragging = false;

    public StatChartView(Context context) {
        super(context);
        init(context);
    }

    public StatChartView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        boolean dark = com.ccs.statisticstudio.theme.ThemeManager.isDarkMode(context);

        axisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        axisPaint.setColor(dark ? Color.parseColor("#8C9199") : Color.parseColor("#718096"));
        axisPaint.setStrokeWidth(3f);

        gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        gridPaint.setColor(dark ? Color.parseColor("#272A2F") : Color.parseColor("#E2E8F0"));
        gridPaint.setStrokeWidth(1.5f);
        gridPaint.setPathEffect(new DashPathEffect(new float[]{8, 8}, 0));

        textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(dark ? Color.parseColor("#C4C6D0") : Color.parseColor("#4A5568"));
        textPaint.setTextSize(26f);

        titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        titlePaint.setColor(dark ? Color.parseColor("#E2E2E9") : Color.parseColor("#1A202C"));
        titlePaint.setTextSize(34f);
        titlePaint.setFakeBoldText(true);
        titlePaint.setTextAlign(Paint.Align.CENTER);

        pointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        pointPaint.setColor(dark ? Color.parseColor("#7FCFFF") : Color.parseColor("#0B57D0")); // M3 primary/secondary
        pointPaint.setStyle(Paint.Style.FILL);

        linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        linePaint.setColor(dark ? Color.parseColor("#F2B8B5") : Color.parseColor("#E53E3E")); // fit line
        linePaint.setStrokeWidth(4f);
        linePaint.setStyle(Paint.Style.STROKE);

        barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        barPaint.setColor(dark ? Color.parseColor("#004B70") : Color.parseColor("#C2E7FF"));
        barPaint.setStyle(Paint.Style.FILL);

        barStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        barStrokePaint.setColor(dark ? Color.parseColor("#7FCFFF") : Color.parseColor("#00639B"));
        barStrokePaint.setStrokeWidth(2f);
        barStrokePaint.setStyle(Paint.Style.STROKE);

        boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        boxPaint.setColor(dark ? Color.parseColor("#0842A0") : Color.parseColor("#D3E3FD"));
        boxPaint.setStyle(Paint.Style.FILL);

        boxStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        boxStrokePaint.setColor(dark ? Color.parseColor("#A8C7FA") : Color.parseColor("#0B57D0"));
        boxStrokePaint.setStrokeWidth(3f);
        boxStrokePaint.setStyle(Paint.Style.STROKE);

        medianPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        medianPaint.setColor(dark ? Color.parseColor("#F8D067") : Color.parseColor("#B26B00")); // Median line
        medianPaint.setStrokeWidth(4f);

        outlierPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        outlierPaint.setColor(dark ? Color.parseColor("#F2B8B5") : Color.parseColor("#BA1A1A")); // Outlier
        outlierPaint.setStrokeWidth(2.5f);
        outlierPaint.setStyle(Paint.Style.STROKE);

        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                scaleFactor *= detector.getScaleFactor();
                scaleFactor = Math.max(0.7f, Math.min(scaleFactor, 4.0f));
                invalidate();
                return true;
            }
        });
    }

    public void setScatterData(String xVar, String yVar, List<Double> x, List<Double> y,
                               boolean withFit, double slope, double intercept) {
        this.plotType = "scatter";
        this.xLabel = xVar;
        this.yLabel = yVar;
        this.title = yVar + " vs " + xVar;
        this.xData = new ArrayList<>(x);
        this.yData = new ArrayList<>(y);
        this.hasFitLine = withFit;
        this.fitSlope = slope;
        this.fitIntercept = intercept;
        resetTransform();
        invalidate();
    }

    public void setHistogramData(String varName, List<Double> data) {
        this.plotType = "histogram";
        this.xLabel = varName;
        this.yLabel = "Frequency";
        this.title = "Distribution of " + varName;
        this.xData = new ArrayList<>(data);
        this.yData.clear();
        this.hasFitLine = false;
        resetTransform();
        invalidate();
    }

    public void setLineData(String xVar, String yVar, List<Double> x, List<Double> y) {
        this.plotType = "line";
        this.xLabel = xVar;
        this.yLabel = yVar;
        this.title = yVar + " over " + xVar;
        this.xData = new ArrayList<>(x);
        this.yData = new ArrayList<>(y);
        this.hasFitLine = false;
        resetTransform();
        invalidate();
    }

    public void setBoxData(String varName, List<Double> data) {
        this.plotType = "box";
        this.xLabel = varName;
        this.yLabel = varName;
        this.title = "Box Plot: " + varName;
        this.xData = new ArrayList<>(data);
        this.yData.clear();
        this.hasFitLine = false;
        resetTransform();
        invalidate();
    }

    private void resetTransform() {
        scaleFactor = 1.0f;
        posX = 0f;
        posY = 0f;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                isDragging = true;
                break;
            case MotionEvent.ACTION_MOVE:
                if (isDragging && !scaleDetector.isInProgress()) {
                    float dx = event.getX() - lastTouchX;
                    float dy = event.getY() - lastTouchY;
                    posX += dx;
                    posY += dy;
                    lastTouchX = event.getX();
                    lastTouchY = event.getY();
                    invalidate();
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                isDragging = false;
                break;
        }
        return true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        canvas.save();
        canvas.translate(posX, posY);
        canvas.scale(scaleFactor, scaleFactor, w / 2f, h / 2f);

        float marginLeft = 100f;
        float marginRight = 40f;
        float marginTop = 80f;
        float marginBottom = 90f;

        float plotW = w - marginLeft - marginRight;
        float plotH = h - marginTop - marginBottom;
        if (plotW <= 0 || plotH <= 0) {
            canvas.restore();
            return;
        }

        if (!title.isEmpty()) {
            canvas.drawText(title, w / 2f, marginTop - 30f, titlePaint);
        }

        if (plotType.equals("histogram")) {
            drawHistogram(canvas, marginLeft, marginTop, plotW, plotH);
        } else if (plotType.equals("box")) {
            drawBoxPlot(canvas, marginLeft, marginTop, plotW, plotH);
        } else {
            drawScatterOrLine(canvas, marginLeft, marginTop, plotW, plotH);
        }

        canvas.restore();
    }

    private void drawScatterOrLine(Canvas canvas, float left, float top, float width, float height) {
        if (xData.isEmpty() || yData.isEmpty()) return;

        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
        double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;

        for (int i = 0; i < xData.size() && i < yData.size(); i++) {
            double x = xData.get(i);
            double y = yData.get(i);
            if (!Double.isNaN(x) && !Double.isNaN(y)) {
                if (x < minX) minX = x;
                if (x > maxX) maxX = x;
                if (y < minY) minY = y;
                if (y > maxY) maxY = y;
            }
        }

        if (minX >= maxX) { minX -= 1; maxX += 1; }
        if (minY >= maxY) { minY -= 1; maxY += 1; }

        double padX = (maxX - minX) * 0.08;
        double padY = (maxY - minY) * 0.08;
        minX -= padX; maxX += padX;
        minY -= padY; maxY += padY;

        drawAxesAndGrid(canvas, left, top, width, height, minX, maxX, minY, maxY);

        if (plotType.equals("line")) {
            Path path = new Path();
            boolean first = true;
            for (int i = 0; i < xData.size() && i < yData.size(); i++) {
                double x = xData.get(i);
                double y = yData.get(i);
                if (!Double.isNaN(x) && !Double.isNaN(y)) {
                    float px = (float) (left + (x - minX) / (maxX - minX) * width);
                    float py = (float) (top + height - (y - minY) / (maxY - minY) * height);
                    if (first) {
                        path.moveTo(px, py);
                        first = false;
                    } else {
                        path.lineTo(px, py);
                    }
                    canvas.drawCircle(px, py, 6f, pointPaint);
                }
            }
            canvas.drawPath(path, linePaint);
        } else {
            // Scatter
            for (int i = 0; i < xData.size() && i < yData.size(); i++) {
                double x = xData.get(i);
                double y = yData.get(i);
                if (!Double.isNaN(x) && !Double.isNaN(y)) {
                    float px = (float) (left + (x - minX) / (maxX - minX) * width);
                    float py = (float) (top + height - (y - minY) / (maxY - minY) * height);
                    canvas.drawCircle(px, py, 7f, pointPaint);
                }
            }

            // OLS fit line
            if (hasFitLine) {
                double x1 = minX + padX;
                double y1 = fitSlope * x1 + fitIntercept;
                double x2 = maxX - padX;
                double y2 = fitSlope * x2 + fitIntercept;

                float px1 = (float) (left + (x1 - minX) / (maxX - minX) * width);
                float py1 = (float) (top + height - (y1 - minY) / (maxY - minY) * height);
                float px2 = (float) (left + (x2 - minX) / (maxX - minX) * width);
                float py2 = (float) (top + height - (y2 - minY) / (maxY - minY) * height);

                canvas.drawLine(px1, py1, px2, py2, linePaint);
            }
        }
    }

    private void drawHistogram(Canvas canvas, float left, float top, float width, float height) {
        if (xData.isEmpty()) return;

        List<Double> valid = new ArrayList<>();
        for (double d : xData) {
            if (!Double.isNaN(d)) valid.add(d);
        }
        if (valid.isEmpty()) return;

        Collections.sort(valid);
        double minX = valid.get(0);
        double maxX = valid.get(valid.size() - 1);
        if (minX >= maxX) { minX -= 1; maxX += 1; }

        int nBins = 10;
        double binWidth = (maxX - minX) / nBins;
        int[] counts = new int[nBins];

        for (double d : valid) {
            int b = (int) Math.floor((d - minX) / binWidth);
            if (b >= nBins) b = nBins - 1;
            if (b < 0) b = 0;
            counts[b]++;
        }

        int maxFreq = 0;
        for (int c : counts) {
            if (c > maxFreq) maxFreq = c;
        }
        maxFreq = (int) Math.ceil(maxFreq * 1.15);
        if (maxFreq == 0) maxFreq = 1;

        drawAxesAndGrid(canvas, left, top, width, height, minX, maxX, 0, maxFreq);

        float barW = width / nBins;
        for (int i = 0; i < nBins; i++) {
            float bx = left + i * barW;
            float bh = (float) counts[i] / maxFreq * height;
            float by = top + height - bh;
            RectF rect = new RectF(bx + 2, by, bx + barW - 2, top + height);
            canvas.drawRect(rect, barPaint);
            canvas.drawRect(rect, barStrokePaint);

            if (counts[i] > 0) {
                textPaint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(String.valueOf(counts[i]), bx + barW / 2f, by - 6, textPaint);
            }
        }
    }

    private void drawBoxPlot(Canvas canvas, float left, float top, float width, float height) {
        if (xData.isEmpty()) return;

        List<Double> valid = new ArrayList<>();
        for (double d : xData) {
            if (!Double.isNaN(d)) valid.add(d);
        }
        if (valid.size() < 4) return;

        Collections.sort(valid);
        int n = valid.size();
        double min = valid.get(0);
        double max = valid.get(n - 1);

        double p25 = valid.get((int) (0.25 * (n - 1)));
        double p50 = valid.get((int) (0.50 * (n - 1)));
        double p75 = valid.get((int) (0.75 * (n - 1)));
        double iqr = p75 - p25;

        double lowerFence = p25 - 1.5 * iqr;
        double upperFence = p75 + 1.5 * iqr;

        double lowerWhisker = p25;
        for (double v : valid) {
            if (v >= lowerFence) {
                lowerWhisker = v;
                break;
            }
        }

        double upperWhisker = p75;
        for (int i = n - 1; i >= 0; i--) {
            if (valid.get(i) <= upperFence) {
                upperWhisker = valid.get(i);
                break;
            }
        }

        double pad = (max - min) * 0.1;
        double plotMin = min - pad;
        double plotMax = max + pad;

        drawAxesAndGrid(canvas, left, top, width, height, 0, 1, plotMin, plotMax);

        float centerX = left + width / 2f;
        float boxWidth = Math.min(width * 0.4f, 160f);

        autoY(plotMin, plotMax, top, height);

        float yP25 = toY(p25, plotMin, plotMax, top, height);
        float yP50 = toY(p50, plotMin, plotMax, top, height);
        float yP75 = toY(p75, plotMin, plotMax, top, height);
        float yLowW = toY(lowerWhisker, plotMin, plotMax, top, height);
        float yUppW = toY(upperWhisker, plotMin, plotMax, top, height);

        // Draw whiskers
        canvas.drawLine(centerX, yP75, centerX, yUppW, axisPaint);
        canvas.drawLine(centerX - boxWidth / 4f, yUppW, centerX + boxWidth / 4f, yUppW, axisPaint);

        canvas.drawLine(centerX, yP25, centerX, yLowW, axisPaint);
        canvas.drawLine(centerX - boxWidth / 4f, yLowW, centerX + boxWidth / 4f, yLowW, axisPaint);

        // Draw Box (p25 to p75)
        RectF boxRect = new RectF(centerX - boxWidth / 2f, yP75, centerX + boxWidth / 2f, yP25);
        canvas.drawRect(boxRect, boxPaint);
        canvas.drawRect(boxRect, boxStrokePaint);

        // Draw Median line
        canvas.drawLine(centerX - boxWidth / 2f, yP50, centerX + boxWidth / 2f, yP50, medianPaint);

        // Draw Outliers
        for (double v : valid) {
            if (v < lowerWhisker || v > upperWhisker) {
                float oy = toY(v, plotMin, plotMax, top, height);
                canvas.drawCircle(centerX, oy, 8f, outlierPaint);
            }
        }
    }

    private void autoY(double min, double max, float top, float height) {}

    private float toY(double val, double min, double max, float top, float height) {
        return (float) (top + height - (val - min) / (max - min) * height);
    }

    private void drawAxesAndGrid(Canvas canvas, float left, float top, float width, float height,
                                 double minX, double maxX, double minY, double maxY) {
        canvas.drawRect(left, top, left + width, top + height, axisPaint);

        int ticks = 4;
        textPaint.setTextAlign(Paint.Align.RIGHT);

        for (int i = 0; i <= ticks; i++) {
            float yRatio = (float) i / ticks;
            float yPos = top + height - yRatio * height;
            double yVal = minY + yRatio * (maxY - minY);

            if (i > 0 && i < ticks) {
                canvas.drawLine(left, yPos, left + width, yPos, gridPaint);
            }
            canvas.drawText(formatTick(yVal), left - 10, yPos + 8, textPaint);
        }

        textPaint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i <= ticks; i++) {
            float xRatio = (float) i / ticks;
            float xPos = left + xRatio * width;
            double xVal = minX + xRatio * (maxX - minX);

            if (i > 0 && i < ticks) {
                canvas.drawLine(xPos, top, xPos, top + height, gridPaint);
            }
            canvas.drawText(formatTick(xVal), xPos, top + height + 36, textPaint);
        }

        titlePaint.setTextSize(26f);
        canvas.drawText(xLabel, left + width / 2f, top + height + 72, titlePaint);

        canvas.save();
        canvas.rotate(-90, left - 60, top + height / 2f);
        canvas.drawText(yLabel, left - 60, top + height / 2f, titlePaint);
        canvas.restore();
    }

    public Bitmap captureBitmap() {
        Bitmap bitmap = Bitmap.createBitmap(getWidth(), getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        draw(canvas);
        return bitmap;
    }

    private String formatTick(double val) {
        if (Math.abs(val) >= 1000) {
            return String.format(Locale.US, "%.0f", val);
        } else if (Math.abs(val) >= 1) {
            return String.format(Locale.US, "%.1f", val);
        } else {
            return String.format(Locale.US, "%.2f", val);
        }
    }
}
