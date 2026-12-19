* Example 4: binary and count models with marginal effects
sysuse auto, clear
logit foreign price mpg weight
margins, dydx(*)
probit foreign price mpg weight
poisson rep78 price mpg
