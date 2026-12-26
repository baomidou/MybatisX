/*
 * MybatisX / DataGrip compatible Groovy extractor: SQL Updates
 * Generates UPDATE statements per row; supports Primary Key & Unique Index targeting
 * via MybatisX cascading menu (TABLE_KEYS / UPDATE_KEY_TOKEN) and gracefully falls back
 * to id / *_id / first selected column when executed directly in DataGrip.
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

def buildEqualsPredicate(row, col, formatter, dbms) {
    String quoted = quoteIdent(col.name(), dbms)
    if (row.value(col) == null) return quoted + ' IS NULL'
    return quoted + ' = ' + formatLiteral(row, col, formatter, dbms)
}

def matchKeyColumns(key, Map colIdxByLower) {
    def keyCols = key.columnNames()
    if (keyCols == null || keyCols.isEmpty()) return null
    def matched = []
    for (String cn : keyCols) {
        Integer idx = colIdxByLower.get(cn.toLowerCase(Locale.ROOT))
        if (idx == null) return null
        matched.add(idx)
    }
    return matched
}

def resolveKeyCols(List allCols, List selectedCols, List tableKeys, String keyToken) {
    Map<String, Integer> byLower = new LinkedHashMap<>()
    selectedCols.each { idx ->
        String lower = allCols[idx].name().toLowerCase(Locale.ROOT)
        if (!byLower.containsKey(lower)) byLower.put(lower, idx)
    }
    String token = keyToken != null ? keyToken.trim() : ''
    boolean isAuto = token.isEmpty() || token.equalsIgnoreCase('AUTO')
    if (!isAuto && tableKeys != null) {
        if (token.equalsIgnoreCase('PK')) {
            for (def k : tableKeys) {
                if (k.primaryKey()) {
                    def m = matchKeyColumns(k, byLower)
                    if (m != null) return m
                }
            }
        } else if (token.startsWith('IDX:')) {
            String target = token.substring(4).trim()
            for (def k : tableKeys) {
                if (!k.primaryKey() && k.name().equalsIgnoreCase(target)) {
                    def m = matchKeyColumns(k, byLower)
                    if (m != null) return m
                }
            }
        }
    }
    if (tableKeys != null) {
        for (def k : tableKeys) {
            if (k.primaryKey()) {
                def m = matchKeyColumns(k, byLower)
                if (m != null) return m
            }
        }
        for (def k : tableKeys) {
            if (!k.primaryKey()) {
                def m = matchKeyColumns(k, byLower)
                if (m != null) return m
            }
        }
    }
    for (int idx : selectedCols) {
        if (allCols[idx].name().equalsIgnoreCase('id')) return [idx]
    }
    for (int idx : selectedCols) {
        if (allCols[idx].name().toLowerCase(Locale.ROOT).endsWith('_id')) return [idx]
    }
    return [selectedCols[0]]
}

def dbms = binding.hasVariable('DIALECT') && DIALECT != null ? DIALECT.getDbms() : null
def tableObj = binding.hasVariable('TABLE') ? TABLE : null
def nl = binding.hasVariable('NEWLINE') && NEWLINE != null ? NEWLINE : '\n'
def tableKeys = binding.hasVariable('TABLE_KEYS') && TABLE_KEYS != null ? TABLE_KEYS : []
def keyToken = binding.hasVariable('UPDATE_KEY_TOKEN') ? UPDATE_KEY_TOKEN : 'AUTO'
def table = quoteTable(tableObj, dbms)
def lines = []

ROWS.each { row ->
    def selectedCols = []
    COLUMNS.eachWithIndex { col, idx ->
        if (isSelected(row, col)) selectedCols.add(idx)
    }
    if (selectedCols.isEmpty()) return

    def keyCols = resolveKeyCols(COLUMNS, selectedCols, tableKeys, keyToken)
    def keySet = new LinkedHashSet(keyCols)
    boolean skipKeysInSet = selectedCols.size() > keySet.size()

    def assignments = []
    selectedCols.each { idx ->
        if (skipKeysInSet && keySet.contains(idx)) return
        def col = COLUMNS[idx]
        assignments.add(quoteIdent(col.name(), dbms) + ' = ' + formatLiteral(row, col, FORMATTER, dbms))
    }
    def whereParts = keyCols.collect { idx ->
        buildEqualsPredicate(row, COLUMNS[idx], FORMATTER, dbms)
    }
    lines.add('UPDATE ' + table + ' SET ' + assignments.join(', ') + ' WHERE ' + whereParts.join(' AND ') + ';')
}

OUT.append(lines.join(nl))
