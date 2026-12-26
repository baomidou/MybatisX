/*
 * MybatisX / DataGrip compatible Groovy extractor: SQL Insert Multirow
 * Generates batched multi-row INSERT statements (uses INSERT ALL on Oracle).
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

def buildStatement(String table, List allCols, List colIndices, List tuples, dbms, String nl) {
    String colList = colIndices.collect { idx -> quoteIdent(allCols[idx].name(), dbms) }.join(', ')
    if (tuples.size() == 1) {
        return 'INSERT INTO ' + table + ' (' + colList + ') VALUES ' + tuples[0] + ';'
    }
    if (dbms != null && dbms.isOracle()) {
        def sb = new StringBuilder('INSERT ALL').append(nl)
        tuples.each { t ->
            sb.append('  INTO ').append(table).append(' (').append(colList).append(') VALUES ').append(t).append(nl)
        }
        sb.append('SELECT 1 FROM DUAL;')
        return sb.toString()
    }
    def sb = new StringBuilder('INSERT INTO ').append(table).append(' (').append(colList).append(')').append(nl).append('VALUES ')
    tuples.eachWithIndex { t, i ->
        if (i > 0) sb.append(',').append(nl).append('       ')
        sb.append(t)
    }
    sb.append(';')
    return sb.toString()
}

def dbms = binding.hasVariable('DIALECT') && DIALECT != null ? DIALECT.getDbms() : null
def tableObj = binding.hasVariable('TABLE') ? TABLE : null
def nl = binding.hasVariable('NEWLINE') && NEWLINE != null ? NEWLINE : '\n'
def table = quoteTable(tableObj, dbms)

def statements = []
List currentCols = null
def currentTuples = []

ROWS.each { row ->
    def rowCols = []
    def rowVals = []
    COLUMNS.eachWithIndex { col, idx ->
        if (!isSelected(row, col)) return
        rowCols.add(idx)
        rowVals.add(formatLiteral(row, col, FORMATTER, dbms))
    }
    if (rowCols.isEmpty()) return
    if (currentCols != null && currentCols != rowCols) {
        statements.add(buildStatement(table, COLUMNS, currentCols, currentTuples, dbms, nl))
        currentTuples = []
    }
    currentCols = rowCols
    currentTuples.add('(' + rowVals.join(', ') + ')')
}

if (currentCols != null && !currentTuples.isEmpty()) {
    statements.add(buildStatement(table, COLUMNS, currentCols, currentTuples, dbms, nl))
}

OUT.append(statements.join(nl))
