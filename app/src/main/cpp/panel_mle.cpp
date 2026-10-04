#include "panel_mle.h"

#include <cmath>
#include <cstring>
#include <vector>

#if defined(__ARM_NEON) || defined(__ARM_NEON__)
#include <arm_neon.h>
#define STATENGINE_SIMD_NEON 1
#elif defined(__SSE2__)
#include <emmintrin.h>
#define STATENGINE_SIMD_SSE2 1
#endif

namespace statengine {

namespace {

constexpr double kEpsProbability = 1e-12;
constexpr int kMaxIterations = 100;
constexpr double kTolerance = 1e-10;

// Sums a contiguous run of doubles.
//
// Vectorised where the target provides it, with a plain scalar fallback so the
// library builds and runs identically on arm64-v8a, armeabi-v7a, x86_64 and x86.
// Chromebooks run the SSE2 path natively rather than through binary translation.
double sum_range(const double* p, int n) {
#if defined(STATENGINE_SIMD_NEON) && defined(__aarch64__)
    float64x2_t acc = vdupq_n_f64(0.0);
    int i = 0;
    for (; i + 2 <= n; i += 2) {
        acc = vaddq_f64(acc, vld1q_f64(p + i));
    }
    double total = vgetq_lane_f64(acc, 0) + vgetq_lane_f64(acc, 1);
    for (; i < n; ++i) total += p[i];
    return total;
#elif defined(STATENGINE_SIMD_SSE2)
    __m128d acc = _mm_setzero_pd();
    int i = 0;
    for (; i + 2 <= n; i += 2) {
        acc = _mm_add_pd(acc, _mm_loadu_pd(p + i));
    }
    double lanes[2];
    _mm_storeu_pd(lanes, acc);
    double total = lanes[0] + lanes[1];
    for (; i < n; ++i) total += p[i];
    return total;
#else
    double total = 0.0;
    for (int i = 0; i < n; ++i) total += p[i];
    return total;
#endif
}

// Dot product of two contiguous runs, the inner loop of every cross-product matrix.
double dot_range(const double* a, const double* b, int n) {
#if defined(STATENGINE_SIMD_NEON) && defined(__aarch64__)
    float64x2_t acc = vdupq_n_f64(0.0);
    int i = 0;
    for (; i + 2 <= n; i += 2) {
        acc = vfmaq_f64(acc, vld1q_f64(a + i), vld1q_f64(b + i));
    }
    double total = vgetq_lane_f64(acc, 0) + vgetq_lane_f64(acc, 1);
    for (; i < n; ++i) total += a[i] * b[i];
    return total;
#elif defined(STATENGINE_SIMD_SSE2)
    __m128d acc = _mm_setzero_pd();
    int i = 0;
    for (; i + 2 <= n; i += 2) {
        acc = _mm_add_pd(acc, _mm_mul_pd(_mm_loadu_pd(a + i), _mm_loadu_pd(b + i)));
    }
    double lanes[2];
    _mm_storeu_pd(lanes, acc);
    double total = lanes[0] + lanes[1];
    for (; i < n; ++i) total += a[i] * b[i];
    return total;
#else
    double total = 0.0;
    for (int i = 0; i < n; ++i) total += a[i] * b[i];
    return total;
#endif
}

// Gauss-Jordan inversion with partial pivoting; false when the matrix is singular.
bool invert(int p, std::vector<double>& a, std::vector<double>& inv) {
    inv.assign(static_cast<size_t>(p) * p, 0.0);
    for (int i = 0; i < p; ++i) {
        inv[static_cast<size_t>(i) * p + i] = 1.0;
    }

    for (int i = 0; i < p; ++i) {
        int pivot = i;
        double best = std::fabs(a[static_cast<size_t>(i) * p + i]);
        for (int r = i + 1; r < p; ++r) {
            double v = std::fabs(a[static_cast<size_t>(r) * p + i]);
            if (v > best) {
                best = v;
                pivot = r;
            }
        }
        if (best < 1e-13) return false;

        if (pivot != i) {
            for (int c = 0; c < p; ++c) {
                std::swap(a[static_cast<size_t>(i) * p + c], a[static_cast<size_t>(pivot) * p + c]);
                std::swap(inv[static_cast<size_t>(i) * p + c], inv[static_cast<size_t>(pivot) * p + c]);
            }
        }

        double diag = a[static_cast<size_t>(i) * p + i];
        for (int c = 0; c < p; ++c) {
            a[static_cast<size_t>(i) * p + c] /= diag;
            inv[static_cast<size_t>(i) * p + c] /= diag;
        }
        for (int r = 0; r < p; ++r) {
            if (r == i) continue;
            double f = a[static_cast<size_t>(r) * p + i];
            if (f == 0.0) continue;
            for (int c = 0; c < p; ++c) {
                a[static_cast<size_t>(r) * p + c] -= f * a[static_cast<size_t>(i) * p + c];
                inv[static_cast<size_t>(r) * p + c] -= f * inv[static_cast<size_t>(i) * p + c];
            }
        }
    }
    return true;
}

inline double clamp_probability(double p) {
    if (p < kEpsProbability) return kEpsProbability;
    if (p > 1.0 - kEpsProbability) return 1.0 - kEpsProbability;
    return p;
}

inline double link_cdf(int link, double eta) {
    if (link == MLE_LINK_LOGIT) {
        if (eta >= 0.0) {
            double e = std::exp(-eta);
            return 1.0 / (1.0 + e);
        }
        double e = std::exp(eta);
        return e / (1.0 + e);
    }
    return normal_cdf(eta);
}

inline double link_pdf(int link, double eta) {
    if (link == MLE_LINK_LOGIT) {
        double p = link_cdf(link, eta);
        return p * (1.0 - p);
    }
    return normal_pdf(eta);
}

} // namespace

double normal_cdf(double z) {
    return 0.5 * std::erfc(-z * M_SQRT1_2);
}

double normal_pdf(double z) {
    static const double kInvSqrt2Pi = 0.39894228040143267794;
    return kInvSqrt2Pi * std::exp(-0.5 * z * z);
}

bool panel_within_transform(double* values,
                            int n_obs,
                            int n_cols,
                            const int* group_of,
                            int n_groups) {
    if (values == nullptr || group_of == nullptr || n_obs <= 0 || n_cols <= 0 || n_groups <= 0) {
        return false;
    }

    std::vector<double> counts(static_cast<size_t>(n_groups), 0.0);
    for (int i = 0; i < n_obs; ++i) {
        int g = group_of[i];
        if (g < 0 || g >= n_groups) return false;
        counts[static_cast<size_t>(g)] += 1.0;
    }

    std::vector<double> means(static_cast<size_t>(n_groups));
    for (int c = 0; c < n_cols; ++c) {
        double* col = values + static_cast<size_t>(c) * n_obs;

        std::fill(means.begin(), means.end(), 0.0);
        for (int i = 0; i < n_obs; ++i) {
            means[static_cast<size_t>(group_of[i])] += col[i];
        }
        for (int g = 0; g < n_groups; ++g) {
            if (counts[static_cast<size_t>(g)] > 0.0) {
                means[static_cast<size_t>(g)] /= counts[static_cast<size_t>(g)];
            }
        }

        const double grand = sum_range(col, n_obs) / n_obs;
        for (int i = 0; i < n_obs; ++i) {
            col[i] = col[i] - means[static_cast<size_t>(group_of[i])] + grand;
        }
    }
    return true;
}

bool compute_mle_binary(const double* x_cols,
                        const double* y,
                        int n_obs,
                        int n_cols,
                        int link,
                        bool robust,
                        MleResult& out) {
    out.success = false;
    out.converged = false;
    out.iterations = 0;

    if (x_cols == nullptr || y == nullptr || n_obs <= 0 || n_cols < 0) {
        out.error_message = "invalid arguments";
        return false;
    }

    const int p = n_cols + 1;
    if (n_obs <= p) {
        out.error_message = "insufficient observations";
        return false;
    }

    // Regressor matrix with the intercept materialised as its final column, so the
    // coefficient ordering matches the Java side exactly.
    std::vector<double> z(static_cast<size_t>(p) * n_obs);
    for (int c = 0; c < n_cols; ++c) {
        std::memcpy(z.data() + static_cast<size_t>(c) * n_obs,
                    x_cols + static_cast<size_t>(c) * n_obs,
                    sizeof(double) * static_cast<size_t>(n_obs));
    }
    for (int i = 0; i < n_obs; ++i) {
        z[static_cast<size_t>(n_cols) * n_obs + i] = 1.0;
    }

    int ones = 0;
    for (int i = 0; i < n_obs; ++i) {
        if (y[i] != 0.0) ++ones;
    }
    if (ones == 0 || ones == n_obs) {
        out.error_message = "outcome does not vary";
        return false;
    }

    // Start from the intercept that reproduces the unconditional success rate, which
    // puts the first Newton step close to the optimum and keeps the count low.
    const double p_bar = static_cast<double>(ones) / n_obs;
    std::vector<double> beta(static_cast<size_t>(p), 0.0);
    if (link == MLE_LINK_LOGIT) {
        beta[static_cast<size_t>(n_cols)] = std::log(p_bar / (1.0 - p_bar));
    } else {
        // Inverse normal CDF by bisection: cheap, and exact enough for a starting value.
        double lo = -8.0;
        double hi = 8.0;
        for (int it = 0; it < 60; ++it) {
            double mid = 0.5 * (lo + hi);
            if (normal_cdf(mid) < p_bar) lo = mid; else hi = mid;
        }
        beta[static_cast<size_t>(n_cols)] = 0.5 * (lo + hi);
    }

    std::vector<double> eta(static_cast<size_t>(n_obs));
    std::vector<double> prob(static_cast<size_t>(n_obs));
    std::vector<double> score(static_cast<size_t>(p));
    std::vector<double> xwx(static_cast<size_t>(p) * p);
    std::vector<double> inv_hessian(static_cast<size_t>(p) * p);
    std::vector<double> weighted(static_cast<size_t>(n_obs));

    double log_lik = -INFINITY;

    for (int iter = 1; iter <= kMaxIterations; ++iter) {
        out.iterations = iter;

        for (int i = 0; i < n_obs; ++i) {
            double e = 0.0;
            for (int j = 0; j < p; ++j) {
                e += beta[static_cast<size_t>(j)] * z[static_cast<size_t>(j) * n_obs + i];
            }
            eta[static_cast<size_t>(i)] = e;
            prob[static_cast<size_t>(i)] = clamp_probability(link_cdf(link, e));
        }

        std::fill(score.begin(), score.end(), 0.0);
        std::fill(xwx.begin(), xwx.end(), 0.0);

        // Per-observation weight and score contribution of the Fisher-scoring step.
        std::vector<double> w(static_cast<size_t>(n_obs));
        std::vector<double> s(static_cast<size_t>(n_obs));
        for (int i = 0; i < n_obs; ++i) {
            double pi = prob[static_cast<size_t>(i)];
            double variance = pi * (1.0 - pi);
            if (variance < kEpsProbability) variance = kEpsProbability;
            double phi = link_pdf(link, eta[static_cast<size_t>(i)]);
            w[static_cast<size_t>(i)] = (phi * phi) / variance;
            s[static_cast<size_t>(i)] = phi * (y[i] - pi) / variance;
        }

        for (int j1 = 0; j1 < p; ++j1) {
            const double* c1 = z.data() + static_cast<size_t>(j1) * n_obs;
            score[static_cast<size_t>(j1)] = dot_range(c1, s.data(), n_obs);

            for (int i = 0; i < n_obs; ++i) {
                weighted[static_cast<size_t>(i)] = w[static_cast<size_t>(i)] * c1[i];
            }
            for (int j2 = j1; j2 < p; ++j2) {
                const double* c2 = z.data() + static_cast<size_t>(j2) * n_obs;
                double v = dot_range(weighted.data(), c2, n_obs);
                xwx[static_cast<size_t>(j1) * p + j2] = v;
                xwx[static_cast<size_t>(j2) * p + j1] = v;
            }
        }

        std::vector<double> work = xwx;
        if (!invert(p, work, inv_hessian)) {
            out.error_message = "information matrix is singular";
            return false;
        }

        double max_step = 0.0;
        for (int j = 0; j < p; ++j) {
            double step = 0.0;
            for (int l = 0; l < p; ++l) {
                step += inv_hessian[static_cast<size_t>(j) * p + l] * score[static_cast<size_t>(l)];
            }
            beta[static_cast<size_t>(j)] += step;
            double scaled = std::fabs(step) / (1.0 + std::fabs(beta[static_cast<size_t>(j)]));
            if (scaled > max_step) max_step = scaled;
        }

        double new_log_lik = 0.0;
        for (int i = 0; i < n_obs; ++i) {
            double e = 0.0;
            for (int j = 0; j < p; ++j) {
                e += beta[static_cast<size_t>(j)] * z[static_cast<size_t>(j) * n_obs + i];
            }
            double pi = clamp_probability(link_cdf(link, e));
            new_log_lik += (y[i] != 0.0) ? std::log(pi) : std::log(1.0 - pi);
        }

        bool converged = max_step < kTolerance ||
                (std::isfinite(log_lik) &&
                 std::fabs(new_log_lik - log_lik) < 1e-12 * (1.0 + std::fabs(new_log_lik)));
        log_lik = new_log_lik;
        if (converged) {
            out.converged = true;
            break;
        }
    }

    // Refresh the index at the converged coefficients before building the variance matrix.
    for (int i = 0; i < n_obs; ++i) {
        double e = 0.0;
        for (int j = 0; j < p; ++j) {
            e += beta[static_cast<size_t>(j)] * z[static_cast<size_t>(j) * n_obs + i];
        }
        eta[static_cast<size_t>(i)] = e;
        prob[static_cast<size_t>(i)] = clamp_probability(link_cdf(link, e));
    }

    std::vector<double> cov = inv_hessian;
    if (robust) {
        std::vector<double> meat(static_cast<size_t>(p) * p, 0.0);
        for (int i = 0; i < n_obs; ++i) {
            double pi = prob[static_cast<size_t>(i)];
            double variance = pi * (1.0 - pi);
            if (variance < kEpsProbability) variance = kEpsProbability;
            double si = link_pdf(link, eta[static_cast<size_t>(i)]) * (y[i] - pi) / variance;
            for (int j1 = 0; j1 < p; ++j1) {
                double a = si * z[static_cast<size_t>(j1) * n_obs + i];
                if (a == 0.0) continue;
                for (int j2 = j1; j2 < p; ++j2) {
                    double v = a * si * z[static_cast<size_t>(j2) * n_obs + i];
                    meat[static_cast<size_t>(j1) * p + j2] += v;
                }
            }
        }
        for (int j1 = 0; j1 < p; ++j1) {
            for (int j2 = 0; j2 < j1; ++j2) {
                meat[static_cast<size_t>(j1) * p + j2] = meat[static_cast<size_t>(j2) * p + j1];
            }
        }

        std::vector<double> tmp(static_cast<size_t>(p) * p, 0.0);
        for (int i = 0; i < p; ++i) {
            for (int l = 0; l < p; ++l) {
                double a = inv_hessian[static_cast<size_t>(i) * p + l];
                if (a == 0.0) continue;
                for (int j = 0; j < p; ++j) {
                    tmp[static_cast<size_t>(i) * p + j] += a * meat[static_cast<size_t>(l) * p + j];
                }
            }
        }
        std::fill(cov.begin(), cov.end(), 0.0);
        for (int i = 0; i < p; ++i) {
            for (int l = 0; l < p; ++l) {
                double a = tmp[static_cast<size_t>(i) * p + l];
                if (a == 0.0) continue;
                for (int j = 0; j < p; ++j) {
                    cov[static_cast<size_t>(i) * p + j] += a * inv_hessian[static_cast<size_t>(l) * p + j];
                }
            }
        }
        const double scale = static_cast<double>(n_obs) / static_cast<double>(n_obs - p);
        for (size_t i = 0; i < cov.size(); ++i) {
            cov[i] *= scale;
        }
    }

    out.n_obs = n_obs;
    out.n_params = p;
    out.beta = beta;
    out.cov = cov;
    out.log_likelihood = log_lik;
    out.log_likelihood_null = ones * std::log(p_bar) + (n_obs - ones) * std::log(1.0 - p_bar);
    out.success = true;
    return true;
}

} // namespace statengine
