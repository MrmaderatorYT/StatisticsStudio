package com.ccs.statisticstudio.parser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class ParsedCommand {
    private final String rawCommand;
    private final String commandName;
    private final List<String> varList;
    private final String ifCondition;
    private final String inRange;
    private final List<String> options;
    private final String assignmentVar;
    private final String assignmentExp;
    /**
     * The {@code [aweight = exp]} clause, stripped from the line before parsing because
     * it can appear anywhere between the variable list and the comma. Set by the
     * dispatcher rather than the parser, which never sees the bracketed form.
     */
    private String weightClause;

    public ParsedCommand(String rawCommand, String commandName, List<String> varList,
                         String ifCondition, String inRange, List<String> options,
                         String assignmentVar, String assignmentExp) {
        this.rawCommand = rawCommand;
        this.commandName = (commandName != null) ? commandName.toLowerCase(Locale.ROOT).trim() : "";
        this.varList = (varList != null) ? varList : Collections.emptyList();
        this.ifCondition = ifCondition;
        this.inRange = inRange;
        this.options = (options != null) ? options : Collections.emptyList();
        this.assignmentVar = assignmentVar;
        this.assignmentExp = assignmentExp;
    }

    public String getRawCommand() { return rawCommand; }
    public String getCommandName() { return commandName; }
    public List<String> getVarList() { return varList; }
    public String getIfCondition() { return ifCondition; }
    public String getInRange() { return inRange; }
    public List<String> getOptions() { return options; }
    public String getAssignmentVar() { return assignmentVar; }
    public String getAssignmentExp() { return assignmentExp; }

    public String getWeightClause() { return weightClause; }

    public void setWeightClause(String weightClause) { this.weightClause = weightClause; }

    /** A copy with the {@code if}/{@code in} qualifiers removed. */
    public ParsedCommand withoutSampleQualifiers() {
        ParsedCommand copy = new ParsedCommand(rawCommand, commandName, varList,
                null, null, options, assignmentVar, assignmentExp);
        copy.weightClause = this.weightClause;
        return copy;
    }

    public boolean hasOption(String option) {
        if (options == null || option == null) return false;
        for (String opt : options) {
            if (opt.equalsIgnoreCase(option)) return true;
            if (option.equalsIgnoreCase("robust") && opt.equalsIgnoreCase("r")) return true;
            if (option.equalsIgnoreCase("detail") && opt.equalsIgnoreCase("d")) return true;
        }
        return false;
    }

    public String getOptionValue(String prefix) {
        if (options == null || prefix == null) return null;
        String p = prefix.toLowerCase(Locale.ROOT) + "(";
        for (String opt : options) {
            if (opt.toLowerCase(Locale.ROOT).startsWith(p) && opt.endsWith(")")) {
                return opt.substring(p.length(), opt.length() - 1).trim();
            }
        }
        return null;
    }
}
