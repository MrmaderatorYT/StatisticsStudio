#ifndef PANEL_MLE_H
#define PANEL_MLE_H

#include <string>
#include <vector>

namespace statengine {

// Result of a binary-choice maximum-likelihood fit.
struct MleResult {
    int n_obs;
    int n_params;               // slopes plus the intercept
    std::vector<double> beta;   // intercept last, matching the Java coefficient order
    std::vector<double> cov;    // n_params * n_params, row-major
    double log_likelihood;
    double log_likelihood_null;
    int iterations;
    bool converged;
    bool success;
    std::string error_message;
};

// Link function of the binary-choice model.
enum MleLink : int {
    MLE_LINK_LOGIT = 0,
    MLE_LINK_PROBIT = 1
};

// Standard normal helpers, shared by the probit link and the delta method.
double normal_cdf(double z);
double normal_pdf(double z);

// Subtracts the panel mean from every column and adds the grand mean back.
//
// This is the within transformation behind xtreg, fe. Adding the grand mean back
// leaves the slopes unchanged while making the intercept that falls out of the
// least-squares step equal to the reported _cons.
//
// values      column-major data, n_cols blocks of n_obs doubles, modified in place
// group_of    panel index of every observation, values in [0, n_groups)
// Returns false when an argument is inconsistent.
bool panel_within_transform(double* values,
                            int n_obs,
                            int n_cols,
                            const int* group_of,
                            int n_groups);

// Fits a logit or probit model by Newton-Raphson with the expected Hessian.
//
// x_cols   column-major regressors, n_cols blocks of n_obs doubles (no intercept column)
// y        outcome, already coded 0/1
bool compute_mle_binary(const double* x_cols,
                        const double* y,
                        int n_obs,
                        int n_cols,
                        int link,
                        bool robust,
                        MleResult& out);

} // namespace statengine

#endif // PANEL_MLE_H
