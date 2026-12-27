package com.ccs.statisticstudio.commands;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Holds Stata's stored results: the {@code r()} bucket filled by ordinary
 * ("r-class") commands such as {@code summarize} and {@code tabulate}, and the
 * {@code e()} bucket filled by estimation ("e-class") commands such as
 * {@code regress}, {@code logit} and {@code xtreg}.
 *
 * <p>Mirroring Stata: every r-class command wipes {@code r()} before storing its own
 * results, while {@code e()} survives until the next estimation command runs. That is
 * what makes idioms such as
 * <pre>
 *   summarize price
 *   generate z_price = (price - r(mean)) / r(sd)
 * </pre>
 * behave the same way here as on the desktop.
 */
public class ReturnContext {

    private final Map<String, Double> rScalars = new LinkedHashMap<>();
    private final Map<String, String> rMacros = new LinkedHashMap<>();
    private final Map<String, double[][]> rMatrices = new LinkedHashMap<>();

    private final Map<String, Double> eScalars = new LinkedHashMap<>();
    private final Map<String, String> eMacros = new LinkedHashMap<>();
    private final Map<String, double[][]> eMatrices = new LinkedHashMap<>();

    /** What the last {@code capture} left: 0 when its command worked, the error code otherwise. */
    private int returnCode;

    public void setReturnCode(int returnCode) {
        this.returnCode = returnCode;
    }

    // ---- r() ----

    public void clearR() {
        rScalars.clear();
        rMacros.clear();
        rMatrices.clear();
    }

    public void setR(String name, double value) {
        if (name != null) rScalars.put(name.trim().toLowerCase(Locale.US), value);
    }

    public void setRMacro(String name, String value) {
        if (name != null) rMacros.put(name.trim().toLowerCase(Locale.US), value == null ? "" : value);
    }

    public void setRMatrix(String name, double[][] value) {
        if (name != null) rMatrices.put(name.trim().toLowerCase(Locale.US), value);
    }

    /** Returns the stored scalar, or NaN (Stata's missing) when it was never set. */
    public double getR(String name) {
        Double v = rScalars.get(key(name));
        return (v != null) ? v : Double.NaN;
    }

    public boolean hasR(String name) {
        return rScalars.containsKey(key(name)) || rMacros.containsKey(key(name));
    }

    public String getRMacro(String name) {
        String v = rMacros.get(key(name));
        return (v != null) ? v : "";
    }

    public double[][] getRMatrix(String name) {
        return rMatrices.get(key(name));
    }

    public Map<String, Double> getRScalars() {
        return new LinkedHashMap<>(rScalars);
    }

    public Map<String, String> getRMacros() {
        return new LinkedHashMap<>(rMacros);
    }

    // ---- e() ----

    public void clearE() {
        eScalars.clear();
        eMacros.clear();
        eMatrices.clear();
    }

    public void setE(String name, double value) {
        if (name != null) eScalars.put(key(name), value);
    }

    public void setEMacro(String name, String value) {
        if (name != null) eMacros.put(key(name), value == null ? "" : value);
    }

    public void setEMatrix(String name, double[][] value) {
        if (name != null) eMatrices.put(key(name), value);
    }

    public double getE(String name) {
        Double v = eScalars.get(key(name));
        return (v != null) ? v : Double.NaN;
    }

    public boolean hasE(String name) {
        return eScalars.containsKey(key(name)) || eMacros.containsKey(key(name)) || eMatrices.containsKey(key(name));
    }

    public String getEMacro(String name) {
        String v = eMacros.get(key(name));
        return (v != null) ? v : "";
    }

    public double[][] getEMatrix(String name) {
        return eMatrices.get(key(name));
    }

    public Map<String, Double> getEScalars() {
        return new LinkedHashMap<>(eScalars);
    }

    public Map<String, String> getEMacros() {
        return new LinkedHashMap<>(eMacros);
    }

    /**
     * Resolves a stored-result reference written as it appears in an expression:
     * {@code r(mean)}, {@code e(r2)}, {@code _b[mpg]} or {@code _se[mpg]}.
     *
     * @return the value, or {@code null} when {@code token} is not a stored-result reference
     */
    public Double resolveReference(String token) {
        if (token == null) return null;
        String t = token.trim();
        String lower = t.toLowerCase(Locale.US);
        if (t.equals("_rc")) return (double) returnCode;
        if (lower.startsWith("r(") && t.endsWith(")")) {
            return getR(t.substring(2, t.length() - 1));
        }
        if (lower.startsWith("e(") && t.endsWith(")")) {
            return getE(t.substring(2, t.length() - 1));
        }
        if ((lower.startsWith("_b[") || lower.startsWith("_se[")) && t.endsWith("]")) {
            int open = t.indexOf('[');
            String varName = t.substring(open + 1, t.length() - 1).trim();
            String prefix = lower.startsWith("_b[") ? "b_" : "se_";
            double v = getE(prefix + varName.toLowerCase(Locale.US));
            return v;
        }
        return null;
    }

    public void clearAll() {
        clearR();
        clearE();
    }

    private static String key(String name) {
        return (name == null) ? "" : name.trim().toLowerCase(Locale.US);
    }
}
