package com.ccs.statisticstudio.ui.autocomplete;

/**
 * What a slot in a command's syntax accepts. The kind decides which completions are
 * offered for it, how its inline hint is accepted (quotes, an argument list, a keyword)
 * and how the slot is matched against what has already been typed.
 */
public enum ParamKind {
    /** A literal word that has to be typed as is: {@code delimited}, {@code using}. */
    KEYWORD,
    /** One of a fixed set of words: {@code report|list|drop|tag}. */
    CHOICE,
    /** One existing variable. */
    VARNAME,
    /** One or more existing variables. */
    VARLIST,
    /** The name of a variable the command creates. */
    NEWVAR,
    /** An expression; completion offers variables for the identifier being typed. */
    EXPRESSION,
    /** The {@code =} of an assignment. */
    ASSIGN,
    /** A function call such as {@code mean(price)} (egen). */
    FUNCTION,
    /** A file in the working folder. */
    FILE_PATH,
    /** A folder in the working folder. */
    FOLDER,
    /** A bundled example dataset (sysuse). */
    DATASET,
    /** Another command (help, quietly, by ...:). */
    COMMAND,
    /** A single number. */
    NUMBER,
    /** A list or range of numbers. */
    NUMLIST,
    /** A free name chosen by the user (macro, matrix, program). */
    NAME,
    /** Free text. */
    TEXT,
    /** An existing project. */
    PROJECT,
    /** A stored estimation result. */
    ESTIMATE,
    /** A twoway plot: {@code (scatter y x)}. */
    PLOT,
    /** The {@code if exp} qualifier. */
    IF,
    /** The {@code in range} qualifier. */
    IN,
    /** The {@code [weight]} clause. */
    WEIGHT,
    /** The comma and the options after it. */
    OPTIONS;

    /** True for the slots completed with the variables of the dataset in memory. */
    public boolean takesVariables() {
        return this == VARNAME || this == VARLIST || this == EXPRESSION || this == IF;
    }

    /** True for the trailing qualifiers, which never consume a positional argument. */
    public boolean isQualifier() {
        return this == IF || this == IN || this == WEIGHT || this == OPTIONS;
    }

    /** True when the slot is filled from a closed list, so the list may pop up on its own. */
    public boolean isClosedSet() {
        return this == KEYWORD || this == CHOICE || this == DATASET || this == FILE_PATH
                || this == FOLDER || this == COMMAND || this == PROJECT || this == ESTIMATE
                || this == PLOT || this == FUNCTION;
    }
}
