package com.ccs.statisticstudio.ui.graphexport;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * The grey checkerboard image editors use to show "nothing here", drawn behind the export
 * preview so a transparent background is visibly transparent.
 */
public final class CheckerboardDrawable extends Drawable {

    private final Paint paint = new Paint();

    public CheckerboardDrawable(int cellPx) {
        int cell = Math.max(2, cellPx);
        Bitmap tile = Bitmap.createBitmap(cell * 2, cell * 2, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(tile);
        c.drawColor(0xFFFFFFFF);
        Paint dark = new Paint();
        dark.setColor(0xFFD6D6D6);
        c.drawRect(0, 0, cell, cell, dark);
        c.drawRect(cell, cell, cell * 2f, cell * 2f, dark);
        paint.setShader(new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        canvas.drawRect(getBounds(), paint);
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.OPAQUE;
    }
}
