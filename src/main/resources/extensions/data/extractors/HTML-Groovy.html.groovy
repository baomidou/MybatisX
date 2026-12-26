/*
 * MybatisX / DataGrip compatible Groovy extractor: HTML
 * Generates clean HTML <table> markup with escaped cell text.
 * Available context variables: COLUMNS, ALL_COLUMNS, ROWS, OUT, FORMATTER, TRANSPOSED, TABLE, DIALECT, NEWLINE, PROJECT
 */

def isSelected(row, col) {
    return row.metaClass.respondsTo(row, 'hasValue', col) ? row.hasValue(col) : true
}

def escapeHtml(String raw) {
    return raw.replace('&', '&amp;')
            .replace('<', '&lt;')
            .replace('>', '&gt;')
            .replace('"', '&quot;')
}

def nl = binding.hasVariable('NEWLINE') && NEWLINE != null ? NEWLINE : '\n'
if (COLUMNS == null || COLUMNS.isEmpty()) return

OUT.append('<table>').append(nl)
OUT.append('  <thead>').append(nl)
OUT.append('    <tr>').append(nl)
COLUMNS.each { col ->
    OUT.append('      <th>').append(escapeHtml(col.name())).append('</th>').append(nl)
}
OUT.append('    </tr>').append(nl)
OUT.append('  </thead>').append(nl)
OUT.append('  <tbody>').append(nl)
ROWS.each { row ->
    OUT.append('    <tr>').append(nl)
    COLUMNS.each { col ->
        String cell = (isSelected(row, col) && row.value(col) != null)
                ? escapeHtml(FORMATTER.format(row, col))
                : ''
        OUT.append('      <td>').append(cell).append('</td>').append(nl)
    }
    OUT.append('    </tr>').append(nl)
}
OUT.append('  </tbody>').append(nl)
OUT.append('</table>')
