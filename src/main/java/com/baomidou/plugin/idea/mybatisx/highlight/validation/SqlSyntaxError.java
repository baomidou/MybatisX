package com.baomidou.plugin.idea.mybatisx.highlight.validation;

/**
 * Represents a single SQL syntax error mapped back to the original source text.
 *
 * @param startOffset 0-based inclusive start offset in the original text
 * @param endOffset   0-based exclusive end offset in the original text
 * @param line        1-based line number reported by the parser (or computed from offset)
 * @param column      1-based column number reported by the parser (or computed from offset)
 * @param message     human-readable syntax error message
 */
public record SqlSyntaxError(
    int startOffset,
    int endOffset,
    int line,
    int column,
    String message
) {
}
