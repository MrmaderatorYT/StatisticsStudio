* Example 3: quarterly macro time series (synthetic, 1995q1-2024q4)
sysuse tsmacro, clear
tsset t
generate lgdp = ln(gdp)
generate dlgdp = 400*D.lgdp
summarize growth inflation interest
* A simple Taylor-type rule
regress interest inflation growth
* Unit-root test on log GDP
dfuller lgdp, trend lags(2)
twoway (line inflation t) (line interest t)
