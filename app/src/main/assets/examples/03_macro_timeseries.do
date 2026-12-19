* Example 3: quarterly macro time series (synthetic, 1995q1-2024q4)
sysuse tsmacro, clear
tsset t
generate lgdp = ln(gdp)
generate growth = 400*D.lgdp
summarize growth inflation unemp interest
* A simple Taylor-type rule
regress interest inflation unemp
* Okun's law in differences
regress D.unemp growth
twoway (line inflation t) (line interest t)
