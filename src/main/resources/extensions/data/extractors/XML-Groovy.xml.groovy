/*
 * MybatisX / DataGrip compatible Groovy extractor: XML
 * Generates structured XML (<data><row>...</row></data>) with sanitized element names.
 * Available context variables: COLUMNS, ALL_COLUMNS, ROWS, OUT, FORMATTER, TRANSPOSED, TABLE, DIALECT, NEWLINE, PROJECT
 */

def isSelected(row, col) {
    return row.metaClass.respondsTo(row, 'hasValue', col) ? row.hasValue(col) : true
}

def sanitizeTag(String raw) {
    String cleaned = raw.trim().replaceAll('[^a-zA-Z0-9_.-]', '_')
    if (cleaned.isEmpty()) return 'col'
    char first = cleaned.charAt(0)
    if (!Character.isLetter(first) && first != ((char) '_')) return '_' + cleaned
    return cleaned
}

def escapeXml(String raw) {
    return raw.replace('&', '&amp;')
            .replace('<', '&lt;')
            .replace('>', '&gt;')
            .replace('"', '&quot;')
}

def nl = binding.hasVariable('NEWLINE') && NEWLINE != null ? NEWLINE : '\n'
if (COLUMNS == null || COLUMNS.isEmpty()) {
    OUT.append('<data/>')
    return
}

OUT.append('<data>').append(nl)
ROWS.each { row ->
    OUT.append('  <row>').append(nl)
    COLUMNS.each { col ->
        if (!isSelected(row, col)) return
        String tag = sanitizeTag(col.name())
        def val = row.value(col)
        if (val == null) {
            OUT.append('    <').append(tag).append('/>').append(nl)
        } else {
            OUT.append('    <').append(tag).append('>')
               .append(escapeXml(FORMATTER.format(row, col)))
               .append('</').append(tag).append('>').append(nl)
        }
    }
    OUT.append('  </row>').append(nl)
}
OUT.append('</data>')
