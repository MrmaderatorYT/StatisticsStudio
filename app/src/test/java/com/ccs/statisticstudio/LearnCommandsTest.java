package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.engine.DecisionTree;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.ModelPainters;

import org.junit.Test;

/** dtree, svm, regionplot, cluster, pca and their graphs. */
public class LearnCommandsTest extends CommandTestBase {

    private GraphSpec draw(String line) {
        clearMessages();
        context().setLastGraphSpec(null);
        run(line);
        assertNoErrors();
        GraphSpec spec = context().getLastGraphSpec();
        assertNotNull(line, spec);
        PlotCommandsTest.svg(spec);
        return spec;
    }

    private double count(String var, double value) {
        int n = 0;
        for (int i = 0; i < df().getRowCount(); i++) if (df().getColumn(var).getDouble(i) == value) n++;
        return n;
    }

    private double r(String name) {
        return context().getReturns().getR(name);
    }

    @Test
    public void treeLeavesShowPercentAndCount() {
        GraphSpec spec = draw("dtree foreign weight mpg price");
        DecisionTree tree = ((ModelPainters.Tree) spec.getPainter()).getTree();
        String svg = PlotCommandsTest.svg(spec);
        for (DecisionTree.Node leaf : tree.leaves()) {
            assertTrue(svg.contains("n = " + leaf.n));
            assertTrue(svg.contains(ModelPainters.percent(leaf.share(leaf.majority())))
                    || svg.contains(ModelPainters.percent(leaf.share(1))));
        }
        assertEquals(df().getRowCount(), r("N"), 0);
        assertEquals(tree.leaves().size(), r("N_leaves"), 0);
        assertEquals(count("foreign", 0) / df().getRowCount(), r("baseline"), 1e-12);
        assertTrue(r("accuracy") > r("baseline"));
    }

    @Test
    public void storedPredictionsAgreeWithTheAccuracy() {
        run("dtree foreign weight mpg price, generate(guess) nograph");
        double accuracy = r("accuracy");
        run("svm foreign weight mpg, generate(guess2) nograph");
        double accuracy2 = r("accuracy");
        assertNoErrors();
        for (Object[] c : new Object[][]{{"guess", accuracy}, {"guess2", accuracy2}}) {
            int right = 0;
            for (int i = 0; i < df().getRowCount(); i++) {
                if (df().getColumn((String) c[0]).getDouble(i) == df().getColumn("foreign").getDouble(i)) right++;
            }
            assertEquals((double) c[1], (double) right / df().getRowCount(), 1e-12);
        }
    }

    @Test
    public void regressionTreePredictsMeans() {
        draw("dtree price weight mpg foreign, cv(5) seed(1)");
        assertTrue(r("r2") > 0.2 && r("r2") < 1);
        assertTrue(r("cv_r2") < r("r2"));
        draw("dtree rep78 price mpg, class");
    }

    @Test
    public void crossValidationRepeatsWithTheSameSeed() {
        run("svm foreign weight mpg, cv(10) seed(7) nograph");
        double first = r("cv_accuracy");
        run("svm foreign weight mpg, cv(10) seed(7) nograph");
        assertNoErrors();
        assertEquals(first, r("cv_accuracy"), 0);
        assertTrue(first > 0.5 && first <= 1);
    }

    @Test
    public void regionsFollowEveryModel() {
        draw("svm foreign weight mpg");
        draw("svm foreign weight mpg, bw");
        // Three predictors have no single picture: regionplot says which two to draw.
        context().setLastGraphSpec(null);
        run("svm foreign weight mpg price");
        assertNull(context().getLastGraphSpec());
        draw("regionplot price mpg");
        draw("svm rep78 weight mpg, kernel(linear)");
        run("dtree foreign weight mpg, nograph");
        draw("regionplot");
        run("logit foreign weight mpg");
        draw("regionplot, bw");
        run("probit foreign weight mpg");
        draw("regionplot weight mpg");
    }

    @Test
    public void logitRegionsTurnWhereTheOddsAreEven() {
        run("logit foreign weight mpg");
        GraphSpec spec = draw("regionplot weight mpg");
        int[][] cells = ((ModelPainters.Regions) spec.getPainter()).getCells();
        // The boundary of a logit is a straight line: along a row the class changes once at most.
        for (int[] row : cells) {
            int changes = 0;
            for (int i = 1; i < row.length; i++) if (row[i] != row[i - 1]) changes++;
            assertTrue(changes <= 1);
        }
    }

    @Test
    public void clustersCanBeStoredAndCut() {
        draw("cluster kmeans price mpg weight, k(3) standardize generate(km) seed(1)");
        assertTrue(r("between_share") > 0 && r("between_share") < 1);
        draw("cluster wardslinkage price mpg weight, standardize");
        draw("cluster dendrogram, groups(4) labels(make)");
        run("cluster generate type = groups(4)");
        assertNoErrors();
        int max = 0;
        for (int i = 0; i < df().getRowCount(); i++) max = Math.max(max, (int) df().getColumn("type").getDouble(i));
        assertEquals(4, max);
        for (String l : new String[]{"averagelinkage", "completelinkage", "singlelinkage"}) {
            draw("cluster " + l + " price mpg, standardize groups(3)");
        }
    }

    @Test
    public void componentsReportShares() {
        run("pca price mpg weight length");
        assertNoErrors();
        assertEquals(4, r("trace"), 1e-9);
        assertEquals(1, r("rho"), 1e-9);
        draw("screeplot");
        draw("scoreplot, over(foreign)");
        draw("biplot");
        draw("biplot price mpg weight, over(foreign)");
        run("pca price mpg weight length, components(2) generate(pc)");
        assertNoErrors();
        assertTrue(df().hasColumn("pc1") && df().hasColumn("pc2"));
        assertFalse(df().hasColumn("pc3"));
    }

    @Test
    public void theStateDoesNotOutliveTheData() {
        run("cluster wardslinkage price mpg, nograph");
        run("pca price mpg weight");
        run("drop if foreign == 1");
        for (String line : new String[]{"cluster generate g = groups(3)", "cluster dendrogram, labels(make)",
                "scoreplot, over(foreign)"}) {
            clearMessages();
            run(line);
            assertErrorContains("the data have changed");
        }
        assertFalse(df().hasColumn("g"));
    }

    @Test
    public void mistakesAreExplained() {
        String[][] cases = {
                {"regionplot", "run one of them first"},
                {"cluster dendrogram", "no hierarchical clustering found"},
                {"screeplot", "run pca first"},
                {"dtree foreign", "syntax: dtree"},
                {"dtree nothere price", "variable nothere not found"},
                {"dtree foreign price i.foreign", "cannot predict itself"},
                {"svm price weight mpg", "distinct values"},
                {"svm foreign weight, kernel(cubic)", "kernel() must be"},
                {"svm foreign weight mpg, c(-1)", "c() must be positive"},
                {"svm rep78 weight mpg, bw", "exactly two groups"},
                {"cluster kmeans price mpg", "option k() required"},
                {"cluster kmeans price mpg, k(99)", "k() must be at most"},
                {"pca price", "syntax: pca"},
                {"dtree foreign price, generate(mpg)", "already defined"},
        };
        for (String[] c : cases) {
            clearMessages();
            context().setLastGraphSpec(null);
            run(c[0]);
            assertErrorContains(c[1]);
            assertNull(c[0], context().getLastGraphSpec());
        }
    }
}
