package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.AdvancedHelpUk;
import com.ccs.statisticstudio.engine.Imputation;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/** Filling missing values several times and combining the results. */
public class ImputationTest extends CommandTestBase {

    @Before
    public void clinic() throws Exception {
        context().setActiveDataFrame(loadSample("clinic"));
        clearMessages();
    }

    @After
    public void resetLanguage() {
        AdvancedHelpUk.setLocaleSource(null);
    }

    /** Rubin's rules by hand: estimates 1, 2, 3 with variance 0.5 each. */
    @Test
    public void poolsByRubinsRules() {
        Imputation.Pooled p = Imputation.pool(
                List.of(new double[]{1}, new double[]{2}, new double[]{3}),
                List.of(new double[][]{{0.5}}, new double[][]{{0.5}}, new double[][]{{0.5}}), Double.POSITIVE_INFINITY);
        assertEquals(2, p.estimate[0], 1e-12);
        double total = 0.5 + 4.0 / 3;
        assertEquals(Math.sqrt(total), p.stdError[0], 1e-12);
        double share = 4.0 / 3 / total;
        assertEquals(2 / (share * share), p.df[0], 1e-9);
        assertEquals(4.0 / 3 / 0.5, p.increase[0], 1e-12);
        Imputation.Pooled same = Imputation.pool(List.of(new double[]{1}, new double[]{1}),
                List.of(new double[][]{{0.5}}, new double[][]{{0.5}}), 50);
        assertEquals(0, same.lost[0], 0);
        assertEquals(51.0 / 53 * 50, same.df[0], 1e-9);
    }

    /** Values go missing where x is large: the complete rows mislead, the filled ones do not. */
    @Test
    public void correctsWhatDroppingRowsDistorts() {
        Random r = new Random(3);
        int n = 1500;
        double[] x = new double[n];
        double[] y = new double[n];
        double truth = 0;
        double seen = 0;
        int count = 0;
        for (int i = 0; i < n; i++) {
            x[i] = r.nextGaussian();
            y[i] = 10 + 3 * x[i] + r.nextGaussian();
            truth += y[i] / n;
            if (x[i] > 0.2 && r.nextDouble() < 0.8) {
                y[i] = Double.NaN;
            } else {
                seen += y[i];
                count++;
            }
        }
        for (Imputation.Method method : new Imputation.Method[]{Imputation.Method.REGRESS, Imputation.Method.PMM}) {
            List<Imputation.Target> targets = List.of(new Imputation.Target("y", method, y));
            Imputation engine = new Imputation(targets, new double[][]{x}, 5, 9, () -> { });
            double mean = 0;
            for (int m = 0; m < 10; m++) mean += Arrays.stream(engine.draw(targets, 1)[0]).average().orElse(0) / 10;
            assertTrue(Math.abs(seen / count - truth) > 0.7);
            assertEquals(method.name(), truth, mean, 0.15);
        }
    }

    @Test
    public void wholeWorkflow() {
        run("mi set mlong");
        run("mi register imputed bp_after smoker marker");
        run("mi impute chained (regress) bp_after (logit) smoker (pmm) marker = age drug bp_before relapse, add(12) rseed(7)");
        assertNoErrors();
        assertTrue(allOutput(), allOutput().contains("by chained equations"));
        // The data keep their gaps.
        run("misstable summarize bp_after");
        assertTrue(context().getReturns().getR("N_complete") < 240);
        run("regress bp_after drug age");
        double rows = context().getReturns().getE("N");
        clearMessages();
        run("mi estimate: regress bp_after drug age");
        assertNoErrors();
        assertTrue(allOutput(), allOutput().contains("Multiple-imputation estimates: regress"));
        assertTrue(context().getReturns().getE("N") > rows);
        assertEquals(12, context().getReturns().getE("M_mi"), 0);
        assertTrue(context().getReturns().getE("fmi_max") > 0);
        run("mi estimate: logit relapse drug smoker marker");
        run("mi estimate: stcox drug");
        assertErrorContains("in imputation 1");
        clearMessages();
        run("mi describe");
        assertTrue(allOutput().contains("smoker"));
        assertNoErrors();
    }

    @Test
    public void sameSeedSameAnswer() {
        double[] b = new double[3];
        for (int i = 0; i < 3; i++) {
            run("mi impute chained bp_after marker = age drug, add(5) replace rseed(" + (i == 2 ? 2 : 1) + ")");
            run("mi estimate: regress bp_after marker drug");
            b[i] = context().getReturns().getE("b_marker");
        }
        assertNoErrors();
        assertEquals(b[0], b[1], 0);
        assertTrue(b[0] != b[2]);
    }

    /** Sorting and dropping rows must not move an imputed value to another patient. */
    @Test
    public void survivesSorting() {
        run("mi impute pmm marker age drug, add(3)");
        run("mi estimate: regress marker age bp_before");
        double b = context().getReturns().getE("b_age");
        run("gsort -age");
        run("mi estimate: regress marker age bp_before");
        assertEquals(b, context().getReturns().getE("b_age"), 1e-9);
        run("mi extract 2, clear");
        run("count if missing(marker)");
        assertNoErrors();
        assertEquals(0, context().getReturns().getR("N"), 0);
        assertFalse(df().hasColumn("_mi_id"));
    }

    /** A logit draw must be 0 or 1, and matching borrows only values that were seen. */
    @Test
    public void imputedValuesArePossible() throws Exception {
        java.util.Set<Double> seen = new java.util.HashSet<>();
        for (int i = 0; i < df().getRowCount(); i++) seen.add(df().getColumn("marker").getDouble(i));
        run("mi impute chained smoker marker = age, add(2)");
        run("mi extract 1, clear");
        assertNoErrors();
        for (int i = 0; i < df().getRowCount(); i++) {
            double s = df().getColumn("smoker").getDouble(i);
            assertTrue(s == 0 || s == 1);
            assertTrue(seen.contains(df().getColumn("marker").getDouble(i)));
        }
    }

    @Test
    public void explainsTheFilling() {
        run("mi impute chained bp_after marker = age drug, add(5)");
        run("mi estimate: regress bp_after drug marker");
        run("explain");
        assertTrue(allOutput().replaceAll("\\s+", " ").contains("Missing values were filled 5 times"));
        AdvancedHelpUk.setLocaleSource(() -> new Locale("uk"));
        run("explain");
        assertTrue(allOutput().replaceAll("\\s+", " ").contains("Пропуски заповнено 5 разів"));
        assertNoErrors();
    }

    @Test
    public void refusesNonsense() {
        run("mi estimate: regress bp_after drug");
        assertErrorContains("imputations not found");
        clearMessages();
        run("mi impute logit bp_after age, add(3)");
        assertErrorContains("must be 0 or 1");
        clearMessages();
        run("mi impute pmm marker age, add(3)");
        run("mi estimate: summarize marker");
        assertErrorContains("does not fit a model");
        clearMessages();
        run("mi estimate: regress marker nosuch");
        assertErrorContains("not found");
        clearMessages();
        run("mi extract 1");
        assertErrorContains("clear");
    }
}
