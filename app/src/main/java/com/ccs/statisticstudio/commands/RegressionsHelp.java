package com.ccs.statisticstudio.commands;

import java.util.Map;

/** Help pages for the commands in {@link RegressionsCommands}. */
final class RegressionsHelp {

    private RegressionsHelp() {
    }

    static void register(Map<String, AdvancedHelp.Page> pages) {
        pages.put("qreg", new AdvancedHelp.Page(
                "Quantile regression",
                "qreg depvar [indepvars] [if] [in] [, quantile(#)]",
                "Fits a model of the q-th quantile of depvar (the median by default) by minimising "
                        + "the sum of asymmetrically weighted absolute deviations. The exact solution "
                        + "is found by a simplex-type vertex exchange. Standard errors use the iid "
                        + "formula with the sparsity estimated by the fitted method and the "
                        + "Hall-Sheather bandwidth, as Stata does by default.",
                new String[]{"quantile(#) - Quantile to estimate, as .25 or 25; default .5."},
                new String[]{"qreg price weight length foreign", "qreg price weight, quantile(.25)"}));

        pages.put("heckman", new AdvancedHelp.Page(
                "Heckman selection model",
                "heckman depvar indepvars, select([depvar_s =] varlist_s) [twostep]",
                "Fits a linear regression corrected for sample selection. Maximum likelihood is "
                        + "the default; twostep uses Heckman's two-step estimator with the corrected "
                        + "covariance matrix. Without depvar_s an observation is selected when depvar "
                        + "is not missing.",
                new String[]{
                        "select() - Selection equation (probit).",
                        "twostep - Heckman two-step estimates instead of ML."},
                new String[]{"heckman wage educ age, select(married children educ age)",
                        "heckman wage educ age, select(works = married children) twostep"}));

        pages.put("cloglog", new AdvancedHelp.Page(
                "Complementary log-log regression",
                "cloglog depvar indepvars [if] [in]",
                "Fits a binary-outcome model with Pr(y=1) = 1 - exp(-exp(xb)), useful when the "
                        + "positive outcome is rare or asymmetric. predict gives the probability by "
                        + "default; predict, xb the linear index.",
                new String[0],
                new String[]{"cloglog foreign weight mpg", "predict p"}));

        pages.put("zip", new AdvancedHelp.Page(
                "Zero-inflated Poisson regression",
                "zip depvar indepvars, inflate(varlist | _cons)",
                "Mixes a logit model for excess (structural) zeros with a Poisson count model. The "
                        + "LR test compares with a model whose count equation has only a constant.",
                new String[]{"inflate() - Regressors of the inflation (logit) equation."},
                new String[]{"zip count x1 x2, inflate(z1)", "zip count x1, inflate(_cons)"}));

        pages.put("zinb", new AdvancedHelp.Page(
                "Zero-inflated negative binomial regression",
                "zinb depvar indepvars, inflate(varlist | _cons)",
                "As zip, with an NB2 count model; the dispersion is estimated as /lnalpha.",
                new String[]{"inflate() - Regressors of the inflation (logit) equation."},
                new String[]{"zinb count x1 x2, inflate(z1)"}));

        String panel = "Requires xtset. re (default) integrates the normal random effect with "
                + "Gauss-Hermite quadrature (intpoints(#), default 32 non-adaptive points); fe fits "
                + "the conditional fixed-effects likelihood.";
        pages.put("xtlogit", new AdvancedHelp.Page(
                "Random- and fixed-effects logit models",
                "xtlogit depvar indepvars [if] [in] [, re | fe intpoints(#)]",
                "Panel logit. " + panel + " Groups whose outcome never varies are dropped under fe.",
                new String[]{"re - Random effects (default).", "fe - Conditional fixed effects.",
                        "intpoints(#) - Quadrature points."},
                new String[]{"xtset idcode year", "xtlogit union age grade", "xtlogit union age grade, fe"}));
        pages.put("xtprobit", new AdvancedHelp.Page(
                "Random-effects probit model",
                "xtprobit depvar indepvars [if] [in] [, re intpoints(#)]",
                "Panel probit with a normal random effect. " + panel + " fe is not available "
                        + "because the probit has no sufficient statistic for the effects.",
                new String[]{"intpoints(#) - Quadrature points."},
                new String[]{"xtprobit union age grade"}));
        pages.put("xtpoisson", new AdvancedHelp.Page(
                "Random- and fixed-effects Poisson models",
                "xtpoisson depvar indepvars [if] [in] [, re | fe normal intpoints(#)]",
                "Panel Poisson. re uses gamma-distributed effects (closed form) unless normal is "
                        + "given, in which case Gauss-Hermite quadrature is used. fe is the "
                        + "conditional (multinomial) likelihood; groups with all-zero outcomes are dropped.",
                new String[]{"re - Gamma random effects (default).", "normal - Normal random effects.",
                        "fe - Conditional fixed effects."},
                new String[]{"xtpoisson accidents traffic, fe", "xtpoisson accidents traffic, re normal"}));
    }
}
