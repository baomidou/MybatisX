/*
 * MybatisX / DataGrip compatible Groovy extractor: One-Row
 * Combines selected values into a single comma-separated line.
 * Available context variables: COLUMNS, ALL_COLUMNS, ROWS, OUT, FORMATTER, TRANSPOSED, TABLE, DIALECT, NEWLINE, PROJECT
 */

def isSelected(row, col) {
    return row.metaClass.respondsTo(row, 'hasValue', col) ? row.hasValue(col) : true
}

def singleLine(String raw) {
    return raw.replace('\r\n', ' ').replace('\n', ' ').replace('\r', ' ')
}

def values = []
ROWS.each { row ->
    COLUMNS.each { col ->
        if (!isSelected(row, col)) return
        def val = row.value(col)
        values.add(val == null ? 'null' : singleLine(FORMATTER.format(row, col)))
    }
}
OUT.append(values.join(', '))
