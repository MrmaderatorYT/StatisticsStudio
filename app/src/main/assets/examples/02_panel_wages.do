* Example 2: panel wage equation on the synthetic nlsw_panel data
* (400 women observed in 1970, 73, 77, 82 and 88; generated, not real NLS data)
sysuse nlsw_panel, clear
xtset idcode year
xtdescribe
generate age2 = age^2
xtreg ln_wage grade age age2 tenure union south, fe
estimates store fe
xtreg ln_wage grade age age2 tenure union south, re
estimates store re
hausman fe re
