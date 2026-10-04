#include <jni.h>
#include "stat_engine.h"
#include "dta_reader.h"
#include "panel_mle.h"
#include <vector>
#include <cmath>

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_ccs_statisticstudio_engine_NativeStatEngine_nativeComputeSummary(
        JNIEnv* env,
        jclass /* clazz */,
        jdoubleArray j_data,
        jdoubleArray j_out_stats) {

    jsize n = env->GetArrayLength(j_data);
    if (n <= 0) return JNI_FALSE;

    jdouble* data = env->GetDoubleArrayElements(j_data, nullptr);
    if (!data) return JNI_FALSE;

    statengine::DescriptiveStats stats;
    bool ok = statengine::compute_summary(data, n, stats);
    env->ReleaseDoubleArrayElements(j_data, data, JNI_ABORT);

    if (!ok) return JNI_FALSE;

    jdouble out[18];
    out[0]  = static_cast<double>(stats.count);
    out[1]  = stats.sum;
    out[2]  = stats.mean;
    out[3]  = stats.variance;
    out[4]  = stats.std_dev;
    out[5]  = stats.min;
    out[6]  = stats.max;
    out[7]  = stats.skewness;
    out[8]  = stats.kurtosis;
    out[9]  = stats.p1;
    out[10] = stats.p5;
    out[11] = stats.p10;
    out[12] = stats.p25;
    out[13] = stats.p50;
    out[14] = stats.p75;
    out[15] = stats.p90;
    out[16] = stats.p95;
    out[17] = stats.p99;

    env->SetDoubleArrayRegion(j_out_stats, 0, 18, out);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_ccs_statisticstudio_engine_NativeStatEngine_nativeComputeOls(
        JNIEnv* env,
        jclass /* clazz */,
        jdoubleArray j_flat_x,
        jdoubleArray j_y,
        jint n,
        jint k,
        jboolean robust,
        jdoubleArray j_out_scalars,
        jdoubleArray j_out_coeffs,
        jdoubleArray j_out_se,
        jdoubleArray j_out_t,
        jdoubleArray j_out_p,
        jdoubleArray j_out_ci_low,
        jdoubleArray j_out_ci_high,
        jdoubleArray j_out_cov) {

    jdouble* flat_x = env->GetDoubleArrayElements(j_flat_x, nullptr);
    jdouble* y = env->GetDoubleArrayElements(j_y, nullptr);
    if (!flat_x || !y) {
        if (flat_x) env->ReleaseDoubleArrayElements(j_flat_x, flat_x, JNI_ABORT);
        if (y) env->ReleaseDoubleArrayElements(j_y, y, JNI_ABORT);
        return JNI_FALSE;
    }

    std::vector<const double*> x_cols(k);
    for (int j = 0; j < k; ++j) {
        x_cols[j] = flat_x + (j * n);
    }

    statengine::OlsResult result;
    bool ok = statengine::compute_ols(x_cols.data(), y, n, k, robust == JNI_TRUE, result);

    env->ReleaseDoubleArrayElements(j_flat_x, flat_x, JNI_ABORT);
    env->ReleaseDoubleArrayElements(j_y, y, JNI_ABORT);

    if (!ok || !result.success) {
        return JNI_FALSE;
    }

    jdouble scalars[16];
    scalars[0]  = static_cast<double>(result.n_obs);
    scalars[1]  = static_cast<double>(result.k_vars);
    scalars[2]  = result.ss_model;
    scalars[3]  = result.ss_residual;
    scalars[4]  = result.ss_total;
    scalars[5]  = static_cast<double>(result.df_model);
    scalars[6]  = static_cast<double>(result.df_residual);
    scalars[7]  = static_cast<double>(result.df_total);
    scalars[8]  = result.ms_model;
    scalars[9]  = result.ms_residual;
    scalars[10] = result.f_stat;
    scalars[11] = result.prob_f;
    scalars[12] = result.r2;
    scalars[13] = result.adj_r2;
    scalars[14] = result.root_mse;
    scalars[15] = result.is_robust ? 1.0 : 0.0;
    env->SetDoubleArrayRegion(j_out_scalars, 0, 16, scalars);

    int p = k + 1;
    env->SetDoubleArrayRegion(j_out_coeffs,  0, p, result.coefficients.data());
    env->SetDoubleArrayRegion(j_out_se,      0, p, result.std_errors.data());
    env->SetDoubleArrayRegion(j_out_t,       0, p, result.t_stats.data());
    env->SetDoubleArrayRegion(j_out_p,       0, p, result.p_values.data());
    env->SetDoubleArrayRegion(j_out_ci_low,  0, p, result.ci_low.data());
    env->SetDoubleArrayRegion(j_out_ci_high, 0, p, result.ci_high.data());

    if (j_out_cov != nullptr) {
        env->SetDoubleArrayRegion(j_out_cov, 0, p * p, result.cov_matrix.data());
    }

    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_ccs_statisticstudio_engine_NativeStatEngine_nativeComputeCorrelation(
        JNIEnv* env,
        jclass /* clazz */,
        jdoubleArray j_flat_cols,
        jint n,
        jint k,
        jdoubleArray j_out_matrix) {

    jdouble* flat_cols = env->GetDoubleArrayElements(j_flat_cols, nullptr);
    if (!flat_cols) return JNI_FALSE;

    std::vector<const double*> cols(k);
    for (int j = 0; j < k; ++j) {
        cols[j] = flat_cols + (j * n);
    }

    std::vector<double> matrix(k * k, 0.0);
    bool ok = statengine::compute_correlation_matrix(cols.data(), n, k, matrix.data());

    env->ReleaseDoubleArrayElements(j_flat_cols, flat_cols, JNI_ABORT);

    if (!ok) return JNI_FALSE;

    env->SetDoubleArrayRegion(j_out_matrix, 0, k * k, matrix.data());
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_ccs_statisticstudio_engine_NativeStatEngine_nativeComputeTTestOne(
        JNIEnv* env,
        jclass /* clazz */,
        jdoubleArray j_data,
        jdouble mu0,
        jdoubleArray j_out_ttest) {

    jsize n = env->GetArrayLength(j_data);
    if (n < 2) return JNI_FALSE;

    jdouble* data = env->GetDoubleArrayElements(j_data, nullptr);
    if (!data) return JNI_FALSE;

    statengine::TTestResult res;
    bool ok = statengine::compute_ttest_one(data, n, mu0, res);
    env->ReleaseDoubleArrayElements(j_data, data, JNI_ABORT);

    if (!ok || !res.success) return JNI_FALSE;

    jdouble out[16];
    out[0]  = static_cast<double>(res.n1);
    out[1]  = res.mean1;
    out[2]  = res.se1;
    out[3]  = res.sd1;
    out[4]  = res.ci1_low;
    out[5]  = res.ci1_high;
    out[6]  = res.diff;
    out[7]  = res.se_diff;
    out[8]  = res.diff_ci_low;
    out[9]  = res.diff_ci_high;
    out[10] = res.t_stat;
    out[11] = res.df;
    out[12] = res.p_lower;
    out[13] = res.p_two;
    out[14] = res.p_upper;
    out[15] = 0.0; // One-sample flag

    env->SetDoubleArrayRegion(j_out_ttest, 0, 16, out);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_ccs_statisticstudio_engine_NativeStatEngine_nativeComputeTTestTwo(
        JNIEnv* env,
        jclass /* clazz */,
        jdoubleArray j_g1,
        jdoubleArray j_g2,
        jboolean unequal_var,
        jdoubleArray j_out_ttest) {

    jsize n1 = env->GetArrayLength(j_g1);
    jsize n2 = env->GetArrayLength(j_g2);
    if (n1 < 2 || n2 < 2) return JNI_FALSE;

    jdouble* g1 = env->GetDoubleArrayElements(j_g1, nullptr);
    jdouble* g2 = env->GetDoubleArrayElements(j_g2, nullptr);
    if (!g1 || !g2) {
        if (g1) env->ReleaseDoubleArrayElements(j_g1, g1, JNI_ABORT);
        if (g2) env->ReleaseDoubleArrayElements(j_g2, g2, JNI_ABORT);
        return JNI_FALSE;
    }

    statengine::TTestResult res;
    bool ok = statengine::compute_ttest_two(g1, n1, g2, n2, unequal_var == JNI_TRUE, res);

    env->ReleaseDoubleArrayElements(j_g1, g1, JNI_ABORT);
    env->ReleaseDoubleArrayElements(j_g2, g2, JNI_ABORT);

    if (!ok || !res.success) return JNI_FALSE;

    jdouble out[22];
    out[0]  = static_cast<double>(res.n1);
    out[1]  = res.mean1;
    out[2]  = res.se1;
    out[3]  = res.sd1;
    out[4]  = res.ci1_low;
    out[5]  = res.ci1_high;

    out[6]  = static_cast<double>(res.n2);
    out[7]  = res.mean2;
    out[8]  = res.se2;
    out[9]  = res.sd2;
    out[10] = res.ci2_low;
    out[11] = res.ci2_high;

    out[12] = res.diff;
    out[13] = res.se_diff;
    out[14] = res.diff_ci_low;
    out[15] = res.diff_ci_high;

    out[16] = res.t_stat;
    out[17] = res.df;
    out[18] = res.p_lower;
    out[19] = res.p_two;
    out[20] = res.p_upper;
    out[21] = res.unequal_var ? 1.0 : 0.0;

    env->SetDoubleArrayRegion(j_out_ttest, 0, 22, out);
    return JNI_TRUE;
}

JNIEXPORT jdouble JNICALL
Java_com_ccs_statisticstudio_engine_NativeStatEngine_nativeStudentTPval(
        JNIEnv* /* env */,
        jclass /* clazz */,
        jdouble t,
        jdouble df) {
    return statengine::student_t_pval(t, df);
}

JNIEXPORT jdouble JNICALL
Java_com_ccs_statisticstudio_engine_NativeStatEngine_nativeFDistPval(
        JNIEnv* /* env */,
        jclass /* clazz */,
        jdouble f,
        jdouble df1,
        jdouble df2) {
    return statengine::f_distribution_pval(f, df1, df2);
}

} // extern "C"

// =====================================================================
// Accelerated kernels for the panel, MLE and .dta paths
//
// Each entry point mirrors a pure-Java implementation, so the app still works
// when libstatengine.so is unavailable; these exist to keep large datasets fast
// on tablets and Chromebooks rather than to add behaviour.
// =====================================================================

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_ccs_statisticstudio_engine_NativeAccelerator_nativeWithinTransform(
        JNIEnv* env,
        jclass /* clazz */,
        jdoubleArray j_values,
        jint n_obs,
        jint n_cols,
        jintArray j_group_of,
        jint n_groups) {

    if (n_obs <= 0 || n_cols <= 0 || n_groups <= 0) return JNI_FALSE;

    jdouble* values = env->GetDoubleArrayElements(j_values, nullptr);
    jint* groups = env->GetIntArrayElements(j_group_of, nullptr);
    if (!values || !groups) {
        if (values) env->ReleaseDoubleArrayElements(j_values, values, JNI_ABORT);
        if (groups) env->ReleaseIntArrayElements(j_group_of, groups, JNI_ABORT);
        return JNI_FALSE;
    }

    std::vector<int> group_of(groups, groups + n_obs);
    bool ok = statengine::panel_within_transform(values, n_obs, n_cols, group_of.data(), n_groups);

    env->ReleaseIntArrayElements(j_group_of, groups, JNI_ABORT);
    // Copy the transformed values back only when the transform actually succeeded.
    env->ReleaseDoubleArrayElements(j_values, values, ok ? 0 : JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_ccs_statisticstudio_engine_NativeAccelerator_nativeFitBinaryChoice(
        JNIEnv* env,
        jclass /* clazz */,
        jdoubleArray j_x,
        jdoubleArray j_y,
        jint n_obs,
        jint n_cols,
        jint link,
        jboolean robust,
        jdoubleArray j_out_beta,
        jdoubleArray j_out_cov,
        jdoubleArray j_out_scalars) {

    jdouble* x = env->GetDoubleArrayElements(j_x, nullptr);
    jdouble* y = env->GetDoubleArrayElements(j_y, nullptr);
    if (!x || !y) {
        if (x) env->ReleaseDoubleArrayElements(j_x, x, JNI_ABORT);
        if (y) env->ReleaseDoubleArrayElements(j_y, y, JNI_ABORT);
        return JNI_FALSE;
    }

    statengine::MleResult result;
    bool ok = statengine::compute_mle_binary(x, y, n_obs, n_cols, link, robust == JNI_TRUE, result);

    env->ReleaseDoubleArrayElements(j_x, x, JNI_ABORT);
    env->ReleaseDoubleArrayElements(j_y, y, JNI_ABORT);
    if (!ok) return JNI_FALSE;

    const int p = result.n_params;
    if (env->GetArrayLength(j_out_beta) < p ||
        env->GetArrayLength(j_out_cov) < p * p ||
        env->GetArrayLength(j_out_scalars) < 4) {
        return JNI_FALSE;
    }

    env->SetDoubleArrayRegion(j_out_beta, 0, p, result.beta.data());
    env->SetDoubleArrayRegion(j_out_cov, 0, p * p, result.cov.data());

    jdouble scalars[4];
    scalars[0] = result.log_likelihood;
    scalars[1] = result.log_likelihood_null;
    scalars[2] = static_cast<double>(result.iterations);
    scalars[3] = result.converged ? 1.0 : 0.0;
    env->SetDoubleArrayRegion(j_out_scalars, 0, 4, scalars);
    return JNI_TRUE;
}

JNIEXPORT jlong JNICALL
Java_com_ccs_statisticstudio_engine_NativeAccelerator_nativeReadDtaNumericMatrix(
        JNIEnv* env,
        jclass /* clazz */,
        jstring j_path,
        jlong data_offset,
        jlong n_obs,
        jintArray j_type_codes,
        jintArray j_widths,
        jintArray j_wanted,
        jboolean big_endian,
        jdoubleArray j_out) {

    const char* path = env->GetStringUTFChars(j_path, nullptr);
    if (!path) return -1;

    jint* types = env->GetIntArrayElements(j_type_codes, nullptr);
    jint* widths = env->GetIntArrayElements(j_widths, nullptr);
    jint* wanted = env->GetIntArrayElements(j_wanted, nullptr);
    jdouble* out = env->GetDoubleArrayElements(j_out, nullptr);

    jlong produced = -1;
    if (types && widths && wanted && out) {
        const int n_columns = env->GetArrayLength(j_type_codes);
        const int n_wanted = env->GetArrayLength(j_wanted);

        std::vector<statengine::DtaColumn> columns(static_cast<size_t>(n_columns));
        for (int i = 0; i < n_columns; ++i) {
            columns[static_cast<size_t>(i)].type_code = types[i];
            columns[static_cast<size_t>(i)].width = widths[i];
        }
        std::vector<int> want(wanted, wanted + n_wanted);

        statengine::DtaReadResult r = statengine::dta_read_numeric_matrix(
                path, static_cast<long>(data_offset), static_cast<long>(n_obs),
                columns.data(), n_columns, want.data(), n_wanted,
                big_endian == JNI_TRUE, out);
        produced = r.success ? static_cast<jlong>(r.rows_read) : -1;
    }

    if (types) env->ReleaseIntArrayElements(j_type_codes, types, JNI_ABORT);
    if (widths) env->ReleaseIntArrayElements(j_widths, widths, JNI_ABORT);
    if (wanted) env->ReleaseIntArrayElements(j_wanted, wanted, JNI_ABORT);
    if (out) env->ReleaseDoubleArrayElements(j_out, out, produced >= 0 ? 0 : JNI_ABORT);
    env->ReleaseStringUTFChars(j_path, path);

    return produced;
}

} // extern "C"
