package com.ccs.statisticstudio.parser;

import com.ccs.statisticstudio.commands.ReturnContext;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import com.ccs.statisticstudio.engine.Distributions;
import java.util.HashMap;
import java.util.Map;
import com.ccs.statisticstudio.engine.TimeSeriesIndex;

/**
 * Evaluates Stata expressions: the right-hand side of {@code generate} and
 * {@code replace}, the condition of an {@code if} qualifier, and the argument of
 * {@code local x = ...}.
 *
 * <p>Beyond arithmetic and the mathematical functions, the evaluator resolves stored
 * results ({@code r(mean)}, {@code e(r2)}, {@code _b[mpg]}) and compares strings, so that
 * conditions such as {@code if make == "Volvo"} behave the way a user expects rather than
 * silently evaluating to missing.
 *
 * <p>Missing propagates the way Stata defines it: arithmetic on a missing value yields
 * missing, and a comparison involving missing yields false.
 */
public class ExpressionEvaluator {

    private static final Random RANDOM = new Random();

    /**
     * The groups captured by the most recent {@code regexm}, which is what {@code regexs}
     * reads. Stata works the same way — {@code regexs} is only meaningful straight after a
     * successful {@code regexm} — and it is per-thread here because commands run on a
     * worker while the interface may evaluate an expression of its own.
     */
    private static final ThreadLocal<java.util.regex.Matcher> lastMatch = new ThreadLocal<>();

    /**
     * Reseeds the generator behind {@code runiform()} and {@code rnormal()}.
     *
     * <p>{@code set seed} exists so that a simulation is reproducible; without this the
     * option would parse and then quietly do nothing.
     */
    public static void setSeed(long seed) {
        RANDOM.setSeed(seed);
    }

    /**
     * Supplies the values of {@code _n} and {@code _N} for one observation.
     *
     * <p>Without a context these are the position in the dataset and the number of
     * observations. Under a {@code by:} prefix they become the position within the group
     * and the size of that group, which is the whole point of writing
     * {@code by id: gen t = _n}.
     */
    public interface ObsContext {
        /** Value of {@code _n} at the given 0-based row. */
        int obsNumber(int row);

        /** Value of {@code _N} at the given 0-based row. */
        int obsTotal(int row);

        /**
         * Maps a subscript written in {@code x[j]} onto an absolute row.
         *
         * <p>Under a {@code by:} prefix a subscript counts within the group, so
         * {@code price[_n-1]} is the previous observation <em>of that group</em> rather
         * than of the dataset. Outside a group the two coincide, which is the default.
         *
         * @param row      the observation being evaluated, 0-based
         * @param position the 1-based subscript, already evaluated
         * @return the absolute 0-based row, or {@code -1} when the subscript is out of range
         */
        default int resolveSubscript(int row, int position) {
            return position - 1;
        }
    }

    /**
     * Evaluates {@code expression} for one observation.
     *
     * <p>Returns 1.0 / 0.0 for conditions and the numeric result for arithmetic;
     * {@link StatMissingValue#SYSTEM} when the result is missing.
     */
    public static double evaluateForRow(String expression, DataFrame df, int rowIndex) {
        return evaluateForRow(expression, df, rowIndex, null);
    }

    /**
     * Evaluates {@code expression} for one observation, resolving {@code r()} and
     * {@code e()} references against {@code returns}.
     */
    public static double evaluateForRow(String expression, DataFrame df, int rowIndex, ReturnContext returns) {
        return evaluateForRow(expression, df, rowIndex, returns, null);
    }

    /**
     * Evaluates {@code expression} for one observation, taking {@code _n} and {@code _N}
     * from {@code obs} rather than from the position in the dataset.
     */
    public static double evaluateForRow(String expression, DataFrame df, int rowIndex,
                                        ReturnContext returns, ObsContext obs) {
        if (expression == null || expression.trim().isEmpty()) {
            return 1.0; // An absent condition matches every observation.
        }

        String exp = expression.trim();

        // Logical OR has the lowest precedence.
        List<String> orParts = splitByOperator(exp, '|');
        if (orParts.size() > 1) {
            for (String part : orParts) {
                double val = evaluateForRow(part, df, rowIndex, returns, obs);
                if (!Double.isNaN(val) && val != 0.0) return 1.0;
            }
            return 0.0;
        }

        List<String> andParts = splitByOperator(exp, '&');
        if (andParts.size() > 1) {
            for (String part : andParts) {
                double val = evaluateForRow(part, df, rowIndex, returns, obs);
                if (Double.isNaN(val) || val == 0.0) return 0.0;
            }
            return 1.0;
        }

        // Logical negation binds tighter than the connectives but looser than comparison.
        if (exp.startsWith("!") && !exp.startsWith("!=")) {
            double inner = evaluateForRow(exp.substring(1).trim(), df, rowIndex, returns, obs);
            return (!Double.isNaN(inner) && inner != 0.0) ? 0.0 : 1.0;
        }
        if (exp.startsWith("~") && !exp.startsWith("~=")) {
            double inner = evaluateForRow(exp.substring(1).trim(), df, rowIndex, returns, obs);
            return (!Double.isNaN(inner) && inner != 0.0) ? 0.0 : 1.0;
        }

        String[] compOps = {"==", "!=", "~=", "<=", ">=", "<", ">"};
        for (String op : compOps) {
            int opIdx = findTopLevelOperator(exp, op);
            if (opIdx < 0) continue;

            String left = exp.substring(0, opIdx).trim();
            String right = exp.substring(opIdx + op.length()).trim();

            // A quoted literal or a string column on either side means a text comparison.
            if (isStringOperand(left, df) || isStringOperand(right, df)) {
                String l = stringValueOf(left, df, rowIndex, returns, obs);
                String r = stringValueOf(right, df, rowIndex, returns, obs);
                boolean eq = l.equals(r);
                switch (op) {
                    case "==": return eq ? 1.0 : 0.0;
                    case "!=":
                    case "~=": return eq ? 0.0 : 1.0;
                    case "<": return (l.compareTo(r) < 0) ? 1.0 : 0.0;
                    case "<=": return (l.compareTo(r) <= 0) ? 1.0 : 0.0;
                    case ">": return (l.compareTo(r) > 0) ? 1.0 : 0.0;
                    case ">=": return (l.compareTo(r) >= 0) ? 1.0 : 0.0;
                    default: return 0.0;
                }
            }

            double lVal = evaluateForRow(left, df, rowIndex, returns, obs);
            double rVal = evaluateForRow(right, df, rowIndex, returns, obs);

            // Stata orders missing above every number, so "x > 100" is true for a
            // missing x. Equality against the missing literal still works.
            boolean lMissing = Double.isNaN(lVal);
            boolean rMissing = Double.isNaN(rVal);
            if (lMissing || rMissing) {
                switch (op) {
                    case "==": return (lMissing && rMissing) ? 1.0 : 0.0;
                    case "!=":
                    case "~=": return (lMissing && rMissing) ? 0.0 : 1.0;
                    // Missing sorts above every number, and two missings are equal, so
                    // the weak comparisons are true when both sides are missing. This is
                    // what makes the idiomatic "drop if x >= ." select missing values.
                    case ">": return (lMissing && !rMissing) ? 1.0 : 0.0;
                    case ">=": return lMissing ? 1.0 : 0.0;
                    case "<": return (rMissing && !lMissing) ? 1.0 : 0.0;
                    case "<=": return rMissing ? 1.0 : 0.0;
                    default: return 0.0;
                }
            }

            boolean res;
            switch (op) {
                case "==": res = Math.abs(lVal - rVal) < 1e-9; break;
                case "!=":
                case "~=": res = Math.abs(lVal - rVal) >= 1e-9; break;
                case "<=": res = lVal <= rVal + 1e-9; break;
                case ">=": res = lVal >= rVal - 1e-9; break;
                case "<": res = lVal < rVal - 1e-9; break;
                case ">": res = lVal > rVal + 1e-9; break;
                default: res = false;
            }
            return res ? 1.0 : 0.0;
        }

        return evalArithmetic(exp, df, rowIndex, returns, obs);
    }

    /**
     * Evaluates an expression that does not depend on a particular observation, such as
     * a {@code while} condition or the right-hand side of {@code local n = _N}.
     */
    public static double evaluateScalar(String expression, DataFrame df, ReturnContext returns) {
        DataFrame frame = (df != null) ? df : new DataFrame("empty");
        int row = (frame.getRowCount() > 0) ? 0 : -1;
        if (row < 0) {
            // With no observations there is nothing for a variable reference to read, but
            // constants, macros and stored results still evaluate.
            return evaluateForRow(expression, frame, 0, returns);
        }
        return evaluateForRow(expression, frame, row, returns);
    }

    /** Functions whose result is text, so that a comparison with them compares text. */
    private static final java.util.Set<String> TEXT_FUNCTIONS = new java.util.HashSet<>(java.util.Arrays.asList(
            "substr", "upper", "strupper", "lower", "strlower", "trim", "strtrim", "ltrim", "rtrim", "proper", "string", "word", "regexs", "regexr", "subinstr"));

    private static boolean isStringOperand(String token, DataFrame df) {
        String t = token.trim();
        if (t.startsWith("\"") && t.endsWith("\"") && t.length() >= 2) return true;
        int open = t.indexOf('(');
        if (open > 0 && t.endsWith(")") && TEXT_FUNCTIONS.contains(t.substring(0, open).trim().toLowerCase(Locale.US))
                && isMatchingOuterParens(t.substring(open))) return true;
        Series s = df.getColumn(t);
        return s != null && !s.isNumeric();
    }

    private static String stringValueOf(String token, DataFrame df, int rowIndex, ReturnContext returns,
                                        ObsContext obs) {
        String t = token.trim();
        if (t.startsWith("\"") && t.endsWith("\"") && t.length() >= 2) {
            return t.substring(1, t.length() - 1);
        }
        Series s = df.getColumn(t);
        if (s != null && rowIndex >= 0 && rowIndex < s.size()) {
            return s.getString(rowIndex);
        }
        if (t.indexOf('(') >= 0 || findTopLevelStringPlus(t) > 0) {
            String v = evaluateStringForRow(t, df, rowIndex, returns, obs);
            return v == null ? "" : v;
        }
        return t;
    }

    private static double evalArithmetic(String exp, DataFrame df, int rowIndex, ReturnContext returns, ObsContext obs) {
        exp = exp.trim();
        if (exp.isEmpty()) return StatMissingValue.SYSTEM;

        if (exp.startsWith("(") && exp.endsWith(")") && isMatchingOuterParens(exp)) {
            // Back to the top of the grammar, not back into arithmetic: what is inside
            // brackets is a whole expression and may be a comparison or a connective.
            // Recursing into arithmetic instead made the idiomatic
            // `gen adult = 1 + (age > 18)' silently produce missing.
            return evaluateForRow(exp.substring(1, exp.length() - 1), df, rowIndex, returns, obs);
        }

        int addSubIdx = findLastAddSub(exp);
        if (addSubIdx > 0) {
            char op = exp.charAt(addSubIdx);
            double left = evalArithmetic(exp.substring(0, addSubIdx), df, rowIndex, returns, obs);
            double right = evalArithmetic(exp.substring(addSubIdx + 1), df, rowIndex, returns, obs);
            if (Double.isNaN(left) || Double.isNaN(right)) return StatMissingValue.SYSTEM;
            return (op == '+') ? (left + right) : (left - right);
        }

        int mulDivIdx = findLastMulDiv(exp);
        if (mulDivIdx >= 0) {
            char op = exp.charAt(mulDivIdx);
            double left = evalArithmetic(exp.substring(0, mulDivIdx), df, rowIndex, returns, obs);
            double right = evalArithmetic(exp.substring(mulDivIdx + 1), df, rowIndex, returns, obs);
            if (Double.isNaN(left) || Double.isNaN(right)) return StatMissingValue.SYSTEM;
            if (op == '/') {
                if (Math.abs(right) < 1e-15) return StatMissingValue.SYSTEM;
                return left / right;
            }
            return left * right;
        }

        if (exp.startsWith("-")) {
            double v = evalArithmetic(exp.substring(1), df, rowIndex, returns, obs);
            return Double.isNaN(v) ? StatMissingValue.SYSTEM : -v;
        }
        if (exp.startsWith("+")) {
            return evalArithmetic(exp.substring(1), df, rowIndex, returns, obs);
        }

        int powIdx = findTopLevelOperator(exp, "^");
        if (powIdx >= 0) {
            double left = evalArithmetic(exp.substring(0, powIdx), df, rowIndex, returns, obs);
            double right = evalArithmetic(exp.substring(powIdx + 1), df, rowIndex, returns, obs);
            if (Double.isNaN(left) || Double.isNaN(right)) return StatMissingValue.SYSTEM;
            return Math.pow(left, right);
        }

        Double funcValue = evalFunction(exp, df, rowIndex, returns, obs);
        if (funcValue != null) return funcValue;

        return evalAtom(exp, df, rowIndex, returns, obs);
    }

    /** Evaluates {@code name(args)} where {@code name} is a supported Stata function. */
    private static Double evalFunction(String exp, DataFrame df, int rowIndex, ReturnContext returns, ObsContext obs) {
        int open = exp.indexOf('(');
        if (open <= 0 || !exp.endsWith(")")) return null;

        String name = exp.substring(0, open).trim().toLowerCase(Locale.US);
        if (!name.matches("[a-z_][a-z0-9_]*")) return null;

        String inner = exp.substring(open + 1, exp.length() - 1);
        if (!isMatchingOuterParens("(" + inner + ")")) return null;

        // r(mean) and e(r2) look like function calls but are stored-result lookups.
        if (name.equals("r") || name.equals("e")) {
            if (returns == null) return StatMissingValue.SYSTEM;
            return name.equals("r") ? returns.getR(inner.trim()) : returns.getE(inner.trim());
        }

        List<String> args = splitArguments(inner);

        // A running sum reads every earlier observation, so evaluating it independently at
        // each row would be quadratic — half a million observations would take hours. The
        // whole series is built once and then indexed.
        if (name.equals("sum") && args.size() == 1) {
            return runningSum(args.get(0), df, rowIndex, returns, obs);
        }

        // Functions whose arguments are text have to be intercepted before the numeric
        // coercion below, which would turn "Volvo" into missing.
        Double textual = evalTextFunction(name, args, df, rowIndex, returns, obs);
        if (textual != null) return textual;

        double[] values = new double[args.size()];
        boolean anyMissing = false;
        for (int i = 0; i < args.size(); i++) {
            values[i] = evaluateForRow(args.get(i), df, rowIndex, returns, obs);
            if (Double.isNaN(values[i])) anyMissing = true;
        }

        // Functions that are defined on missing input are handled before the guard.
        switch (name) {
            case "missing":
                return (values.length == 1 && Double.isNaN(values[0])) ? 1.0 : 0.0;
            case "runiform":
                return RANDOM.nextDouble();
            case "today":
                return StatDate.today();
            case "rnormal":
                if (values.length == 0) return RANDOM.nextGaussian();
                break;
            default:
                break;
        }

        if (anyMissing) return StatMissingValue.SYSTEM;

        switch (name) {
            case "log":
            case "ln":
                return (values[0] > 0) ? Math.log(values[0]) : StatMissingValue.SYSTEM;
            case "log10":
                return (values[0] > 0) ? Math.log10(values[0]) : StatMissingValue.SYSTEM;
            case "exp":
                return Math.exp(values[0]);
            case "sqrt":
                return (values[0] >= 0) ? Math.sqrt(values[0]) : StatMissingValue.SYSTEM;
            case "abs":
                return Math.abs(values[0]);
            case "round":
                if (values.length == 2 && values[1] != 0) {
                    return Math.rint(values[0] / values[1]) * values[1];
                }
                return Math.rint(values[0]);
            case "int":
            case "trunc":
                return (values[0] < 0) ? Math.ceil(values[0]) : Math.floor(values[0]);
            case "floor":
                return Math.floor(values[0]);
            case "ceil":
                return Math.ceil(values[0]);
            case "mod":
                if (values.length < 2 || values[1] == 0) return StatMissingValue.SYSTEM;
                return values[0] - values[1] * Math.floor(values[0] / values[1]);
            case "sign":
                return Math.signum(values[0]);
            case "min": {
                double m = Double.MAX_VALUE;
                for (double v : values) m = Math.min(m, v);
                return m;
            }
            case "max": {
                double m = -Double.MAX_VALUE;
                for (double v : values) m = Math.max(m, v);
                return m;
            }
            case "sin": return Math.sin(values[0]);
            case "cos": return Math.cos(values[0]);
            case "tan": return Math.tan(values[0]);
            case "atan": return Math.atan(values[0]);
            case "normal":
                return com.ccs.statisticstudio.engine.LinAlg.normalCdf(values[0]);
            case "invnormal":
                return com.ccs.statisticstudio.engine.LinAlg.normalInverseCdf(values[0]);
            case "rnormal":
                if (values.length == 2) return values[0] + values[1] * RANDOM.nextGaussian();
                return RANDOM.nextGaussian();
            case "inrange":
                if (values.length < 3) return StatMissingValue.SYSTEM;
                return (values[0] >= values[1] && values[0] <= values[2]) ? 1.0 : 0.0;
            case "inlist": {
                for (int i = 1; i < values.length; i++) {
                    if (Math.abs(values[0] - values[i]) < 1e-9) return 1.0;
                }
                return 0.0;
            }
            case "cond":
                if (values.length < 3) return StatMissingValue.SYSTEM;
                return (values[0] != 0.0) ? values[1] : values[2];

            // Distributions. Argument order follows Stata: the parameters come first and
            // the point last, which is the reverse of most libraries and the reason an
            // expression copied from a do-file would otherwise silently give nonsense.
            case "normalden":
                if (values.length == 3) return Distributions.normalDen(values[0], values[1], values[2]);
                return Distributions.normalDen(values[0]);
            case "t":
                return need(values, 2) ? Distributions.t(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "tden":
                return need(values, 2) ? Distributions.tden(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "ttail":
                return need(values, 2) ? Distributions.ttail(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "invttail":
                return need(values, 2) ? Distributions.invttail(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "invt":
                return need(values, 2) ? Distributions.invt(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "f":
                return need(values, 3) ? Distributions.f(values[0], values[1], values[2]) : StatMissingValue.SYSTEM;
            case "fden":
                return need(values, 3) ? Distributions.fden(values[0], values[1], values[2]) : StatMissingValue.SYSTEM;
            case "ftail":
                return need(values, 3) ? Distributions.ftail(values[0], values[1], values[2]) : StatMissingValue.SYSTEM;
            case "invftail":
                return need(values, 3) ? Distributions.invftail(values[0], values[1], values[2]) : StatMissingValue.SYSTEM;
            case "invf":
                return need(values, 3) ? Distributions.invf(values[0], values[1], values[2]) : StatMissingValue.SYSTEM;
            case "chi2":
                return need(values, 2) ? Distributions.chi2(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "chi2den":
                return need(values, 2) ? Distributions.chi2den(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "chi2tail":
                return need(values, 2) ? Distributions.chi2tail(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "invchi2tail":
                return need(values, 2) ? Distributions.invchi2tail(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "invchi2":
                return need(values, 2) ? Distributions.invchi2(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "binomialp":
                return need(values, 3) ? Distributions.binomialp(values[0], values[1], values[2]) : StatMissingValue.SYSTEM;
            case "binomial":
                return need(values, 3) ? Distributions.binomial(values[0], values[1], values[2]) : StatMissingValue.SYSTEM;
            case "binomialtail":
                return need(values, 3) ? Distributions.binomialtail(values[0], values[1], values[2]) : StatMissingValue.SYSTEM;
            case "poissonp":
                return need(values, 2) ? Distributions.poissonp(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "poisson":
                return need(values, 2) ? Distributions.poisson(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "poissontail":
                return need(values, 2) ? Distributions.poissontail(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "gammap":
                return need(values, 2) ? Distributions.gammap(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "ibeta":
                return need(values, 3) ? Distributions.ibeta(values[0], values[1], values[2]) : StatMissingValue.SYSTEM;
            // Dates. A date is a plain number here, exactly as in Stata; what makes it
            // print as a date is the display format, not the storage.
            case "mdy":
                return need(values, 3) ? StatDate.mdy(values[0], values[1], values[2]) : StatMissingValue.SYSTEM;
            case "ym":
                return need(values, 2) ? StatDate.ym(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "yq":
                return need(values, 2) ? StatDate.yq(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "yh":
                return need(values, 2) ? StatDate.yh(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "yw":
                return need(values, 2) ? StatDate.yw(values[0], values[1]) : StatMissingValue.SYSTEM;
            case "year":
                return StatDate.year(values[0]);
            case "month":
                return StatDate.month(values[0]);
            case "day":
                return StatDate.day(values[0]);
            case "dow":
                return StatDate.dow(values[0]);
            case "doy":
                return StatDate.doy(values[0]);
            case "quarter":
                return StatDate.quarter(values[0]);
            case "halfyear":
                return StatDate.halfyear(values[0]);
            case "week":
                return StatDate.week(values[0]);
            case "mofd":
                return StatDate.mofd(values[0]);
            case "dofm":
                return StatDate.dofm(values[0]);
            case "qofd":
                return StatDate.qofd(values[0]);
            case "dofq":
                return StatDate.dofq(values[0]);
            case "yofd":
                return StatDate.yofd(values[0]);
            case "cofd":
                return StatDate.cofd(values[0]);
            case "dofc":
                return StatDate.dofc(values[0]);
            case "lngamma":
                return need(values, 1)
                        ? com.ccs.statisticstudio.engine.JavaStatEngine.logGamma(values[0])
                        : StatMissingValue.SYSTEM;
            default:
                return null;
        }
    }

    /**
     * Functions that read text and return a number: {@code strlen}, {@code strpos},
     * {@code real}, {@code wordcount}, and the string form of {@code inlist}.
     */
    /** Matches a time-series operator and its operand: L.x, L2.x, D.x, F3.x, S4.x. */
    private static final java.util.regex.Pattern TS_OPERATOR =
            java.util.regex.Pattern.compile("^([LDFSldfs])(\\d*)\\.(\\S+)$");

    /**
     * The index the time-series operators resolve against, set once per command.
     *
     * <p>Held per thread because a command runs on the worker while the interface may be
     * evaluating an expression of its own, and the two can be looking at different data.
     */
    private static final ThreadLocal<TimeSeriesIndex> timeSeries = new ThreadLocal<>();

    /** Installs the index the operators use; null when the data are not tsset. */
    public static void setTimeSeriesIndex(TimeSeriesIndex index) {
        timeSeries.set(index);
    }

    /**
     * Evaluates {@code L.x}, {@code F.x}, {@code D.x} and {@code S.x}, including a digit
     * for the number of periods and nesting such as {@code L.D.x}.
     *
     * <p>{@code D2} is the second difference and {@code S2} the two-period difference;
     * they coincide only at one period, which is a distinction Stata makes and a reader
     * of a do-file would expect to hold here.
     *
     * @return null when the token is not a time-series operator at all
     */
    private static Double evalTimeSeriesOperator(String token, DataFrame df, int rowIndex,
                                                 ReturnContext returns, ObsContext obs) {
        java.util.regex.Matcher m = TS_OPERATOR.matcher(token);
        if (!m.matches()) return null;

        // A variable may genuinely be named like this; only treat it as an operator when
        // no such variable exists.
        if (df != null && df.hasColumn(token)) return null;

        TimeSeriesIndex index = timeSeries.get();
        if (index == null) return StatMissingValue.SYSTEM;

        char op = Character.toUpperCase(m.group(1).charAt(0));
        int periods = m.group(2).isEmpty() ? 1 : Integer.parseInt(m.group(2));
        String operand = m.group(3);
        if (periods < 0) return StatMissingValue.SYSTEM;

        switch (op) {
            case 'L':
                return atOffset(operand, df, index, rowIndex, -periods, returns, obs);
            case 'F':
                return atOffset(operand, df, index, rowIndex, periods, returns, obs);
            case 'S': {
                double now = atOffset(operand, df, index, rowIndex, 0, returns, obs);
                double before = atOffset(operand, df, index, rowIndex, -periods, returns, obs);
                return (Double.isNaN(now) || Double.isNaN(before))
                        ? StatMissingValue.SYSTEM : now - before;
            }
            case 'D': {
                // The k-th difference expands to an alternating binomial sum, which avoids
                // building k intermediate series.
                double total = 0;
                for (int j = 0; j <= periods; j++) {
                    double term = atOffset(operand, df, index, rowIndex, -j, returns, obs);
                    if (Double.isNaN(term)) return StatMissingValue.SYSTEM;
                    total += ((j % 2 == 0) ? 1 : -1) * binomial(periods, j) * term;
                }
                return total;
            }
            default:
                return null;
        }
    }

    /** The operand's value {@code offset} periods away, missing when that period is absent. */
    private static double atOffset(String operand, DataFrame df, TimeSeriesIndex index,
                                   int rowIndex, int offset, ReturnContext returns, ObsContext obs) {
        int target = (offset == 0) ? rowIndex : index.rowAt(rowIndex, offset);
        if (target < 0) return StatMissingValue.SYSTEM;
        return evaluateForRow(operand, df, target, returns, obs);
    }

    private static double binomial(int n, int k) {
        double result = 1;
        for (int i = 0; i < k; i++) {
            result = result * (n - i) / (i + 1);
        }
        return result;
    }

    /** Cached running sums, one entry per expression evaluated over one pass. */
    private static final ThreadLocal<Map<String, double[]>> runningSums =
            ThreadLocal.withInitial(HashMap::new);

    /**
     * The value of Stata's {@code sum(exp)} at one observation: the total of {@code exp}
     * over this observation and every earlier one, with missing counted as zero.
     *
     * <p>Under a {@code by:} prefix the sum restarts in each group, which falls out of
     * walking the group through {@link ObsContext#resolveSubscript} rather than walking
     * the dataset.
     */
    private static double runningSum(String argument, DataFrame df, int rowIndex,
                                     ReturnContext returns, ObsContext obs) {
        int total = (obs != null) ? obs.obsTotal(rowIndex) : df.getRowCount();
        String key = System.identityHashCode(df) + "|" + System.identityHashCode(obs)
                + "|" + df.getRowCount() + "|" + total + "|" + argument;

        Map<String, double[]> cache = runningSums.get();
        double[] cumulative = cache.get(key);
        if (cumulative == null) {
            cumulative = new double[df.getRowCount()];
            double accumulated = 0;
            for (int position = 1; position <= total; position++) {
                int row = (obs != null) ? obs.resolveSubscript(rowIndex, position) : position - 1;
                if (row < 0 || row >= cumulative.length) continue;
                double value = evaluateForRow(argument, df, row, returns, obs);
                if (!Double.isNaN(value)) accumulated += value;
                cumulative[row] = accumulated;
            }
            if (cache.size() > 64) cache.clear();
            cache.put(key, cumulative);
        }
        return (rowIndex >= 0 && rowIndex < cumulative.length)
                ? cumulative[rowIndex] : StatMissingValue.SYSTEM;
    }

    /** Drops cached running sums; called when the dataset underneath them changes. */
    public static void clearCaches() {
        runningSums.get().clear();
    }

    /** True when a function was given at least the arguments it needs. */
    private static boolean need(double[] values, int count) {
        return values.length >= count;
    }

    private static Double evalTextFunction(String name, List<String> args, DataFrame df,
                                           int rowIndex, ReturnContext returns, ObsContext obs) {
        switch (name) {
            case "strlen":
            case "length": {
                if (args.size() != 1) return StatMissingValue.SYSTEM;
                String v = evaluateStringForRow(args.get(0), df, rowIndex, returns, obs);
                return (v == null) ? StatMissingValue.SYSTEM : (double) v.length();
            }
            case "strpos": {
                if (args.size() != 2) return StatMissingValue.SYSTEM;
                String hay = evaluateStringForRow(args.get(0), df, rowIndex, returns, obs);
                String needle = evaluateStringForRow(args.get(1), df, rowIndex, returns, obs);
                if (hay == null || needle == null) return StatMissingValue.SYSTEM;
                // Stata's strpos is 1-based and returns 0 when the substring is absent.
                return (double) (hay.indexOf(needle) + 1);
            }
            case "real": {
                if (args.size() != 1) return StatMissingValue.SYSTEM;
                String v = evaluateStringForRow(args.get(0), df, rowIndex, returns, obs);
                if (v == null) return StatMissingValue.SYSTEM;
                try {
                    return Double.parseDouble(v.trim());
                } catch (NumberFormatException e) {
                    return StatMissingValue.SYSTEM;
                }
            }
            case "date": {
                // The mask is required: without it 03/04/2020 is ambiguous, and guessing
                // would make the same do-file mean different things on different data.
                if (args.size() < 1) return StatMissingValue.SYSTEM;
                String text = evaluateStringForRow(args.get(0), df, rowIndex, returns, obs);
                String mask = (args.size() >= 2)
                        ? evaluateStringForRow(args.get(1), df, rowIndex, returns, obs) : "MDY";
                if (text == null) return StatMissingValue.SYSTEM;
                double parsed = StatDate.date(text, mask);
                return Double.isNaN(parsed) ? StatMissingValue.SYSTEM : parsed;
            }
            case "regexm": {
                // Java's regex dialect, not POSIX ERE. The constructs Stata users actually
                // write — character classes, anchors, alternation, repetition — mean the
                // same thing in both; the difference shows up only in exotic patterns.
                if (args.size() != 2) return StatMissingValue.SYSTEM;
                String subject = evaluateStringForRow(args.get(0), df, rowIndex, returns, obs);
                String pattern = evaluateStringForRow(args.get(1), df, rowIndex, returns, obs);
                if (subject == null || pattern == null) return StatMissingValue.SYSTEM;
                try {
                    lastMatch.set(null);
                    java.util.regex.Matcher matcher =
                            java.util.regex.Pattern.compile(pattern).matcher(subject);
                    if (matcher.find()) {
                        lastMatch.set(matcher);
                        return 1.0;
                    }
                    return 0.0;
                } catch (java.util.regex.PatternSyntaxException invalid) {
                    return StatMissingValue.SYSTEM;
                }
            }
            case "wordcount": {
                if (args.size() != 1) return StatMissingValue.SYSTEM;
                String v = evaluateStringForRow(args.get(0), df, rowIndex, returns, obs);
                if (v == null) return StatMissingValue.SYSTEM;
                String trimmed = v.trim();
                return trimmed.isEmpty() ? 0.0 : (double) trimmed.split("\\s+").length;
            }
            default:
                return null;
        }
    }

    /**
     * Evaluates a text-valued expression: a quoted literal, a string variable, a
     * concatenation with {@code +}, or one of the string functions. Numeric operands are
     * rendered the way {@code display} would render them, so
     * {@code "obs " + string(_n)} behaves.
     *
     * @return the resulting text, or {@code null} when the expression is missing
     */
    public static String evaluateStringForRow(String expression, DataFrame df, int rowIndex,
                                              ReturnContext returns, ObsContext obs) {
        if (expression == null) return null;
        String exp = expression.trim();
        if (exp.isEmpty()) return "";

        if (exp.startsWith("(") && exp.endsWith(")") && isMatchingOuterParens(exp)) {
            return evaluateStringForRow(exp.substring(1, exp.length() - 1), df, rowIndex, returns, obs);
        }

        // Concatenation binds loosest, and Stata spells it "+" for strings too.
        int plus = findTopLevelStringPlus(exp);
        if (plus > 0) {
            String left = evaluateStringForRow(exp.substring(0, plus), df, rowIndex, returns, obs);
            String right = evaluateStringForRow(exp.substring(plus + 1), df, rowIndex, returns, obs);
            if (left == null || right == null) return null;
            return left + right;
        }

        if (exp.startsWith("\"") && exp.endsWith("\"") && exp.length() >= 2) {
            return exp.substring(1, exp.length() - 1);
        }

        String funcResult = evalStringFunction(exp, df, rowIndex, returns, obs);
        if (funcResult != NOT_A_STRING_FUNCTION) return funcResult;

        Series s = df.getColumn(exp);
        if (s != null && rowIndex >= 0 && rowIndex < s.size()) {
            if (!s.isNumeric()) return s.getString(rowIndex);
            double v = s.getDouble(rowIndex);
            return Double.isNaN(v) ? null : formatNumber(v);
        }

        // Anything else is evaluated numerically and rendered, which covers literals,
        // macros already expanded by the caller, and stored results.
        double numeric = evaluateForRow(exp, df, rowIndex, returns, obs);
        return Double.isNaN(numeric) ? null : formatNumber(numeric);
    }

    /** Sentinel distinguishing "not a string function" from "a string function returning null". */
    private static final String NOT_A_STRING_FUNCTION = new String("\u0000not-a-string-function");

    private static String evalStringFunction(String exp, DataFrame df, int rowIndex,
                                             ReturnContext returns, ObsContext obs) {
        int open = exp.indexOf('(');
        if (open <= 0 || !exp.endsWith(")")) return NOT_A_STRING_FUNCTION;
        String name = exp.substring(0, open).trim().toLowerCase(Locale.US);
        String inner = exp.substring(open + 1, exp.length() - 1);
        if (!isMatchingOuterParens("(" + inner + ")")) return NOT_A_STRING_FUNCTION;
        List<String> args = splitArguments(inner);

        switch (name) {
            case "substr": {
                if (args.size() != 3) return null;
                String v = evaluateStringForRow(args.get(0), df, rowIndex, returns, obs);
                double start = evaluateForRow(args.get(1), df, rowIndex, returns, obs);
                double len = evaluateForRow(args.get(2), df, rowIndex, returns, obs);
                if (v == null || Double.isNaN(start)) return null;
                int from = (int) Math.round(start);
                // A negative start counts back from the end, as Stata's substr() does.
                if (from < 0) from = v.length() + from + 1;
                if (from < 1) from = 1;
                if (from > v.length()) return "";
                int count = Double.isNaN(len) ? v.length() : (int) Math.round(len);
                if (count < 0) count = v.length();
                int end = Math.min(v.length(), from - 1 + count);
                return v.substring(from - 1, end);
            }
            case "upper": case "strupper": {
                String v = single(args, df, rowIndex, returns, obs);
                return (v == null) ? null : v.toUpperCase(Locale.US);
            }
            case "lower": case "strlower": {
                String v = single(args, df, rowIndex, returns, obs);
                return (v == null) ? null : v.toLowerCase(Locale.US);
            }
            case "trim": case "strtrim": {
                String v = single(args, df, rowIndex, returns, obs);
                return (v == null) ? null : v.trim();
            }
            case "ltrim": {
                String v = single(args, df, rowIndex, returns, obs);
                return (v == null) ? null : v.replaceAll("^\\s+", "");
            }
            case "rtrim": {
                String v = single(args, df, rowIndex, returns, obs);
                return (v == null) ? null : v.replaceAll("\\s+$", "");
            }
            case "proper": {
                String v = single(args, df, rowIndex, returns, obs);
                if (v == null) return null;
                StringBuilder sb = new StringBuilder();
                boolean boundary = true;
                for (char c : v.toCharArray()) {
                    sb.append(boundary ? Character.toUpperCase(c) : Character.toLowerCase(c));
                    boundary = !Character.isLetterOrDigit(c);
                }
                return sb.toString();
            }
            case "string": {
                if (args.isEmpty()) return null;
                double v = evaluateForRow(args.get(0), df, rowIndex, returns, obs);
                if (Double.isNaN(v)) return ".";
                if (args.size() >= 2) {
                    String fmt = evaluateStringForRow(args.get(1), df, rowIndex, returns, obs);
                    if (fmt != null) return StatFormat.apply(fmt, v).trim();
                }
                return formatNumber(v);
            }
            case "word": {
                if (args.size() != 2) return null;
                String v = evaluateStringForRow(args.get(0), df, rowIndex, returns, obs);
                double which = evaluateForRow(args.get(1), df, rowIndex, returns, obs);
                if (v == null || Double.isNaN(which)) return null;
                String[] parts = v.trim().split("\\s+");
                int idx = (int) Math.round(which);
                if (idx < 0) idx = parts.length + idx + 1;
                if (idx < 1 || idx > parts.length) return "";
                return parts[idx - 1];
            }
            case "regexs": {
                // The n-th group captured by the last regexm; group 0 is the whole match.
                if (args.size() != 1) return null;
                java.util.regex.Matcher matcher = lastMatch.get();
                if (matcher == null) return "";
                double group = evaluateForRow(args.get(0), df, rowIndex, returns, obs);
                int n = (int) Math.rint(group);
                if (n < 0 || n > matcher.groupCount()) return "";
                String captured = matcher.group(n);
                return captured == null ? "" : captured;
            }
            case "regexr": {
                // Replaces the first match only, as Stata does.
                if (args.size() != 3) return null;
                String subject = evaluateStringForRow(args.get(0), df, rowIndex, returns, obs);
                String pattern = evaluateStringForRow(args.get(1), df, rowIndex, returns, obs);
                String replacement = evaluateStringForRow(args.get(2), df, rowIndex, returns, obs);
                if (subject == null || pattern == null || replacement == null) return null;
                try {
                    return java.util.regex.Pattern.compile(pattern).matcher(subject)
                            .replaceFirst(java.util.regex.Matcher.quoteReplacement(replacement));
                } catch (java.util.regex.PatternSyntaxException invalid) {
                    return null;
                }
            }
            case "subinstr": {
                if (args.size() < 3) return null;
                String v = evaluateStringForRow(args.get(0), df, rowIndex, returns, obs);
                String from = evaluateStringForRow(args.get(1), df, rowIndex, returns, obs);
                String to = evaluateStringForRow(args.get(2), df, rowIndex, returns, obs);
                if (v == null || from == null || to == null) return null;
                if (from.isEmpty()) return v;
                int limit = Integer.MAX_VALUE;
                if (args.size() >= 4) {
                    double lim = evaluateForRow(args.get(3), df, rowIndex, returns, obs);
                    if (!Double.isNaN(lim)) limit = (int) Math.round(lim);
                }
                StringBuilder sb = new StringBuilder();
                int pos = 0;
                int done = 0;
                while (done < limit) {
                    int hit = v.indexOf(from, pos);
                    if (hit < 0) break;
                    sb.append(v, pos, hit).append(to);
                    pos = hit + from.length();
                    done++;
                }
                sb.append(v.substring(pos));
                return sb.toString();
            }
            default:
                return NOT_A_STRING_FUNCTION;
        }
    }

    private static String single(List<String> args, DataFrame df, int rowIndex,
                                 ReturnContext returns, ObsContext obs) {
        if (args.size() != 1) return null;
        return evaluateStringForRow(args.get(0), df, rowIndex, returns, obs);
    }

    /** Renders a number the way Stata's default display format would. */
    private static String formatNumber(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9 && Math.abs(v) < 1e15) {
            return String.valueOf((long) Math.rint(v));
        }
        return String.format(Locale.US, "%.6g", v);
    }

    /** Finds the top-level {@code +} that concatenates two text operands. */
    private static int findTopLevelStringPlus(String s) {
        int depth = 0;
        boolean inQuotes = false;
        for (int i = s.length() - 1; i >= 0; i--) {
            char c = s.charAt(i);
            if (c == '"') inQuotes = !inQuotes;
            if (inQuotes) continue;
            if (c == ')' || c == ']') depth++;
            else if (c == '(' || c == '[') depth--;
            else if (depth == 0 && c == '+' && i > 0) return i;
        }
        return -1;
    }

    /** Resolves a leaf token: a literal, a macro-free variable name, or a stored result. */
    private static double evalAtom(String exp, DataFrame df, int rowIndex, ReturnContext returns, ObsContext obs) {
        String t = exp.trim();

        try {
            return Double.parseDouble(t);
        } catch (NumberFormatException ignored) {
            // Not a literal number; fall through to the symbolic cases.
        }

        Double missingLiteral = StatMissingValue.parse(t);
        if (missingLiteral != null) return missingLiteral;

        Double timeSeries = evalTimeSeriesOperator(t, df, rowIndex, returns, obs);
        if (timeSeries != null) return timeSeries;

        // Stata distinguishes these two by case: _n is the observation number, _N the
        // number of observations. Matching case-insensitively would collapse them.
        if (t.equals("_N")) {
            return (obs != null) ? obs.obsTotal(rowIndex) : df.getRowCount();
        }
        if (t.equals("_n")) {
            return (obs != null) ? obs.obsNumber(rowIndex) : rowIndex + 1.0;
        }
        if (t.equalsIgnoreCase("_pi")) {
            return Math.PI;
        }

        if (returns != null) {
            Double stored = returns.resolveReference(t);
            if (stored != null) return stored;
        }

        if (t.endsWith("]")) {
            int bracket = t.indexOf('[');
            if (bracket > 0) {
                String varName = t.substring(0, bracket).trim();
                Series target = df.getColumn(varName);
                if (target != null) {
                    String subscript = t.substring(bracket + 1, t.length() - 1);
                    double pos = evaluateForRow(subscript, df, rowIndex, returns, obs);
                    if (Double.isNaN(pos)) return StatMissingValue.SYSTEM;
                    int position = (int) Math.round(pos);
                    int idx = (obs != null)
                            ? obs.resolveSubscript(rowIndex, position)
                            : position - 1;
                    // Stata returns missing rather than erroring when the subscript walks
                    // off either end, which is what makes price[_n-1] usable on row 1.
                    if (idx < 0 || idx >= target.size()) return StatMissingValue.SYSTEM;
                    return target.getDouble(idx);
                }
            }
        }

        Series s = df.getColumn(t);
        if (s != null) {
            if (rowIndex < 0 || rowIndex >= s.size()) return StatMissingValue.SYSTEM;
            return s.getDouble(rowIndex);
        }

        return StatMissingValue.SYSTEM;
    }

    /** Splits a function argument list on top-level commas. */
    private static List<String> splitArguments(String s) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        int start = 0;
        boolean inQuotes = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') inQuotes = !inQuotes;
            else if (!inQuotes) {
                if (c == '(' || c == '[') depth++;
                else if (c == ')' || c == ']') depth--;
                else if (c == ',' && depth == 0) {
                    out.add(s.substring(start, i).trim());
                    start = i + 1;
                }
            }
        }
        String tail = s.substring(start).trim();
        if (!tail.isEmpty() || !out.isEmpty()) out.add(tail);
        return out;
    }

    private static boolean isMatchingOuterParens(String s) {
        int depth = 0;
        int brackets = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '[') brackets++;
            else if (c == ']') brackets--;
            else if (c == '(') depth++;
            else if (c == ')') {
                depth--;
                if (depth == 0 && brackets == 0 && i < s.length() - 1) return false;
            }
        }
        return depth == 0 && brackets == 0;
    }

    private static int findLastAddSub(String s) {
        int depth = 0;
        boolean inQuotes = false;
        for (int i = s.length() - 1; i >= 0; i--) {
            char c = s.charAt(i);
            if (c == '"') inQuotes = !inQuotes;
            if (inQuotes) continue;
            if (c == ')' || c == ']') depth++;
            else if (c == '(' || c == '[') depth--;
            else if (depth == 0 && (c == '+' || c == '-') && i > 0) {
                char prev = s.charAt(i - 1);
                if (prev != '+' && prev != '-' && prev != '*' && prev != '/' && prev != '^'
                        && prev != '(' && prev != 'e' && prev != 'E') {
                    return i;
                }
                // "1e-5" keeps its exponent sign attached to the literal.
                if ((prev == 'e' || prev == 'E') && i >= 2 && !Character.isDigit(s.charAt(i - 2))) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static int findLastMulDiv(String s) {
        int depth = 0;
        boolean inQuotes = false;
        for (int i = s.length() - 1; i >= 0; i--) {
            char c = s.charAt(i);
            if (c == '"') inQuotes = !inQuotes;
            if (inQuotes) continue;
            if (c == ')' || c == ']') depth++;
            else if (c == '(' || c == '[') depth--;
            else if (depth == 0 && (c == '*' || c == '/')) {
                return i;
            }
        }
        return -1;
    }

    private static int findTopLevelOperator(String s, String op) {
        int depth = 0;
        boolean inQuotes = false;
        int opLen = op.length();
        for (int i = 0; i <= s.length() - opLen; i++) {
            char c = s.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
                continue;
            }
            if (inQuotes) continue;
            if (c == '(' || c == '[') depth++;
            else if (c == ')' || c == ']') depth--;
            else if (depth == 0 && s.startsWith(op, i)) {
                // "<" must not match the "<" of "<=", and "=" must not match "==".
                if (op.equals("<") && s.startsWith("<=", i)) continue;
                if (op.equals(">") && s.startsWith(">=", i)) continue;
                return i;
            }
        }
        return -1;
    }

    private static List<String> splitByOperator(String s, char op) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        int start = 0;
        boolean inQuotes = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') inQuotes = !inQuotes;
            else if (!inQuotes) {
                if (c == '(' || c == '[') depth++;
                else if (c == ')' || c == ']') depth--;
                else if (depth == 0 && c == op) {
                    parts.add(s.substring(start, i).trim());
                    start = i + 1;
                }
            }
        }
        parts.add(s.substring(start).trim());
        return parts;
    }
}
