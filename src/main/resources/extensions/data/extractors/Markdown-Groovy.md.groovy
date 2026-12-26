/*
 * MybatisX / DataGrip compatible Groovy extractor: Markdown
 * Generates a GitHub-flavored Markdown table with escaped pipes and line breaks.
 * Available context variables: COLUMNS, ALL_COLUMNS, ROWS, OUT, FORMATTER, TRANSPOSED, TABLE, DIALECT, NEWLINE, PROJECT
 */

def isSelected(row, col) {
    return row.metaClass.respondsTo(row, 'hasValue', col) ? row.hasValue(col) : true
}

def escapeCell(String raw) {
    return raw.replace('|', '\\|').replace('\r\n', '<br>').replace('\n', '<br>').replace('\r', '<br>')
}

def nl = binding.hasVariable('NEWLINE') && NEWLINE != null ? NEWLINE : '\n'
if (COLUMNS == null || COLUMNS.isEmpty()) return

OUT.append('|')
COLUMNS.each { col ->
    OUT.append(' ').append(escapeCell(col.name())).append(' |')
}
OUT.append(nl).append('|')
COLUMNS.each { col ->
    OUT.append(' --- |')
}
ROWS.each { row ->
    OUT.append(nl).append('|')
    COLUMNS.each { col ->
        String cell = ''
        if (isSelected(row, col) && row.value(col) != null) {
            cell = escapeCell(FORMATTER.format(row, col))
        }
        OUT.append(' ').append(cell).append(' |')
    }
}
