#include "stat_engine.h"
#include <cmath>
#include <algorithm>
#include <numeric>
#include <stdexcept>
#include <cfloat>

namespace statengine {

// Lanczos approximation for log gamma ln(Gamma(x))
double log_gamma(double x) {
    if (x <= 0.0) return 0.0;
    static const double coef[6] = {
        76.18009172947146,
        -86.50532032941677,
        24.01409824083091,
        -1.231739572450155,
        0.1208650973866179e-2,
        -0.5395239384953e-5
    };
    double y = x;
    double tmp = x + 5.5;
    tmp -= (x + 0.5) * std::log(tmp);
    double ser = 1.000000000190015;
    for (int j = 0; j < 6; ++j) {
        y += 1.0;
        ser += coef[j] / y;
    }
    return -tmp + std::log(2.5066282746310005 * ser / x);
}

// Continued fraction evaluation for incomplete beta (Lentz's method)
double beta_continued_fraction(double a, double b, double x) {
    const int MAX_IT = 200;
    const double EPS = 3.0e-12;
    const double FPMIN = 1.0e-30;

    double qab = a + b;
    double qap = a + 1.0;
    double qam = a - 1.0;

    double c = 1.0;
    double d = 1.0 - qab * x / qap;
    if (std::fabs(d) < FPMIN) d = FPMIN;
    d = 1.0 / d;
    double h = d;

    for (int m = 1; m <= MAX_IT; ++m) {
        int m2 = 2 * m;
        // Even step
        double aa = m * (b - m) * x / ((qam + m2) * (a + m2));
        d = 1.0 + aa * d;
        if (std::fabs(d) < FPMIN) d = FPMIN;
        c = 1.0 + aa / c;
        if (std::fabs(c) < FPMIN) c = FPMIN;
        d = 1.0 / d;
        h *= d * c;

        // Odd step
        aa = -(a + m) * (qab + m) * x / ((a + m2) * (qap + m2));
        d = 1.0 + aa * d;
        if (std::fabs(d) < FPMIN) d = FPMIN;
        c = 1.0 + aa / c;
        if (std::fabs(c) < FPMIN) c = FPMIN;
        d = 1.0 / d;
        double del = d * c;
        h *= del;

        if (std::fabs(del - 1.0) < EPS) break;
    }
    return h;
}

// Regularized incomplete beta function I_x(a, b)
double regularized_incomplete_beta(double a, double b, double x) {
    if (x <= 0.0) return 0.0;
    if (x >= 1.0) return 1.0;

    double bt = std::exp(log_gamma(a + b) - log_gamma(a) - log_gamma(b) +
                         a * std::log(x) + b * std::log(1.0 - x));

    if (x < (a + 1.0) / (a + b + 2.0)) {
        return bt * beta_continued_fraction(a, b, x) / a;
    } else {
        return 1.0 - bt * beta_continued_fraction(b, a, 1.0 - x) / b;
    }
}

// Student-t cumulative distribution function CDF(t, df)
double student_t_cdf(double t, double df) {
    if (df <= 0) return 0.5;
    if (std::isnan(t)) return 0.5;
    double x = df / (df + t * t);
    double ib = regularized_incomplete_beta(df / 2.0, 0.5, x);
    if (t >= 0.0) {
        return 1.0 - 0.5 * ib;
    } else {
        return 0.5 * ib;
    }
}

// Two-tailed p-value for Student-t distribution
double student_t_pval(double t, double df) {
    if (df <= 0) return 1.0;
    if (std::isnan(t)) return 1.0;
    double t2 = t * t;
    double x = df / (df + t2);
    double p = regularized_incomplete_beta(df / 2.0, 0.5, x);
    if (p < 0.0) p = 0.0;
    if (p > 1.0) p = 1.0;
    return p;
}

// Critical t-value for (1 - alpha) two-tailed CI
double student_t_crit(double alpha, double df) {
    if (df <= 0) return 1.96;
    double p = 1.0 - alpha / 2.0;
    double t_norm;
    double y = p - 0.5;
    if (std::fabs(y) < 0.42) {
        double r = y * y;
        t_norm = y * (((-59.578436142e0 * r + 120.787408371e0) * r - 108.012986415e0) * r + 2.506628277459e0) /
                 ((((44.839294542e0 * r - 131.912239410e0) * r + 138.558661608e0) * r - 66.801311887e0) * r + 1.0e0);
    } else {
        double r = p;
        if (y > 0.0) r = 1.0 - p;
        r = std::log(-std::log(r));
        t_norm = 0.322232431088 + r * (1.0 + r * (0.342242088547 + r * (0.0204231210245 + r * 0.453642210148e-4))) /
                 (0.0993484626060 + r * (0.588581546827 + r * (0.531103462366 + r * (0.103537752850 + r * 0.38560700634e-2))));
        if (y < 0.0) t_norm = -t_norm;
    }

    double z = t_norm;
    double z2 = z * z;
    double z3 = z2 * z;
    double z5 = z3 * z2;
    double z7 = z5 * z2;
    double d1 = df;
    double d2 = d1 * d1;
    double d3 = d2 * d1;
    double d4 = d3 * d1;

    double val = z + (z3 + z) / (4.0 * d1) +
                 (5.0 * z5 + 16.0 * z3 + 3.0 * z) / (96.0 * d2) +
                 (3.0 * z7 + 19.0 * z5 + 17.0 * z3 - 15.0 * z) / (384.0 * d3) +
                 (79.0 * z7 * z2 + 776.0 * z7 + 1482.0 * z5 - 1920.0 * z3 - 945.0 * z) / (92160.0 * d4);
    return val;
}

// Upper-tail p-value for F-distribution
double f_distribution_pval(double f, double df1, double df2) {
    if (f <= 0.0 || df1 <= 0 || df2 <= 0) return 1.0;
    double x = df2 / (df2 + df1 * f);
    double p = regularized_incomplete_beta(df2 / 2.0, df1 / 2.0, x);
    if (p < 0.0) p = 0.0;
    if (p > 1.0) p = 1.0;
    return p;
}

// Compute descriptive statistics
bool compute_summary(const double* data, int n, DescriptiveStats& out) {
    if (!data || n <= 0) return false;

    std::vector<double> valid_data;
    valid_data.reserve(n);
    double sum = 0.0;

    for (int i = 0; i < n; ++i) {
        if (!std::isnan(data[i])) {
            valid_data.push_back(data[i]);
            sum += data[i];
        }
    }

    int valid_n = static_cast<int>(valid_data.size());
    if (valid_n == 0) return false;

    out.count = valid_n;
    out.sum = sum;
    double mean = sum / valid_n;
    out.mean = mean;

    double s2_acc = 0.0;
    double m3_acc = 0.0;
    double m4_acc = 0.0;

    for (int i = 0; i < valid_n; ++i) {
        double d = valid_data[i] - mean;
        double d2 = d * d;
        s2_acc += d2;
        m3_acc += d2 * d;
        m4_acc += d2 * d2;
    }

    if (valid_n > 1) {
        out.variance = s2_acc / (valid_n - 1);
        out.std_dev = std::sqrt(out.variance);
    } else {
        out.variance = 0.0;
        out.std_dev = 0.0;
    }

    if (valid_n >= 3 && out.std_dev > 1e-12) {
        double var_pop = s2_acc / valid_n;
        double sd_pop = std::sqrt(var_pop);
        out.skewness = (m3_acc / valid_n) / (sd_pop * sd_pop * sd_pop);
        out.kurtosis = (m4_acc / valid_n) / (sd_pop * sd_pop * sd_pop * sd_pop);
    } else {
        out.skewness = 0.0;
        out.kurtosis = 0.0;
    }

    std::sort(valid_data.begin(), valid_data.end());
    out.min = valid_data.front();
    out.max = valid_data.back();

    auto get_percentile = [&](double p) -> double {
        if (valid_n == 1) return valid_data[0];
        double rank = p * (valid_n - 1);
        int low = static_cast<int>(std::floor(rank));
        int high = static_cast<int>(std::ceil(rank));
        if (low == high) return valid_data[low];
        double weight = rank - low;
        return valid_data[low] * (1.0 - weight) + valid_data[high] * weight;
    };

    out.p1  = get_percentile(0.01);
    out.p5  = get_percentile(0.05);
    out.p10 = get_percentile(0.10);
    out.p25 = get_percentile(0.25);
    out.p50 = get_percentile(0.50);
    out.p75 = get_percentile(0.75);
    out.p90 = get_percentile(0.90);
    out.p95 = get_percentile(0.95);
    out.p99 = get_percentile(0.99);

    return true;
}

// Invert matrix using Gauss-Jordan with partial pivoting
static bool invert_matrix(int p, std::vector<double>& A, std::vector<double>& invA) {
    invA.assign(p * p, 0.0);
    for (int i = 0; i < p; ++i) {
        invA[i * p + i] = 1.0;
    }

    for (int i = 0; i < p; ++i) {
        int pivot = i;
        double max_val = std::fabs(A[i * p + i]);
        for (int row = i + 1; row < p; ++row) {
            double val = std::fabs(A[row * p + i]);
            if (val > max_val) {
                max_val = val;
                pivot = row;
            }
        }
        if (max_val < 1e-14) return false;

        if (pivot != i) {
            for (int col = 0; col < p; ++col) {
                std::swap(A[i * p + col], A[pivot * p + col]);
                std::swap(invA[i * p + col], invA[pivot * p + col]);
            }
        }

        double diag = A[i * p + i];
        for (int col = 0; col < p; ++col) {
            A[i * p + col] /= diag;
            invA[i * p + col] /= diag;
        }

        for (int row = 0; row < p; ++row) {
            if (row != i) {
                double factor = A[row * p + i];
                for (int col = 0; col < p; ++col) {
                    A[row * p + col] -= factor * A[i * p + col];
                    invA[row * p + col] -= factor * invA[i * p + col];
                }
            }
        }
    }
    return true;
}

// Multiply matrices: C (n x p) = A (n x m) * B (m x p)
static void mat_mult(int n, int m, int p, const double* A, const double* B, double* C) {
    for (int i = 0; i < n; ++i) {
        for (int j = 0; j < p; ++j) {
            double s = 0.0;
            for (int k = 0; k < m; ++k) {
                s += A[i * m + k] * B[k * p + j];
            }
            C[i * p + j] = s;
        }
    }
}

// Compute Ordinary Least Squares (OLS) regression with optional Robust SE (Huber-White HC1)
bool compute_ols(const double* const* X_cols, const double* y, int n, int k, bool robust, OlsResult& out) {
    if (!y || n <= 0 || k < 0) {
        out.success = false;
        out.error_message = "Invalid input dimensions";
        return false;
    }

    std::vector<int> valid_indices;
    valid_indices.reserve(n);
    for (int i = 0; i < n; ++i) {
        if (std::isnan(y[i])) continue;
        bool has_nan = false;
        for (int j = 0; j < k; ++j) {
            if (std::isnan(X_cols[j][i])) {
                has_nan = true;
                break;
            }
        }
        if (!has_nan) {
            valid_indices.push_back(i);
        }
    }

    int valid_n = static_cast<int>(valid_indices.size());
    int p = k + 1; // Predictors + constant
    if (valid_n <= p) {
        out.success = false;
        out.error_message = "Insufficient observations (" + std::to_string(valid_n) + " obs, " + std::to_string(p) + " parameters)";
        return false;
    }

    out.n_obs = valid_n;
    out.k_vars = k;
    out.is_robust = robust;

    std::vector<double> ZtZ(p * p, 0.0);
    std::vector<double> Zty(p, 0.0);

    double sum_y = 0.0;
    for (int idx : valid_indices) {
        sum_y += y[idx];
    }
    double mean_y = sum_y / valid_n;

    for (int idx : valid_indices) {
        double yi = y[idx];
        for (int j1 = 0; j1 < p; ++j1) {
            double v1 = (j1 < k) ? X_cols[j1][idx] : 1.0;
            Zty[j1] += v1 * yi;
            for (int j2 = j1; j2 < p; ++j2) {
                double v2 = (j2 < k) ? X_cols[j2][idx] : 1.0;
                ZtZ[j1 * p + j2] += v1 * v2;
            }
        }
    }
    for (int j1 = 0; j1 < p; ++j1) {
        for (int j2 = 0; j2 < j1; ++j2) {
            ZtZ[j1 * p + j2] = ZtZ[j2 * p + j1];
        }
    }

    std::vector<double> ZtZ_copy = ZtZ;
    std::vector<double> invZtZ;
    if (!invert_matrix(p, ZtZ_copy, invZtZ)) {
        out.success = false;
        out.error_message = "Collinear variables detected: matrix is singular";
        return false;
    }

    out.coefficients.assign(p, 0.0);
    for (int i = 0; i < p; ++i) {
        double b = 0.0;
        for (int j = 0; j < p; ++j) {
            b += invZtZ[i * p + j] * Zty[j];
        }
        out.coefficients[i] = b;
    }

    std::vector<double> residuals(valid_n);
    double ss_res = 0.0;
    double ss_tot = 0.0;

    for (int r = 0; r < valid_n; ++r) {
        int idx = valid_indices[r];
        double yi = y[idx];
        double y_pred = 0.0;
        for (int j = 0; j < k; ++j) {
            y_pred += out.coefficients[j] * X_cols[j][idx];
        }
        y_pred += out.coefficients[k];
        double e = yi - y_pred;
        residuals[r] = e;
        ss_res += e * e;
        double diff_mean = yi - mean_y;
        ss_tot += diff_mean * diff_mean;
    }

    double ss_mod = ss_tot - ss_res;
    if (ss_mod < 0.0) ss_mod = 0.0;

    int df_mod = k;
    int df_res = valid_n - p;
    int df_tot = valid_n - 1;

    double ms_mod = (df_mod > 0) ? (ss_mod / df_mod) : 0.0;
    double ms_res = ss_res / df_res;
    double s2 = ms_res;
    double root_mse = std::sqrt(ms_res);

    double r2 = (ss_tot > 1e-14) ? (1.0 - ss_res / ss_tot) : 0.0;
    if (r2 < 0.0) r2 = 0.0;
    if (r2 > 1.0) r2 = 1.0;

    double adj_r2 = (df_tot > 0 && ss_tot > 1e-14) ?
                    (1.0 - (ss_res / df_res) / (ss_tot / df_tot)) : 0.0;

    out.ss_model = ss_mod;
    out.ss_residual = ss_res;
    out.ss_total = ss_tot;
    out.df_model = df_mod;
    out.df_residual = df_res;
    out.df_total = df_tot;
    out.ms_model = ms_mod;
    out.ms_residual = ms_res;
    out.r2 = r2;
    out.adj_r2 = adj_r2;
    out.root_mse = root_mse;

    // Covariance matrix of beta
    out.cov_matrix.assign(p * p, 0.0);

    if (!robust) {
        // Classical OLS covariance: s^2 * (Z^T Z)^(-1)
        for (int i = 0; i < p * p; ++i) {
            out.cov_matrix[i] = s2 * invZtZ[i];
        }
        out.f_stat = (ms_res > 1e-14 && df_mod > 0) ? (ms_mod / ms_res) : 0.0;
        out.prob_f = f_distribution_pval(out.f_stat, df_mod, df_res);
    } else {
        // Huber-White Robust Sandwich Estimator (HC1):
        // V = [n / (n - p)] * inv(ZtZ) * (sum e_i^2 z_i z_i^T) * inv(ZtZ)
        std::vector<double> middle(p * p, 0.0);
        for (int r = 0; r < valid_n; ++r) {
            int idx = valid_indices[r];
            double e2 = residuals[r] * residuals[r];
            for (int j1 = 0; j1 < p; ++j1) {
                double v1 = (j1 < k) ? X_cols[j1][idx] : 1.0;
                for (int j2 = j1; j2 < p; ++j2) {
                    double v2 = (j2 < k) ? X_cols[j2][idx] : 1.0;
                    middle[j1 * p + j2] += e2 * v1 * v2;
                }
            }
        }
        for (int j1 = 0; j1 < p; ++j1) {
            for (int j2 = 0; j2 < j1; ++j2) {
                middle[j1 * p + j2] = middle[j2 * p + j1];
            }
        }

        std::vector<double> temp(p * p, 0.0);
        mat_mult(p, p, p, invZtZ.data(), middle.data(), temp.data());
        mat_mult(p, p, p, temp.data(), invZtZ.data(), out.cov_matrix.data());

        double scale = static_cast<double>(valid_n) / static_cast<double>(valid_n - p);
        for (int i = 0; i < p * p; ++i) {
            out.cov_matrix[i] *= scale;
        }

        // Robust Wald F-test for slopes beta[0..k-1]
        if (k > 0) {
            std::vector<double> V_sub(k * k, 0.0);
            for (int i = 0; i < k; ++i) {
                for (int j = 0; j < k; ++j) {
                    V_sub[i * k + j] = out.cov_matrix[i * p + j];
                }
            }
            std::vector<double> invV_sub;
            if (invert_matrix(k, V_sub, invV_sub)) {
                double wald = 0.0;
                for (int i = 0; i < k; ++i) {
                    for (int j = 0; j < k; ++j) {
                        wald += out.coefficients[i] * invV_sub[i * k + j] * out.coefficients[j];
                    }
                }
                out.f_stat = wald / k;
                out.prob_f = f_distribution_pval(out.f_stat, k, df_res);
            } else {
                out.f_stat = 0.0;
                out.prob_f = 1.0;
            }
        } else {
            out.f_stat = 0.0;
            out.prob_f = 1.0;
        }
    }

    double t_crit = student_t_crit(0.05, df_res);
    out.std_errors.resize(p);
    out.t_stats.resize(p);
    out.p_values.resize(p);
    out.ci_low.resize(p);
    out.ci_high.resize(p);

    for (int j = 0; j < p; ++j) {
        double var_b = out.cov_matrix[j * p + j];
        double se = (var_b > 0.0) ? std::sqrt(var_b) : 0.0;
        out.std_errors[j] = se;
        double t = (se > 1e-14) ? (out.coefficients[j] / se) : 0.0;
        out.t_stats[j] = t;
        out.p_values[j] = student_t_pval(t, df_res);
        out.ci_low[j] = out.coefficients[j] - t_crit * se;
        out.ci_high[j] = out.coefficients[j] + t_crit * se;
    }

    out.success = true;
    return true;
}

// Compute pairwise Pearson correlation matrix
bool compute_correlation_matrix(const double* const* cols, int n, int k, double* out_matrix) {
    if (!cols || n <= 1 || k <= 0 || !out_matrix) return false;

    for (int i = 0; i < k; ++i) {
        out_matrix[i * k + i] = 1.0;
        for (int j = i + 1; j < k; ++j) {
            double sum_x = 0.0, sum_y = 0.0;
            int count = 0;
            for (int r = 0; r < n; ++r) {
                if (!std::isnan(cols[i][r]) && !std::isnan(cols[j][r])) {
                    sum_x += cols[i][r];
                    sum_y += cols[j][r];
                    count++;
                }
            }
            if (count < 2) {
                out_matrix[i * k + j] = 0.0;
                out_matrix[j * k + i] = 0.0;
                continue;
            }
            double mean_x = sum_x / count;
            double mean_y = sum_y / count;
            double cov = 0.0, var_x = 0.0, var_y = 0.0;
            for (int r = 0; r < n; ++r) {
                if (!std::isnan(cols[i][r]) && !std::isnan(cols[j][r])) {
                    double dx = cols[i][r] - mean_x;
                    double dy = cols[j][r] - mean_y;
                    cov += dx * dy;
                    var_x += dx * dx;
                    var_y += dy * dy;
                }
            }
            double denom = std::sqrt(var_x * var_y);
            double r_val = (denom > 1e-14) ? (cov / denom) : 0.0;
            out_matrix[i * k + j] = r_val;
            out_matrix[j * k + i] = r_val;
        }
    }
    return true;
}

// One-sample t-test
bool compute_ttest_one(const double* data, int n, double mu0, TTestResult& out) {
    if (!data || n < 2) {
        out.success = false;
        out.error_message = "Sample size must be at least 2";
        return false;
    }

    DescriptiveStats st;
    if (!compute_summary(data, n, st)) {
        out.success = false;
        out.error_message = "Error computing sample statistics";
        return false;
    }

    out.is_two_sample = false;
    out.unequal_var = false;
    out.n1 = st.count;
    out.n2 = 0;
    out.mean1 = st.mean;
    out.sd1 = st.std_dev;
    out.se1 = st.std_dev / std::sqrt(st.count);
    out.df = st.count - 1;

    double t_crit = student_t_crit(0.05, out.df);
    out.ci1_low = out.mean1 - t_crit * out.se1;
    out.ci1_high = out.mean1 + t_crit * out.se1;

    out.diff = out.mean1 - mu0;
    out.se_diff = out.se1;
    out.diff_ci_low = out.diff - t_crit * out.se_diff;
    out.diff_ci_high = out.diff + t_crit * out.se_diff;

    out.t_stat = (out.se1 > 1e-14) ? (out.diff / out.se1) : 0.0;
    out.p_lower = student_t_cdf(out.t_stat, out.df);
    out.p_two = student_t_pval(out.t_stat, out.df);
    out.p_upper = 1.0 - out.p_lower;

    out.success = true;
    return true;
}

// Two-sample t-test (independent)
bool compute_ttest_two(const double* g1, int n1, const double* g2, int n2, bool unequal_var, TTestResult& out) {
    if (!g1 || !g2 || n1 < 2 || n2 < 2) {
        out.success = false;
        out.error_message = "Both group sizes must be at least 2";
        return false;
    }

    DescriptiveStats s1, s2;
    if (!compute_summary(g1, n1, s1) || !compute_summary(g2, n2, s2)) {
        out.success = false;
        out.error_message = "Error computing group statistics";
        return false;
    }

    out.is_two_sample = true;
    out.unequal_var = unequal_var;
    out.n1 = s1.count;
    out.n2 = s2.count;
    out.mean1 = s1.mean;
    out.mean2 = s2.mean;
    out.sd1 = s1.std_dev;
    out.sd2 = s2.std_dev;
    out.se1 = s1.std_dev / std::sqrt(s1.count);
    out.se2 = s2.std_dev / std::sqrt(s2.count);

    double tc1 = student_t_crit(0.05, s1.count - 1);
    double tc2 = student_t_crit(0.05, s2.count - 1);
    out.ci1_low = out.mean1 - tc1 * out.se1;
    out.ci1_high = out.mean1 + tc1 * out.se1;
    out.ci2_low = out.mean2 - tc2 * out.se2;
    out.ci2_high = out.mean2 + tc2 * out.se2;

    out.diff = out.mean1 - out.mean2;

    if (!unequal_var) {
        // Pooled equal variances
        double sp2 = ((s1.count - 1) * s1.variance + (s2.count - 1) * s2.variance) / (s1.count + s2.count - 2);
        out.se_diff = std::sqrt(sp2 * (1.0 / s1.count + 1.0 / s2.count));
        out.df = s1.count + s2.count - 2;
    } else {
        // Welch-Satterthwaite unequal variances
        double v1_n = s1.variance / s1.count;
        double v2_n = s2.variance / s2.count;
        out.se_diff = std::sqrt(v1_n + v2_n);
        double num = (v1_n + v2_n) * (v1_n + v2_n);
        double den = (v1_n * v1_n) / (s1.count - 1) + (v2_n * v2_n) / (s2.count - 1);
        out.df = (den > 1e-14) ? (num / den) : (s1.count + s2.count - 2);
    }

    double tc_diff = student_t_crit(0.05, out.df);
    out.diff_ci_low = out.diff - tc_diff * out.se_diff;
    out.diff_ci_high = out.diff + tc_diff * out.se_diff;

    out.t_stat = (out.se_diff > 1e-14) ? (out.diff / out.se_diff) : 0.0;
    out.p_lower = student_t_cdf(out.t_stat, out.df);
    out.p_two = student_t_pval(out.t_stat, out.df);
    out.p_upper = 1.0 - out.p_lower;

    out.success = true;
    return true;
}

} // namespace statengine
