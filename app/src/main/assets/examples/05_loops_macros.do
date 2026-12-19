* Example 5: loops, macros and stored results
sysuse auto, clear
local controls "weight length"
foreach v of varlist price mpg {
    quietly summarize `v'
    display "`v': mean = " r(mean) ", sd = " r(sd)
}
forvalues k = 1/3 {
    count if rep78 == `k'
}
regress price mpg `controls'
display "R-squared: " e(r2)
