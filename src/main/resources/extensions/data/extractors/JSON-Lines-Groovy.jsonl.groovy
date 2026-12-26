/*
 * MybatisX / DataGrip compatible Groovy extractor: JSON Lines
 * Generates compact NDJSON (one JSON object per line).
 * Available context variables: COLUMNS, ALL_COLUMNS, ROWS, OUT, FORMATTER, TRANSPOSED, TABLE, DIALECT, NEWLINE, PROJECT
 */

def isSelected(row, col) {
    return row.metaClass.respondsTo(row, 'hasValue', col) ? row.hasValue(col) : true
}

def escapeJson(String raw) {
    StringBuilder sb = new StringBuilder(raw.length() + 8)
    for (int i = 0; i < raw.length(); i++) {
        char ch = raw.charAt(i)
        switch (String.valueOf(ch)) {
            case '"': sb.append('\\"'); break
            case '\\': sb.append('\\\\'); break
            case '\b': sb.append('\\b'); break
            case '\f': sb.append('\\f'); break
            case '\n': sb.append('\\n'); break
            case '\r': sb.append('\\r'); break
            case '\t': sb.append('\\t'); break
            default:
                if ((int) ch < 0x20) {
                    sb.append(String.format('\\u%04x', (int) ch))
                } else {
                    sb.append(ch)
                }
        }
    }
    return sb.toString()
}

def formatJsonValue(row, col, formatter) {
    def value = row.value(col)
    if (value == null) return 'null'
    if (value instanceof BigDecimal) return value.toPlainString()
    if (value instanceof Double) return Double.isFinite((Double) value) ? value.toString() : ('"' + value.toString() + '"')
    if (value instanceof Float) return Float.isFinite((Float) value) ? value.toString() : ('"' + value.toString() + '"')
    if (value instanceof Number || value instanceof Boolean) return value.toString()
    String text = formatter.format(row, col)
    if (!formatter.isStringLiteral(row, col)) {
        String trimmed = text.trim()
        String lower = trimmed.toLowerCase(Locale.ROOT)
        if (lower == 'true' || lower == 'false') return lower
        if (trimmed ==~ /-?\d+(\.\d+)?/) return trimmed
    }
    return '"' + escapeJson(text) + '"'
}

def nl = binding.hasVariable('NEWLINE') && NEWLINE != null ? NEWLINE : '\n'
def lines = []
ROWS.each { row ->
    def fields = []
    COLUMNS.each { col ->
        if (!isSelected(row, col)) return
        fields.add('"' + escapeJson(col.name()) + '": ' + formatJsonValue(row, col, FORMATTER))
    }
    if (!fields.isEmpty()) {
        lines.add('{' + fields.join(', ') + '}')
    }
}
OUT.append(lines.join(nl))
