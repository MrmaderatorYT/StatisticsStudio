package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.ccs.statisticstudio.graph.GraphExportOptions;
import com.ccs.statisticstudio.graph.GraphLayer;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphStyle;
import com.ccs.statisticstudio.graph.PngMetadata;
import com.ccs.statisticstudio.ui.graphexport.GraphImageExporter;

import org.junit.Test;
import org.junit.runner.RunWith;

/** PNG export on a real Android bitmap: transparency, background colour, size and DPI. */
@RunWith(AndroidJUnit4.class)
public class GraphImageExporterTest {

    private static GraphSpec spec() {
        GraphLayer points = new GraphLayer(GraphLayer.Kind.SCATTER, "y", "x");
        points.setData(new double[]{1, 2, 3, 4}, new double[]{2, 3, 5, 4});
        return new GraphSpec().setTitle("t").addLayer(points);
    }

    private static GraphExportOptions png(GraphStyle.Background background) {
        GraphExportOptions o = new GraphExportOptions();
        o.format = GraphExportOptions.Format.PNG;
        o.width = 640;
        o.height = 400;
        o.dpi = 300;
        o.style.background = background;
        return o;
    }

    @Test
    public void transparentPngKeepsItsAlphaChannel() {
        byte[] bytes = GraphImageExporter.encodePng(spec(), png(GraphStyle.Background.TRANSPARENT), false);
        assertEquals(PngMetadata.COLOR_TYPE_RGBA, PngMetadata.colorType(bytes));
        assertEquals(300, PngMetadata.dpi(bytes));

        Bitmap decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        assertTrue(decoded.hasAlpha());
        assertEquals(640, decoded.getWidth());
        // A corner is outside the plot frame and every label: it must be see-through.
        assertEquals(0, decoded.getPixel(1, 1) >>> 24);
    }

    @Test
    public void whitePngIsOpaque() {
        byte[] bytes = GraphImageExporter.encodePng(spec(), png(GraphStyle.Background.WHITE), true);
        Bitmap decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        assertEquals(0xFFFFFFFF, decoded.getPixel(1, 1));
    }

    @Test
    public void customBackgroundFillsTheCanvas() {
        GraphExportOptions o = png(GraphStyle.Background.CUSTOM);
        o.style.customBackground = 0xFF1A2B3C;
        Bitmap bitmap = GraphImageExporter.renderBitmap(spec(), o, false);
        assertEquals(0xFF1A2B3C, bitmap.getPixel(1, 1));
    }
}
