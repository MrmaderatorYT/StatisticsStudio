package com.ccs.statisticstudio.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.graph.GraphLayer;
import com.ccs.statisticstudio.graph.GraphRenderer;
import com.ccs.statisticstudio.graph.GraphSpec;

import org.junit.Test;

/** How on-screen graphs adapt to the density of the screen. */
public class MultiLayerChartViewTest {

    /** Height of an inline graph card, {@code R.dimen.console_graph}. */
    private static final float CARD_DP = 200f;

    @Test
    public void denseScreensDrawPixelForPixel() {
        assertEquals(1f, MultiLayerChartView.renderScale(2f), 0f);
        assertEquals(1f, MultiLayerChartView.renderScale(2.625f), 0f);
        assertEquals(1f, MultiLayerChartView.renderScale(4f), 0f);
    }

    @Test
    public void coarseScreensScaleDownInProportion() {
        assertEquals(0.5f, MultiLayerChartView.renderScale(1f), 0f);
        assertEquals(0.75f, MultiLayerChartView.renderScale(1.5f), 0f);
        assertEquals(0.375f, MultiLayerChartView.renderScale(0.75f), 0f);
    }

    @Test
    public void unknownDensityIsLeftAlone() {
        assertEquals(1f, MultiLayerChartView.renderScale(0f), 0f);
        assertEquals(1f, MultiLayerChartView.renderScale(Float.NaN), 0f);
    }

    /** At 160 dpi the card is 200 px high; the plot must take the same share of it as at 320. */
    @Test
    public void plotKeepsItsShareOfTheCardAtEveryDensity() {
        GraphLayer points = new GraphLayer(GraphLayer.Kind.SCATTER, "price", "weight");
        points.setData(new double[]{1, 2, 3}, new double[]{2, 4, 3});
        GraphSpec spec = new GraphSpec().setTitle("price vs weight").addLayer(points);

        float reference = plotShare(spec, 2f);
        assertTrue("plot takes " + reference + " of the card", reference > 0.4f);
        for (float density : new float[]{0.75f, 1f, 1.33f, 1.5f}) {
            assertEquals("density " + density, reference, plotShare(spec, density), 1e-4f);
        }
    }

    private static float plotShare(GraphSpec spec, float density) {
        float canvasHeight = CARD_DP * density / MultiLayerChartView.renderScale(density);
        return GraphRenderer.layout(spec, 1200f, canvasHeight).height / canvasHeight;
    }
}
