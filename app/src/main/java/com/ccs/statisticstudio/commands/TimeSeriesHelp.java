package com.ccs.statisticstudio.commands;

import java.util.Map;

/** Help pages for the time-series commands, registered into {@link AdvancedHelp}. */
final class TimeSeriesHelp {

    private TimeSeriesHelp() {
    }

    static void register(Map<String, AdvancedHelp.Page> pages) {
        pages.put("dfuller", new AdvancedHelp.Page(
                "Augmented Dickey-Fuller unit-root test",
                "dfuller varname [if] [in] [, noconstant trend drift regress lags(#)]",
                "Tests the null hypothesis that a variable has a unit root by regressing D.y on "
                        + "L.y, deterministic terms and lags(#) lagged differences. Critical values "
                        + "are interpolated from Fuller's tables; the p-value is MacKinnon's (1994) "
                        + "approximation. Requires tsset data. Stores r(Zt), r(p), r(N), r(lags), "
                        + "r(cv_1), r(cv_5), r(cv_10).",
                new String[]{
                        "noconstant - No constant in the test regression.",
                        "trend - Include a linear time trend.",
                        "drift - Constant but no trend; t-distribution critical values.",
                        "regress - Display the test regression.",
                        "lags(#) - Number of lagged differences (default 0)."},
                new String[]{"sysuse tsmacro", "dfuller gdp, trend lags(2)", "dfuller D.gdp, regress"}));

        pages.put("pperron", new AdvancedHelp.Page(
                "Phillips-Perron unit-root test",
                "pperron varname [if] [in] [, noconstant trend regress lags(#)]",
                "Tests for a unit root using the Dickey-Fuller regression without lagged "
                        + "differences, correcting the Z(rho) and Z(t) statistics for serial "
                        + "correlation with a Newey-West long-run variance. Default lags are "
                        + "int(4*(T/100)^(2/9)). Stores r(Zt), r(Zrho), r(pval), r(N), r(lags).",
                new String[]{
                        "noconstant - No constant.",
                        "trend - Include a linear time trend.",
                        "regress - Display the regression.",
                        "lags(#) - Newey-West lags."},
                new String[]{"pperron inflation", "pperron gdp, trend lags(4)"}));

        pages.put("corrgram", new AdvancedHelp.Page(
                "Tabulate autocorrelations",
                "corrgram varname [if] [in] [, lags(#) noplot]",
                "Lists autocorrelations, regression-based partial autocorrelations and "
                        + "Ljung-Box portmanteau Q statistics with their p-values, plus a "
                        + "character plot. Stores r(ac#), r(pac#), r(q#), r(lags) and matrices "
                        + "r(AC), r(PAC), r(Q).",
                new String[]{
                        "lags(#) - Number of lags; default min(int(n/2)-2, 40).",
                        "noplot - Suppress the character plot."},
                new String[]{"corrgram inflation, lags(12)"}));

        pages.put("ac", new AdvancedHelp.Page(
                "Graph autocorrelations",
                "ac varname [if] [in] [, lags(#)]",
                "Draws the autocorrelation function with Bartlett's-formula 95% confidence bands.",
                new String[]{"lags(#) - Number of lags."},
                new String[]{"ac inflation, lags(20)"}));

        pages.put("pac", new AdvancedHelp.Page(
                "Graph partial autocorrelations",
                "pac varname [if] [in] [, lags(#)]",
                "Draws the partial autocorrelation function with 95% bands at +/-1.96/sqrt(n).",
                new String[]{"lags(#) - Number of lags."},
                new String[]{"pac inflation, lags(20)"}));

        pages.put("arima", new AdvancedHelp.Page(
                "ARIMA, ARMAX and regression with ARMA errors",
                "arima depvar [indepvars] [if] [in], arima(#p,#d,#q)\n"
                        + "arima depvar [indepvars] [if] [in], ar(numlist) ma(numlist)",
                "Fits an ARIMA model by exact maximum likelihood using the Kalman filter. "
                        + "arima(p,d,q) differences depvar and indepvars d times and includes AR "
                        + "lags 1..p and MA lags 1..q; ar() and ma() accept arbitrary lag lists. "
                        + "Standard errors are OPG by default, as in Stata. Results are stored in "
                        + "e(): e(ll), e(sigma), e(b), e(V), _b[ar_L1], _b[ma_L1].",
                new String[]{
                        "arima(#p,#d,#q) - Orders of the ARIMA model.",
                        "ar(numlist) - Autoregressive lags.",
                        "ma(numlist) - Moving-average lags.",
                        "noconstant - Suppress the constant.",
                        "vce(oim) - Observed-information standard errors instead of OPG."},
                new String[]{"arima inflation, arima(1,0,1)", "arima gdp, arima(1,1,0)",
                        "arima interest inflation, ar(1)"}));

        pages.put("var", new AdvancedHelp.Page(
                "Vector autoregressive models",
                "var depvarlist [if] [in] [, lags(numlist) noconstant]",
                "Fits a VAR by equation-by-equation OLS, which is the maximum likelihood "
                        + "estimator. Reports log likelihood, FPE, det(Sigma_ml), AIC, HQIC and SBIC, "
                        + "per-equation fit and coefficients with large-sample standard errors. "
                        + "Stores e(b), e(V), e(Sigma), e(ll), e(aic), e(sbic), e(hqic). Use irf "
                        + "afterwards for impulse responses.",
                new String[]{
                        "lags(numlist) - Lags to include; default lags(1 2).",
                        "noconstant - Suppress the constants."},
                new String[]{"var gdp inflation interest, lags(1/2)"}));

        pages.put("irf", new AdvancedHelp.Page(
                "Impulse-response functions after var",
                "irf create irfname [, step(#) replace]\n"
                        + "irf table [stat] [, irf(irfname) impulse(varlist) response(varlist)]\n"
                        + "irf graph [stat] [, irf(irfname) impulse(varlist) response(varlist)]\n"
                        + "irf describe | irf drop irfname",
                "Computes simple (irf), orthogonalized (oirf, Cholesky in variable order), "
                        + "cumulative (cirf, coirf) impulse responses and the forecast-error "
                        + "variance decomposition (fevd) from the most recent var. Results are "
                        + "kept in memory for the session. Confidence intervals are not computed.",
                new String[]{
                        "step(#) - Forecast horizon; default 8.",
                        "irf(name) - Which irf results to use; default the last created.",
                        "impulse(varlist) - Impulse variables.",
                        "response(varlist) - Response variables."},
                new String[]{"var gdp inflation, lags(1/2)", "irf create order1, step(10)",
                        "irf table oirf, impulse(gdp) response(inflation)",
                        "irf graph oirf, impulse(gdp)"}));
    }
}
