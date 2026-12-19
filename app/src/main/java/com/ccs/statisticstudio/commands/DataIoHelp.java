package com.ccs.statisticstudio.commands;

import java.util.Map;

/** Help pages for the data-interchange commands in {@link DataIoCommands}. */
final class DataIoHelp {

    private DataIoHelp() {
    }

    static void addPages(Map<String, AdvancedHelp.Page> pages) {
        pages.put("import", new AdvancedHelp.Page(
                "Import data from text, Excel, SPSS or JSON files",
                "import delimited [using] filename [, delimiter(char) varnames(nonames) clear]\n"
                        + "import excel [using] filename [, sheet(\"name\") cellrange([start][:end]) firstrow\n"
                        + "        case(preserve|lower|upper) allstring describe clear]\n"
                        + "import spss [using] filename.sav [, clear]\n"
                        + "import json [using] filename.json [, clear]",
                "import excel reads .xlsx workbooks directly (shared strings, inline strings, "
                        + "numbers, booleans; cells formatted as dates become %td dates, date-times "
                        + "%tc). import spss reads SPSS system files (.sav), uncompressed or "
                        + "bytecode-compressed, with variable labels, value labels and long names; "
                        + "user-missing values become .a, .b, .c. import json reads an array of "
                        + "objects (or the first such array inside an object, or JSON lines); nested "
                        + "objects are flattened with an underscore.",
                new String[]{
                        "sheet(\"name\") - Worksheet to read; the first sheet by default.",
                        "cellrange(A1:D20) - Read only this block of cells; either end may be omitted.",
                        "firstrow - Use the first row of the range as variable names.",
                        "case(lower) - Convert variable names to lower (or upper) case.",
                        "allstring - Import every column as a string variable.",
                        "describe - List the worksheets in the workbook instead of loading it.",
                        "delimiter(char) - (delimited) field separator.",
                        "clear - Discard the dataset currently in memory."},
                new String[]{
                        "import excel using sales.xlsx, sheet(\"2024\") firstrow clear",
                        "import excel survey.xlsx, cellrange(B3:F120) firstrow clear",
                        "import spss using gss.sav, clear",
                        "import json using records.json, clear",
                        "import delimited \"survey.csv\", clear"}));

        pages.put("export", new AdvancedHelp.Page(
                "Export data to delimited text or Excel",
                "export delimited [\"filename\"] [, delimiter(char) nolabel novarnames replace]\n"
                        + "export excel [varlist] using filename [if] [in] [, sheet(\"name\")\n"
                        + "        firstrow(variables|varlabels) nolabel replace]",
                "export excel writes an .xlsx workbook with one worksheet. Missing values are "
                        + "left blank, variables with value labels are written as their labels "
                        + "unless nolabel is given, and %td/%tc variables become Excel dates.",
                new String[]{
                        "sheet(\"name\") - Name of the worksheet (Sheet1 by default).",
                        "firstrow(variables) - Write variable names (or varlabels) in the first row.",
                        "nolabel - Write underlying numeric values instead of value labels.",
                        "replace - Overwrite an existing file."},
                new String[]{
                        "export excel using auto.xlsx, firstrow(variables) replace",
                        "export excel make price mpg using cars.xlsx if foreign == 1, replace",
                        "export delimited \"clean.csv\", replace"}));

        pages.put("putdocx", new AdvancedHelp.Page(
                "Create Word (.docx) documents",
                "putdocx begin\n"
                        + "putdocx paragraph [, style(Title|Heading1|Heading2|Heading3)]\n"
                        + "putdocx text (\"text\") [, bold italic underline]\n"
                        + "putdocx table tablename = etable\n"
                        + "putdocx table tablename = data(varlist)\n"
                        + "putdocx save filename [, replace]\n"
                        + "putdocx describe | clear",
                "Builds a Word document step by step. text appends to the current paragraph; "
                        + "table = etable inserts the coefficient table of the most recent "
                        + "estimation, table = data(varlist) the listed variables. save writes the "
                        + "file and closes the document. esttab can also write tables to .html and "
                        + ".rtf files (esttab m1 m2 using table.html).",
                new String[]{
                        "style(name) - Paragraph style.",
                        "bold italic underline - Character formatting of the text.",
                        "replace - Overwrite an existing file."},
                new String[]{
                        "putdocx begin",
                        "putdocx paragraph, style(Heading1)",
                        "putdocx text (\"Price regression\"), bold",
                        "regress price mpg weight",
                        "putdocx table t1 = etable",
                        "putdocx save report.docx, replace"}));
    }
}
