package com.ccs.statisticstudio.engine;

import java.util.Arrays;

/**
 * Newton-Raphson maximiser shared by the likelihood-based estimators that are not
 * binary-choice models: {@code poisson}, {@code nbreg}, {@code ologit}, {@code oprobit},
 * {@code mlogit} and {@code tobit}.
 *
 * <p>{@link MleEstimator} keeps its own Fisher-scoring loop because for a binary link the
 * expected Hessian is available in closed form and the likelihood is globally concave.
 * The models here have no such uniform structure — {@code nbreg} has a dispersion
 * parameter, {@code ologit} has cutpoints that must stay ordered, {@code tobit} mixes
 * densities with tail probabilities — so this class takes the analytic gradient each
 * model supplies and differentiates it numerically to obtain the Hessian.
 *
 * <p>Two safeguards matter in practice and are implemented rather than assumed:
 *
 * <ul>
 *   <li><b>Step halving.</b> A Newton step that lowers the likelihood is halved until it
 *       raises it. Without this, {@code nbreg} on overdispersed data diverges on the
 *       first iteration about as often as it converges.</li>
 *   <li><b>Ridging.</b> If the Hessian is singular at the current point, a small multiple
 *       of the identity is added before inverting, which turns a hard failure into a
 *       slower but usable ascent.</li>
 * </ul>
 */
public final class GeneralMle {

    /** A log-likelihood with an analytic gradient. */
    public interface Objective {
        /** Log-likelihood at {@code params}; {@code -inf} marks an inadmissible point. */
        double logLikelihood(double[] params);

        /** Gradient of {@link #logLikelihood} at {@code params}. */
        double[] gradient(double[] params);

        /**
         * Projects {@code params} back into the admissible region — used by
         * {@code ologit} to keep its cutpoints in ascending order. The default does
         * nothing.
         */
        default void constrain(double[] params) {
        }
    }

    /** What the maximiser converged to. */
    public static class Result {
        public double[] params;
        /** Inverse of the negative Hessian: the conventional ML covariance estimate. */
        public double[][] covariance;
        public double logLikelihood;
        public int iterations;
        public boolean converged;
    }

    private static final int MAX_ITERATIONS = 200;
    private static final double TOLERANCE = 1e-9;
    private static final int MAX_HALVINGS = 30;

    private GeneralMle() {
    }

    /** Maximises {@code objective} from {@code start}. */
    public static Result maximize(Objective objective, double[] start) {
        int p = start.length;
        double[] params = Arrays.copyOf(start, p);
        objective.constrain(params);

        double ll = objective.logLikelihood(params);
        if (Double.isNaN(ll) || Double.isInfinite(ll)) {
            throw new IllegalStateException("initial values are not feasible\nr(430);");
        }

        int iteration = 0;
        boolean converged = false;
        double[][] hessian = null;

        while (iteration < MAX_ITERATIONS) {
            iteration++;
            double[] g = objective.gradient(params);
            hessian = numericHessian(objective, params);

            double[][] negH = new double[p][p];
            for (int i = 0; i < p; i++) {
                for (int j = 0; j < p; j++) negH[i][j] = -hessian[i][j];
            }

            double[][] inv = invertWithRidge(negH, p);
            if (inv == null) {
                throw new IllegalStateException(
                        "could not compute an improvement; the information matrix is singular\nr(430);");
            }

            double[] step = LinAlg.multiply(inv, g);

            // Step halving: accept only a step that actually raises the likelihood.
            double bestLl = ll;
            double[] bestParams = params;
            double scale = 1.0;
            boolean improved = false;
            for (int h = 0; h < MAX_HALVINGS; h++) {
                double[] candidate = new double[p];
                for (int i = 0; i < p; i++) candidate[i] = params[i] + scale * step[i];
                objective.constrain(candidate);
                double candidateLl = objective.logLikelihood(candidate);
                if (!Double.isNaN(candidateLl) && candidateLl > bestLl + 1e-14) {
                    bestLl = candidateLl;
                    bestParams = candidate;
                    improved = true;
                    break;
                }
                scale /= 2.0;
            }

            if (!improved) {
                // No uphill direction left: the gradient is what decides whether this is
                // a maximum or a failure to make progress.
                converged = norm(g) < 1e-5;
                break;
            }

            double relative = Math.abs(bestLl - ll) / (1.0 + Math.abs(bestLl));
            params = bestParams;
            ll = bestLl;
            if (relative < TOLERANCE && norm(objective.gradient(params)) < 1e-5) {
                converged = true;
                break;
            }
        }

        hessian = numericHessian(objective, params);
        double[][] negH = new double[p][p];
        for (int i = 0; i < p; i++) {
            for (int j = 0; j < p; j++) negH[i][j] = -hessian[i][j];
        }
        double[][] cov = invertWithRidge(negH, p);
        if (cov == null) {
            cov = LinAlg.pseudoInvertSymmetric(negH);
        }

        Result out = new Result();
        out.params = params;
        out.covariance = cov;
        out.logLikelihood = ll;
        out.iterations = iteration;
        out.converged = converged;
        return out;
    }

    /**
     * Central-difference Hessian of the log-likelihood, taken from the analytic gradient.
     *
     * <p>Differencing the gradient rather than the likelihood itself costs one order of
     * accuracy less: the error is O(h^2) on a quantity already known exactly, instead of
     * O(h^2) on a second difference of a value that is itself a sum over observations.
     */
    private static double[][] numericHessian(Objective objective, double[] params) {
        int p = params.length;
        double[][] h = new double[p][p];
        double[] work = Arrays.copyOf(params, p);

        for (int j = 0; j < p; j++) {
            double step = 1e-6 * Math.max(1.0, Math.abs(params[j]));
            work[j] = params[j] + step;
            objective.constrain(work);
            double[] gPlus = objective.gradient(work);
            work[j] = params[j] - step;
            objective.constrain(work);
            double[] gMinus = objective.gradient(work);
            work[j] = params[j];

            for (int i = 0; i < p; i++) {
                h[i][j] = (gPlus[i] - gMinus[i]) / (2.0 * step);
            }
        }

        // Symmetrise: the two off-diagonal estimates differ only by rounding, and an
        // asymmetric Hessian would make the covariance matrix asymmetric too.
        for (int i = 0; i < p; i++) {
            for (int j = i + 1; j < p; j++) {
                double avg = 0.5 * (h[i][j] + h[j][i]);
                h[i][j] = avg;
                h[j][i] = avg;
            }
        }
        return h;
    }

    private static double[][] invertWithRidge(double[][] m, int p) {
        double[][] inv = LinAlg.invert(m);
        if (inv != null) return inv;

        double trace = 0.0;
        for (int i = 0; i < p; i++) trace += Math.abs(m[i][i]);
        double ridge = Math.max(1e-8, 1e-6 * trace / Math.max(1, p));
        for (int attempt = 0; attempt < 6; attempt++) {
            double[][] ridged = new double[p][p];
            for (int i = 0; i < p; i++) {
                System.arraycopy(m[i], 0, ridged[i], 0, p);
                ridged[i][i] += ridge;
            }
            inv = LinAlg.invert(ridged);
            if (inv != null) return inv;
            ridge *= 10.0;
        }
        return null;
    }

    private static double norm(double[] v) {
        double s = 0.0;
        for (double x : v) s += x * x;
        return Math.sqrt(s);
    }

    /**
     * Digamma function, the derivative of {@code lgamma}.
     *
     * <p>Needed by {@code nbreg}, whose score with respect to the dispersion parameter is
     * a difference of digammas. Uses the recurrence to push the argument above 6, then
     * the asymptotic series, which gives about twelve correct digits.
     */
    public static double digamma(double x) {
        if (x <= 0 && Math.abs(x - Math.rint(x)) < 1e-12) {
            return Double.NaN;
        }
        double result = 0.0;
        double v = x;
        if (v < 0) {
            // Reflection formula keeps the negative branch usable.
            return digamma(1.0 - v) - Math.PI / Math.tan(Math.PI * v);
        }
        while (v < 6.0) {
            result -= 1.0 / v;
            v += 1.0;
        }
        double inv = 1.0 / v;
        double inv2 = inv * inv;
        result += Math.log(v) - 0.5 * inv;
        result -= inv2 * (1.0 / 12.0
                - inv2 * (1.0 / 120.0
                - inv2 * (1.0 / 252.0
                - inv2 * (1.0 / 240.0
                - inv2 * (1.0 / 132.0)))));
        return result;
    }

    /** Trigamma function, the derivative of {@link #digamma}. */
    public static double trigamma(double x) {
        double result = 0.0;
        double v = x;
        while (v < 6.0) {
            result += 1.0 / (v * v);
            v += 1.0;
        }
        double inv = 1.0 / v;
        double inv2 = inv * inv;
        result += inv * (1.0 + inv / 2.0 + inv2 * (1.0 / 6.0
                - inv2 * (1.0 / 30.0 - inv2 * (1.0 / 42.0))));
        return result;
    }
}
