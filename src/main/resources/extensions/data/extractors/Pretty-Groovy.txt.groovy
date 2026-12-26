/*
 * MybatisX / DataGrip compatible Groovy extractor: Pretty Table
 * Generates an aligned ASCII box table (CJK wide-character aware).
 * Available context variables: COLUMNS, ALL_COLUMNS, ROWS, OUT, FORMATTER, TRANSPOSED, TABLE, DIALECT, NEWLINE, PROJECT
 */

def isSelected(row, col) {
    return row.metaClass.respondsTo(row, 'hasValue', col) ? row.hasValue(col) : true
}

def singleLine(String raw) {
    return raw.replace('\r\n', ' ').replace('\n', ' ').replace('\r', ' ')
}

def isWideChar(char ch) {
    return ch >= 0x1100 && (
            ch <= 0x115F
                    || (ch >= 0x2E80 && ch <= 0xA4CF)
                    || (ch >= 0xAC00 && ch <= 0xD7A3)
                    || (ch >= 0xF900 && ch <= 0xFAFF)
                    || (ch >= 0xFE10 && ch <= 0xFE6F)
                    || (ch >= 0xFF00 && ch <= 0xFF60)
                    || (ch >= 0xFFE0 && ch <= 0xFFE6)
    )
}

def displayWidth(String text) {
    int w = 0
    for (int i = 0; i < text.length(); i++) {
        w += isWideChar(text.charAt(i)) ? 2 : 1
    }
    return w
}

def formatRowLine(List cells, List widths) {
    StringBuilder sb = new StringBuilder('|')
    for (int c = 0; c < widths.size(); c++) {
        String cell = cells[c]
        int pad = Math.max(0, (int) widths[c] - displayWidth(cell))
        sb.append(' ').append(cell).append(' ' * pad).append(' |')
    }
    return sb.toString()
}

def nl = binding.hasVariable('NEWLINE') && NEWLINE != null ? NEWLINE : '\n'
if (COLUMNS == null || COLUMNS.isEmpty()) return

def headers = []
def widths = []
COLUMNS.each { col ->
    String h = singleLine(col.name())
    headers.add(h)
    widths.add(displayWidth(h))
}

def rowCells = []
ROWS.each { row ->
    def cells = []
    COLUMNS.eachWithIndex { col, c ->
        String cell
        if (!isSelected(row, col)) {
            cell = ''
        } else if (row.value(col) == null) {
            cell = '<null>'
        } else {
            cell = singleLine(FORMATTER.format(row, col))
        }
        cells.add(cell)
        int w = displayWidth(cell)
        if (w > widths[c]) widths[c] = w
    }
    rowCells.add(cells)
}

StringBuilder border = new StringBuilder('+')
widths.each { w ->
    border.append('-' * ((int) w + 2)).append('+')
}
String sepLine = border.toString()

OUT.append(sepLine).append(nl)
OUT.append(formatRowLine(headers, widths)).append(nl)
OUT.append(sepLine)
rowCells.each { cells ->
    OUT.append(nl).append(formatRowLine(cells, widths))
}
OUT.append(nl).append(sepLine)
