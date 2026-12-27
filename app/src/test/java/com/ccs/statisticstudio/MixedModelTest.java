package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.AdvancedHelpUk;
import com.ccs.statisticstudio.engine.LinAlg;
import com.ccs.statisticstudio.engine.MixedModel;
import com.ccs.statisticstudio.engine.MixedModel.Covariance;

import org.junit.After;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/** The mixed model against formulas worked out another way, and the command around it. */
public class MixedModelTest extends CommandTestBase {

    @After
    public void resetLanguage() {
        AdvancedHelpUk.setLocaleSource(null);
    }

    private static final Runnable NO_CHECK = () -> { };

    private static double[] ones(int n) {
        double[] v = new double[n];
        Arrays.fill(v, 1);
        return v;
    }

    /** In a balanced one-way layout the REML estimates are the classical mean squares. */
    @Test
    public void balancedLayoutHasClosedForm() {
        Random r = new Random(4);
        int groups = 12;
        int per = 5;
        int n = groups * per;
        double[] y = new double[n];
        int[] g = new int[n];
        for (int j = 0; j < groups; j++) {
            double u = 2 * r.nextGaussian();
            for (int i = 0; i < per; i++) {
                g[j * per + i] = j;
                y[j * per + i] = 10 + u + r.nextGaussian();
            }
        }
        double grand = Arrays.stream(y).average().orElse(0);
        double between = 0;
        double within = 0;
        double[] means = new double[groups];
        for (int j = 0; j < groups; j++) {
            for (int i = 0; i < per; i++) means[j] += y[j * per + i] / per;
            between += per * (means[j] - grand) * (means[j] - grand);
            for (int i = 0; i < per; i++) within += Math.pow(y[j * per + i] - means[j], 2);
        }
        double msb = between / (groups - 1);
        double msw = within / (n - groups);
        MixedModel m = MixedModel.fit(y, new double[][]{ones(n)},
                List.of(new MixedModel.Level(g, groups, new double[][]{ones(n)}, Covariance.INDEPENDENT)), true, NO_CHECK);
        assertTrue(m.converged);
        assertEquals(msw, m.sigma2, 1e-5 * msw);
        assertEquals((msb - msw) / per, m.g[0][0][0], 1e-5 * msb);
        assertEquals(grand, m.beta[0], 1e-9);
        assertEquals(Math.sqrt(msb / n), Math.sqrt(m.betaCovariance[0][0]), 1e-6);
        // Var(MSW) = 2 sigma^4 / df gives the textbook standard error.
        assertEquals(msw * Math.sqrt(2.0 / (n - groups)), m.sigma2StdError, 2e-3 * msw);
        assertEquals(Math.sqrt(2 * msb * msb / (groups - 1) + 2 * msw * msw / (n - groups)) / per,
                m.gStdError[0][0][0], 3e-3 * msb);
        double shrink = (msb - msw) / msb;
        assertEquals(shrink * (means[3] - grand), m.effects[0][3][0], 1e-5);

        MixedModel ml = MixedModel.fit(y, new double[][]{ones(n)},
                List.of(new MixedModel.Level(g, groups, new double[][]{ones(n)}, Covariance.INDEPENDENT)), false, NO_CHECK);
        assertEquals(msw, ml.sigma2, 1e-5 * msw);
        assertEquals((between / groups - msw) / per, ml.g[0][0][0], 1e-5 * msb);
    }

    /** Minus twice the log-likelihood written out with the full covariance matrix of y. */
    private static double dense(double[] y, double[][] x, double[][] v, boolean reml) {
        int n = y.length;
        int p = x.length;
        double[][] inv = LinAlg.invert(v);
        double[][] xx = new double[p][p];
        double[] xy = new double[p];
        for (int a = 0; a < p; a++) {
            double[] vx = LinAlg.multiply(inv, x[a]);
            for (int i = 0; i < n; i++) {
                xy[a] += vx[i] * y[i];
                for (int b = 0; b < p; b++) xx[a][b] += vx[i] * x[b][i];
            }
        }
        double[] beta = LinAlg.multiply(LinAlg.invert(xx), xy);
        double[] e = y.clone();
        for (int i = 0; i < n; i++) for (int a = 0; a < p; a++) e[i] -= beta[a] * x[a][i];
        double value = LinAlg.quadraticForm(e, inv) + logDet(v);
        return reml ? value + (n - p) * Math.log(2 * Math.PI) + logDet(xx) : value + n * Math.log(2 * Math.PI);
    }

    private static double logDet(double[][] a) {
        int n = a.length;
        double[][] m = new double[n][];
        for (int i = 0; i < n; i++) m[i] = a[i].clone();
        double s = 0;
        for (int k = 0; k < n; k++) {
            s += Math.log(m[k][k]);
            for (int i = k + 1; i < n; i++) {
                double f = m[i][k] / m[k][k];
                for (int j = k; j < n; j++) m[i][j] -= f * m[k][j];
            }
        }
        return s;
    }

    /** Random slopes with a free correlation: the value is right and no nearby matrix does better. */
    @Test
    public void slopesReachTheTopOfTheLikelihood() {
        Random r = new Random(8);
        int groups = 14;
        int per = 6;
        int n = groups * per;
        double[] y = new double[n];
        double[] t = new double[n];
        int[] g = new int[n];
        for (int j = 0; j < groups; j++) {
            double a = 3 * r.nextGaussian();
            double b = 0.5 * a / 3 + 0.8 * r.nextGaussian();
            for (int i = 0; i < per; i++) {
                int k = j * per + i;
                g[k] = j;
                t[k] = 20 + i;
                y[k] = 5 + a + (1 + b) * i + r.nextGaussian();
            }
        }
        double[][] x = {t, ones(n)};
        for (boolean reml : new boolean[]{false, true}) {
            MixedModel m = MixedModel.fit(y, x,
                    List.of(new MixedModel.Level(g, groups, new double[][]{t, ones(n)}, Covariance.UNSTRUCTURED)), reml, NO_CHECK);
            assertTrue(m.converged);
            double best = dense(y, x, covariance(g, t, m.g[0], m.sigma2), reml);
            assertEquals(best, -2 * m.logLik, 1e-5);
            for (int c = 0; c < 4; c++) {
                for (double f : new double[]{0.97, 1.03}) {
                    double[][] d = {m.g[0][0].clone(), m.g[0][1].clone()};
                    double s2 = m.sigma2;
                    if (c == 0) d[0][0] *= f;
                    else if (c == 1) d[1][1] *= f;
                    else if (c == 2) d[0][1] = d[1][0] = d[0][1] * (f > 1 ? 1.002 : 0.998);
                    else s2 *= f;
                    double[][] v = covariance(g, t, d, s2);
                    if (d[0][0] * d[1][1] <= d[0][1] * d[0][1]) continue;
                    assertTrue(c + " " + f, dense(y, x, v, reml) >= best - 1e-6);
                }
            }
            assertTrue(m.gStdError[0][0][0] > 0 && m.gStdError[0][0][1] > 0);
        }
    }

    private static double[][] covariance(int[] g, double[] t, double[][] d, double s2) {
        int n = g.length;
        double[][] v = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                if (g[i] == g[j]) v[i][j] = d[0][0] * t[i] * t[j] + d[0][1] * (t[i] + t[j]) + d[1][1];
                if (i == j) v[i][j] += s2;
            }
        }
        return v;
    }

    /** Classes within schools, unbalanced, again against the full matrix. */
    @Test
    public void nestedGroups() {
        Random r = new Random(21);
        int n = 0;
        int[] school = new int[400];
        int[] clazz = new int[400];
        double[] y = new double[400];
        double[] x = new double[400];
        int classes = 0;
        for (int s = 0; s < 8; s++) {
            double a = 2 * r.nextGaussian();
            for (int c = 0; c < 2 + s % 3; c++) {
                double b = 1.5 * r.nextGaussian();
                for (int i = 0; i < 3 + (s + c) % 4; i++) {
                    school[n] = s;
                    clazz[n] = classes;
                    x[n] = r.nextGaussian();
                    y[n] = 1 + 2 * x[n] + a + b + r.nextGaussian();
                    n++;
                }
                classes++;
            }
        }
        y = Arrays.copyOf(y, n);
        x = Arrays.copyOf(x, n);
        school = Arrays.copyOf(school, n);
        clazz = Arrays.copyOf(clazz, n);
        double[][] design = {x, ones(n)};
        MixedModel m = MixedModel.fit(y, design, List.of(
                new MixedModel.Level(school, 8, new double[][]{ones(n)}, Covariance.INDEPENDENT),
                new MixedModel.Level(clazz, classes, new double[][]{ones(n)}, Covariance.INDEPENDENT)), true, NO_CHECK);
        double[][] v = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                if (school[i] == school[j]) v[i][j] += m.g[0][0][0];
                if (clazz[i] == clazz[j]) v[i][j] += m.g[1][0][0];
                if (i == j) v[i][j] += m.sigma2;
            }
        }
        assertEquals(dense(y, design, v, true), -2 * m.logLik, 1e-5);
        // Predicted effects are G Z' V^-1 (y - Xb).
        double[] e = y.clone();
        for (int i = 0; i < n; i++) e[i] -= m.beta[0] * x[i] + m.beta[1];
        double[] w = LinAlg.multiply(LinAlg.invert(v), e);
        double first = 0;
        double inner = 0;
        for (int i = 0; i < n; i++) {
            if (school[i] == 2) first += m.g[0][0][0] * w[i];
            if (clazz[i] == 5) inner += m.g[1][0][0] * w[i];
        }
        assertEquals(first, m.effects[0][2][0], 1e-6);
        assertEquals(inner, m.effects[1][5][0], 1e-6);
    }

    @Test
    public void noDifferenceBetweenGroupsIsRegression() {
        int n = 60;
        double[] y = new double[n];
        double[] x = new double[n];
        int[] g = new int[n];
        for (int i = 0; i < n; i++) {
            g[i] = i / 6;
            x[i] = i % 6;
            // Every group has the same values, so nothing is left between the groups.
            y[i] = x[i] + (i % 6 % 2 == 0 ? 1 : -1);
        }
        MixedModel m = MixedModel.fit(y, new double[][]{x, ones(n)},
                List.of(new MixedModel.Level(g, 10, new double[][]{ones(n)}, Covariance.INDEPENDENT)), false, NO_CHECK);
        assertEquals(0, m.g[0][0][0], 1e-6);
        assertEquals(m.logLikLinear, m.logLik, 1e-6);
        assertTrue(Double.isNaN(m.gStdError[0][0][0]));
    }

    // ------------------------------------------------------------------ the command

    @Test
    public void panelOfWages() throws Exception {
        context().setActiveDataFrame(loadSample("nlsw_panel"));
        run("mixed ln_wage tenure i.union || idcode:, reml");
        assertNoErrors();
        String out = allOutput();
        assertTrue(out, out.contains("Mixed-effects REML regression") && out.contains("Number of groups"));
        assertTrue(out, out.contains("var(_cons)") && out.contains("var(Residual)") && out.contains("chibar2(01)"));
        run("estat icc");
        double icc = context().getReturns().getR("icc1");
        assertTrue(icc > 0.05 && icc < 0.95);
        run("estat ic");
        run("predict u, reffects");
        run("predict fit, fitted");
        run("predict e, residuals");
        run("predict line, xb");
        assertNoErrors();
        for (int i = 0; i < 50; i++) {
            double y = df().getColumn("ln_wage").getDouble(i);
            if (Double.isNaN(df().getColumn("fit").getDouble(i))) continue;
            assertEquals(df().getColumn("line").getDouble(i) + df().getColumn("u").getDouble(i),
                    df().getColumn("fit").getDouble(i), 1e-9);
            assertEquals(y, df().getColumn("fit").getDouble(i) + df().getColumn("e").getDouble(i), 1e-9);
        }
    }

    @Test
    public void slopesConditionsAndOptions() throws Exception {
        context().setActiveDataFrame(loadSample("nlsw_panel"));
        run("mixed ln_wage tenure if south == 0 || union == 1 || idcode: tenure, cov(unstructured) reml level(90)");
        assertNoErrors();
        assertTrue(allOutput(), allOutput().contains("idcode: Unstructured") && allOutput().contains("cov(tenure,_cons)"));
        assertTrue(allOutput().contains("[90% conf. interval]"));
        assertTrue(allOutput().contains(". mixed ln_wage tenure if south == 0 || union == 1 || idcode: tenure,"));
        run("predict u*, reffects");
        assertTrue(df().hasColumn("u1") && df().hasColumn("u2"));
        clearMessages();
        run("estat icc");
        assertErrorContains("random slopes");
    }

    @Test
    public void explainsGroups() throws Exception {
        context().setActiveDataFrame(loadSample("nlsw_panel"));
        run("mixed ln_wage tenure || idcode:");
        run("explain");
        assertTrue(allOutput(), allOutput().replaceAll("\\s+", " ").contains("lies between groups (idcode)"));
        AdvancedHelpUk.setLocaleSource(() -> new Locale("uk"));
        run("explain");
        assertTrue(allOutput().replaceAll("\\s+", " ").contains("припадає на відмінності між групами (idcode)"));
        assertNoErrors();
    }

    @Test
    public void refusesNonsense() {
        run("mixed price mpg");
        assertErrorContains("needs a grouping variable");
        clearMessages();
        run("mixed price mpg || make:");
        assertErrorContains("has one observation");
        clearMessages();
        run("mixed price mpg || _all: R.rep78");
        assertErrorContains("crossed effects");
        clearMessages();
        run("estat icc");
        assertErrorContains("needs the results of mixed");
    }
}
