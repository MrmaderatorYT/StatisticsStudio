* Example 1: linear regression on the 1978 automobile data
sysuse auto, clear
describe
summarize price mpg weight
regress price mpg weight foreign
estimates store m1
regress price mpg weight foreign, robust
estimates store m2
esttab m1 m2
predict yhat, xb
scatter price weight
