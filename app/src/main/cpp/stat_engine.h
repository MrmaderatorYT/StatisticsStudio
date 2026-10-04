#ifndef STAT_ENGINE_H
#define STAT_ENGINE_H

#include <vector>
#include <string>

namespace statengine {

struct DescriptiveStats {
    long count;
    double sum;
    double mean;
    double variance;
    double std_dev;
    double min;
    double max;
    double skewness;
    double kurtosis;
    double p1;
    double p5;
    double p10;
    double p25;
    double p50; // Median
    double p75;
    double p90;
    double p95;
    double p99;
};

struct OlsResult {
    int n_obs;
    int k_vars; // Number of independent variables (excluding constant)
    std::vector<double> coefficients; // size k+1 (last is constant)
    std::vector<double> std_errors;
    std::vector<double> t_stats;
    std::vector<double> p_values;
    std::vector<double> ci_low;
    std::vector<double> ci_high;
    std::vector<double> cov_matrix; // (k+1) x (k+1) covariance matrix

    double ss_model;
    double ss_residual;
    double ss_total;

    int df_model;
    int df_residual;
    int df_total;

    double ms_model;
    double ms_residual;

    double f_stat;
    double prob_f;

    double r2;
    double adj_r2;
    double root_mse;

    bool is_robust;
    bool success;
    std::string error_message;
};

struct TTestResult {
    bool is_two_sample;
    bool unequal_var;
    int n1;
    int n2;
    double mean1;
    double mean2;
    double sd1;
    double sd2;
    double se1;
    double se2;
    double ci1_low, ci1_high;
    double ci2_low, ci2_high;
    double diff;
    double se_diff;
    double diff_ci_low, diff_ci_high;
    double t_stat;
    double df;
    double p_lower; // Ha: diff < 0
    double p_two;   // Ha: diff != 0
    double p_upper; // Ha: diff > 0
    bool success;
    std::string error_message;
};

// Math & distribution helpers
double log_gamma(double x);
double beta_continued_fraction(double a, double b, double x);
double regularized_incomplete_beta(double a, double b, double x);
double student_t_cdf(double t, double df);
double student_t_pval(double t, double df);
double student_t_crit(double alpha, double df); // Critical value for two-tailed (1-alpha) CI
double f_distribution_pval(double f, double df1, double df2);

// Statistical algorithms
bool compute_summary(const double* data, int n, DescriptiveStats& out);
bool compute_ols(const double* const* X_cols, const double* y, int n, int k, bool robust, OlsResult& out);
bool compute_correlation_matrix(const double* const* cols, int n, int k, double* out_matrix);
bool compute_ttest_one(const double* data, int n, double mu0, TTestResult& out);
bool compute_ttest_two(const double* g1, int n1, const double* g2, int n2, bool unequal_var, TTestResult& out);

} // namespace statengine

#endif // STAT_ENGINE_H
