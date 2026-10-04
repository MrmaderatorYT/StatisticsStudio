package com.ccs.statisticstudio.engine;

/**
 * Optional C++ acceleration for the heaviest kernels: the panel within transformation,
 * the binary-choice likelihood, and bulk numeric reads from a memory-mapped {@code .dta}
 * file.
 *
 * <p>Every method here has an exact pure-Java counterpart. The native library is a
 * performance layer, never a correctness dependency: when {@code libstatengine.so} is
 * missing — a JVM unit-test run, or an ABI the build did not target — each entry point
 * reports itself unavailable and the caller falls back to Java. That is why the whole
 * feature set stays testable off-device.
 *
 * <p>The library is built for {@code arm64-v8a}, {@code armeabi-v7a}, {@code x86_64} and
 * {@code x86}, so Intel and AMD Chromebooks execute it natively instead of through binary
 * translation.
 */
public final class NativeAccelerator {

    /** Link codes shared with the C++ side. */
    public static final int LINK_LOGIT = 0;
    public static final int LINK_PROBIT = 1;

    private static final boolean AVAILABLE = tryLoad();

    private NativeAccelerator() {
    }

    private static boolean tryLoad() {
        try {
            System.loadLibrary("statengine");
            return true;
        } catch (Throwable t) {
            // Expected on the JVM and on any ABI the library was not built for.
            return false;
        }
    }

    /** True when the native library loaded and its kernels can be called. */
    public static boolean isAvailable() {
        return AVAILABLE;
    }

    /**
     * Applies the within transformation in place: every column becomes its deviation
     * from the panel mean, with the grand mean added back.
     *
     * @param values   column-major data, {@code nCols} blocks of {@code nObs} doubles
     * @param groupOf  panel index of every observation, in {@code [0, nGroups)}
     * @return {@code false} when the native path is unavailable or refused the input,
     *         in which case {@code values} is untouched and the caller must use Java
     */
    public static boolean withinTransform(double[] values, int nObs, int nCols,
                                          int[] groupOf, int nGroups) {
        if (!AVAILABLE) return false;
        try {
            return nativeWithinTransform(values, nObs, nCols, groupOf, nGroups);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Coefficients, variance matrix and fit statistics returned by the native MLE. */
    public static class BinaryChoiceFit {
        public double[] beta;
        /** Row-major, {@code p * p} where {@code p = nCols + 1}. */
        public double[] covariance;
        public double logLikelihood;
        public double logLikelihoodNull;
        public int iterations;
        public boolean converged;
    }

    /**
     * Fits a logit or probit model natively.
     *
     * @return the fit, or {@code null} when the native path is unavailable or failed
     */
    public static BinaryChoiceFit fitBinaryChoice(double[] xColumnMajor, double[] y,
                                                  int nObs, int nCols, int link, boolean robust) {
        if (!AVAILABLE) return null;
        int p = nCols + 1;
        double[] beta = new double[p];
        double[] cov = new double[p * p];
        double[] scalars = new double[4];
        try {
            if (!nativeFitBinaryChoice(xColumnMajor, y, nObs, nCols, link, robust, beta, cov, scalars)) {
                return null;
            }
        } catch (Throwable t) {
            return null;
        }

        BinaryChoiceFit fit = new BinaryChoiceFit();
        fit.beta = beta;
        fit.covariance = cov;
        fit.logLikelihood = scalars[0];
        fit.logLikelihoodNull = scalars[1];
        fit.iterations = (int) scalars[2];
        fit.converged = scalars[3] != 0.0;
        return fit;
    }

    /**
     * Reads the numeric columns of a {@code .dta} data matrix through {@code mmap}.
     *
     * <p>The file is mapped rather than copied, so only the pages actually touched are
     * faulted in and a large panel costs address space instead of Java heap.
     *
     * @param wanted indices into {@code typeCodes} of the numeric columns to extract
     * @param out    destination for {@code wanted.length * nObs} doubles, column-major
     * @return the number of observations read, or -1 when the native path did not run
     */
    public static long readDtaNumericMatrix(String path, long dataOffset, long nObs,
                                            int[] typeCodes, int[] widths, int[] wanted,
                                            boolean bigEndian, double[] out) {
        if (!AVAILABLE) return -1;
        try {
            return nativeReadDtaNumericMatrix(path, dataOffset, nObs, typeCodes, widths,
                    wanted, bigEndian, out);
        } catch (Throwable t) {
            return -1;
        }
    }

    // ---- Native entry points ----

    private static native boolean nativeWithinTransform(double[] values, int nObs, int nCols,
                                                        int[] groupOf, int nGroups);

    private static native boolean nativeFitBinaryChoice(double[] x, double[] y, int nObs, int nCols,
                                                        int link, boolean robust,
                                                        double[] outBeta, double[] outCov,
                                                        double[] outScalars);

    private static native long nativeReadDtaNumericMatrix(String path, long dataOffset, long nObs,
                                                          int[] typeCodes, int[] widths, int[] wanted,
                                                          boolean bigEndian, double[] out);
}
