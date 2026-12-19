package com.ccs.statisticstudio.engine;

import java.util.ArrayList;
import java.util.List;

/**
 * What every estimation command leaves behind for postestimation to work from.
 *
 * <p>Rather than each estimator handing {@code predict} and {@code margins} a different
 * object, they all record the same three things: the fitted {@link RegressionResult}, the
 * variable list that produced it, and whatever extra parameters their likelihood carries
 * ({@code sigma} for tobit, {@code alpha} for nbreg, the cutpoints for an ordered model).
 *
 * <p>The design matrix is <em>not</em> stored. It is rebuilt from the variable list when
 * postestimation actually needs it, which keeps estimation cheap for the common case
 * where nobody asks for a prediction, and means {@code predict} naturally produces
 * out-of-sample values wherever the regressors are complete — the same thing Stata does.
 */
public class ModelFit {

    /** Estimator that produced this fit; drives the response function and predict's defaults. */
    public String kind = "ols";
    public RegressionResult result;
    public String depVar;
    /** The independent-variable list as the user typed it, factor notation preserved. */
    public List<String> terms = new ArrayList<>();

    /** Residual standard deviation of a tobit fit. */
    public double sigma = Double.NaN;
    /** Overdispersion of a negative binomial fit. */
    public double alpha = Double.NaN;
    /** Censoring limits of a tobit fit; {@code NaN} when that side is uncensored. */
    public double lower = Double.NaN;
    public double upper = Double.NaN;
    /** Cutpoints of an ordered model, ascending. */
    public double[] cutpoints;
    /** Distinct outcome values of an ordered or multinomial model, ascending. */
    public double[] outcomes;
    /** Index into {@link #outcomes} of the base outcome of a multinomial model. */
    public int baseOutcomeIndex = -1;
    /** Log-scale offset per observation of the estimation sample, or null. */
    public double[] offset;
    /** Variable whose indicators {@code areg} swept out. */
    public String absorbVar;
    /** Endogenous regressors and excluded instruments of a 2SLS fit. */
    public List<String> endogenous = new ArrayList<>();
    public List<String> instruments = new ArrayList<>();

    /** True when the parameter vector holds one coefficient block per outcome. */
    public boolean isMultiEquation() {
        return "mlogit".equals(kind);
    }

    /** True when the model predicts a probability for each of several ordered outcomes. */
    public boolean isOrdered() {
        return "ologit".equals(kind) || "oprobit".equals(kind);
    }

    /** True when the model has one linear index and a scalar response. */
    public boolean isSingleIndex() {
        return !isMultiEquation() && !isOrdered();
    }

    /** Number of estimated outcome categories, or 0 for a single-index model. */
    public int outcomeCount() {
        return (outcomes != null) ? outcomes.length : 0;
    }

    /**
     * The mean function connecting the linear index to the expected outcome, and its
     * derivative — the two things a marginal effect is made of.
     *
     * <p>Returned only for single-index models; ordered and multinomial models have one
     * response per outcome and are handled separately.
     */
    public ResponseFunction response() {
        switch (kind) {
            case "logit":
                return new ResponseFunction() {
                    @Override
                    public double mean(double eta) {
                        if (eta >= 0) {
                            double e = Math.exp(-eta);
                            return 1.0 / (1.0 + e);
                        }
                        double e = Math.exp(eta);
                        return e / (1.0 + e);
                    }

                    @Override
                    public double derivative(double eta) {
                        double p = mean(eta);
                        return p * (1.0 - p);
                    }

                    @Override
                    public String label() {
                        return "Pr(" + depVar + ")";
                    }
                };
            case "probit":
                return new ResponseFunction() {
                    @Override
                    public double mean(double eta) {
                        return LinAlg.normalCdf(eta);
                    }

                    @Override
                    public double derivative(double eta) {
                        return LinAlg.normalPdf(eta);
                    }

                    @Override
                    public String label() {
                        return "Pr(" + depVar + ")";
                    }
                };
            case "cloglog":
                return new ResponseFunction() {
                    @Override
                    public double mean(double eta) {
                        return -Math.expm1(-Math.exp(Math.min(700, eta)));
                    }

                    @Override
                    public double derivative(double eta) {
                        double e = Math.exp(Math.min(700, eta));
                        return e * Math.exp(-e);
                    }

                    @Override
                    public String label() {
                        return "Pr(" + depVar + ")";
                    }
                };
            case "poisson":
            case "nbreg":
                return new ResponseFunction() {
                    @Override
                    public double mean(double eta) {
                        return Math.exp(Math.min(700, eta));
                    }

                    @Override
                    public double derivative(double eta) {
                        return Math.exp(Math.min(700, eta));
                    }

                    @Override
                    public String label() {
                        return "Predicted number of " + depVar;
                    }
                };
            default:
                // Linear models, and tobit, whose margins are reported on the latent
                // linear prediction rather than on the censored mean.
                return new ResponseFunction() {
                    @Override
                    public double mean(double eta) {
                        return eta;
                    }

                    @Override
                    public double derivative(double eta) {
                        return 1.0;
                    }

                    @Override
                    public String label() {
                        return "Linear prediction";
                    }
                };
        }
    }

    /** Human-readable name of the estimator, for postestimation headers. */
    public String commandName() {
        return kind;
    }

    /** The mean function of a single-index model. */
    public interface ResponseFunction {
        /** Expected outcome at linear index {@code eta}. */
        double mean(double eta);

        /** First derivative of {@link #mean}. */
        double derivative(double eta);

        /** What the predicted quantity is called in the margins table. */
        String label();
    }
}
