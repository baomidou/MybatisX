/*
 * MybatisX / DataGrip compatible Groovy extractor: SQL Inserts
 * Generates one INSERT statement per selected row with dialect-aware quoting.
 * Available context variables: COLUMNS, ALL_COLUMNS, ROWS, OUT, FORMATTER, TRANSPOSED, TABLE, DIALECT, NEWLINE, PROJECT
 */

def isSelected(row, col) {
    return row.metaClass.respondsTo(row, 'hasValue', col) ? row.hasValue(col) : true
}

def quoteIdent(String name, dbms) {
    if (name ==~ /[a-zA-Z_][a-zA-Z0-9_]*/) return name
    if (dbms != null && dbms.isMysql()) return '`' + name.replace('`', '``') + '`'
    if (dbms != null && dbms.isMicrosoft()) return '[' + name.replace(']', ']]') + ']'
    return '"' + name.replace('"', '""') + '"'
}

def quoteTable(tableObj, dbms) {
    String raw = (tableObj != null && tableObj.getName() != null && !tableObj.getName().trim().isEmpty())
            ? tableObj.getName().trim() : 'MY_TABLE'
    if (raw.contains('.')) {
        return raw.split('\\.').findAll { !it.trim().isEmpty() }.collect { quoteIdent(it.trim(), dbms) }.join('.')
    }
    return quoteIdent(raw, dbms)
}

def toHexUpper(byte[] bytes) {
    StringBuilder sb = new StringBuilder(bytes.length * 2)
    for (byte b : bytes) {
        sb.append(String.format('%02X', b))
    }
    return sb.toString()
}

def formatLiteral(row, col, formatter, dbms) {
    def value = row.value(col)
    if (value == null) return 'NULL'
    boolean numBool = dbms != null && (dbms.isOracle() || dbms.isMicrosoft())
    if (value instanceof Boolean) {
        return numBool ? (value ? '1' : '0') : (value ? 'true' : 'false')
    }
    if (value instanceof BigDecimal) {
        return value.toPlainString()
    }
    if (value instanceof Number) {
        return value.toString()
    }
    if (value instanceof byte[]) {
        String hex = toHexUpper((byte[]) value)
        return (dbms != null && dbms.isMicrosoft()) ? ('0x' + hex) : ("X'" + hex + "'")
    }
    String text = formatter.format(row, col)
    if (!formatter.isStringLiteral(row, col)) {
        String trimmed = text.trim()
        String lower = trimmed.toLowerCase(Locale.ROOT)
        if (lower == 'true' || lower == 'false') {
            return numBool ? (lower == 'true' ? '1' : '0') : lower
        }
        if (trimmed ==~ /-?\d+(\.\d+)?/) {
            return trimmed
        }
    }
    String escaped = text.replace("'", "''")
    if (dbms != null && dbms.isMysql()) {
        escaped = escaped.replace('\\', '\\\\')
    }
    return "'" + escaped + "'"
}

def dbms = binding.hasVariable('DIALECT') && DIALECT != null ? DIALECT.getDbms() : null
def tableObj = binding.hasVariable('TABLE') ? TABLE : null
def nl = binding.hasVariable('NEWLINE') && NEWLINE != null ? NEWLINE : '\n'
def table = quoteTable(tableObj, dbms)
def lines = []

ROWS.each { row ->
    def cols = []
    def vals = []
    COLUMNS.each { col ->
        if (!isSelected(row, col)) return
        cols.add(quoteIdent(col.name(), dbms))
        vals.add(formatLiteral(row, col, FORMATTER, dbms))
    }
    if (!cols.isEmpty()) {
        lines.add('INSERT INTO ' + table + ' (' + cols.join(', ') + ') VALUES (' + vals.join(', ') + ');')
    }
}

OUT.append(lines.join(nl))
