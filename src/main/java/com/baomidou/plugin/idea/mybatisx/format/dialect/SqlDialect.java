package com.baomidou.plugin.idea.mybatisx.format.dialect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Immutable SQL dialect metadata defining keywords, compound clauses, functions,
 * data types, and quote rules.
 */
public final class SqlDialect {
    private final String name;
    private final String requestedName;
    private final boolean fallbackUsed;
    private final String fallbackWarning;
    private final Set<String> keywords;
    private final Set<String> compoundKeywords;
    private final Set<String> functions;
    private final Set<String> disabledFunctions;
    private final Set<String> dataTypes;
    private final QuotePair primaryIdentifierQuote;
    private final Set<QuotePair> recognizedIdentifierQuotes;
    private final Set<Character> stringQuotes;
    private final boolean supportsDollarQuotedStrings;
    private final boolean supportsHashLineComment;
    private final List<String> inheritanceChain;

    public SqlDialect(String name,
                      String requestedName,
                      boolean fallbackUsed,
                      String fallbackWarning,
                      Set<String> keywords,
                      Set<String> compoundKeywords,
                      Set<String> functions,
                      Set<String> dataTypes,
                      QuotePair primaryIdentifierQuote,
                      Set<QuotePair> recognizedIdentifierQuotes,
                      Set<Character> stringQuotes,
                      boolean supportsDollarQuotedStrings,
                      boolean supportsHashLineComment) {
        this(
            name,
            requestedName,
            fallbackUsed,
            fallbackWarning,
            keywords,
            compoundKeywords,
            functions,
            Collections.emptySet(),
            dataTypes,
            primaryIdentifierQuote,
            recognizedIdentifierQuotes,
            stringQuotes,
            supportsDollarQuotedStrings,
            supportsHashLineComment
        );
    }

    public SqlDialect(String name,
                      String requestedName,
                      boolean fallbackUsed,
                      String fallbackWarning,
                      Set<String> keywords,
                      Set<String> compoundKeywords,
                      Set<String> functions,
                      Set<String> disabledFunctions,
                      Set<String> dataTypes,
                      QuotePair primaryIdentifierQuote,
                      Set<QuotePair> recognizedIdentifierQuotes,
                      Set<Character> stringQuotes,
                      boolean supportsDollarQuotedStrings,
                      boolean supportsHashLineComment) {
        this(
            name,
            requestedName,
            fallbackUsed,
            fallbackWarning,
            keywords,
            compoundKeywords,
            functions,
            disabledFunctions,
            dataTypes,
            primaryIdentifierQuote,
            recognizedIdentifierQuotes,
            stringQuotes,
            supportsDollarQuotedStrings,
            supportsHashLineComment,
            Collections.emptyList()
        );
    }

    public SqlDialect(String name,
                      String requestedName,
                      boolean fallbackUsed,
                      String fallbackWarning,
                      Set<String> keywords,
                      Set<String> compoundKeywords,
                      Set<String> functions,
                      Set<String> disabledFunctions,
                      Set<String> dataTypes,
                      QuotePair primaryIdentifierQuote,
                      Set<QuotePair> recognizedIdentifierQuotes,
                      Set<Character> stringQuotes,
                      boolean supportsDollarQuotedStrings,
                      boolean supportsHashLineComment,
                      List<String> inheritanceChain) {
        this.name = name;
        this.requestedName = requestedName;
        this.fallbackUsed = fallbackUsed;
        this.fallbackWarning = fallbackWarning;
        this.keywords = Collections.unmodifiableSet(new LinkedHashSet<>(keywords));
        this.compoundKeywords = Collections.unmodifiableSet(new LinkedHashSet<>(compoundKeywords));
        this.functions = Collections.unmodifiableSet(new LinkedHashSet<>(functions));
        this.disabledFunctions = disabledFunctions == null || disabledFunctions.isEmpty()
            ? Collections.emptySet()
            : Collections.unmodifiableSet(new LinkedHashSet<>(disabledFunctions));
        this.dataTypes = Collections.unmodifiableSet(new LinkedHashSet<>(dataTypes));
        this.primaryIdentifierQuote = primaryIdentifierQuote;
        this.recognizedIdentifierQuotes = Collections.unmodifiableSet(new LinkedHashSet<>(recognizedIdentifierQuotes));
        this.stringQuotes = Collections.unmodifiableSet(new LinkedHashSet<>(stringQuotes));
        this.supportsDollarQuotedStrings = supportsDollarQuotedStrings;
        this.supportsHashLineComment = supportsHashLineComment;
        this.inheritanceChain = inheritanceChain == null || inheritanceChain.isEmpty()
            ? Collections.emptyList()
            : Collections.unmodifiableList(new ArrayList<>(inheritanceChain));
    }

    public String getName() {
        return name;
    }

    public String getRequestedName() {
        return requestedName;
    }

    public boolean isFallbackUsed() {
        return fallbackUsed;
    }

    public String getFallbackWarning() {
        return fallbackWarning;
    }

    public Set<String> getKeywords() {
        return keywords;
    }

    public Set<String> getCompoundKeywords() {
        return compoundKeywords;
    }

    public Set<String> getFunctions() {
        return functions;
    }

    public Set<String> getDisabledFunctions() {
        return disabledFunctions;
    }

    public Set<String> getDataTypes() {
        return dataTypes;
    }

    public QuotePair getPrimaryIdentifierQuote() {
        return primaryIdentifierQuote;
    }

    public Set<QuotePair> getRecognizedIdentifierQuotes() {
        return recognizedIdentifierQuotes;
    }

    public Set<Character> getStringQuotes() {
        return stringQuotes;
    }

    public boolean isSupportsDollarQuotedStrings() {
        return supportsDollarQuotedStrings;
    }

    public boolean isSupportsHashLineComment() {
        return supportsHashLineComment;
    }

    /**
     * Ancestor dialect names ordered from nearest parent to root (empty for built-in dialects).
     */
    public List<String> getInheritanceChain() {
        return inheritanceChain;
    }

    public boolean isKeyword(String word) {
        return word != null && keywords.contains(word.toUpperCase(Locale.ROOT));
    }

    public boolean isCompoundKeyword(String phrase) {
        return phrase != null && compoundKeywords.contains(phrase.toUpperCase(Locale.ROOT));
    }

    public boolean isFunction(String word) {
        return word != null && functions.contains(word.toUpperCase(Locale.ROOT));
    }

    /**
     * Returns {@code true} when {@code word} was explicitly gated off or disabled for this dialect
     * (for example, a MySQL 5.7+ / 8.0+ function when highlighting against MySQL 5.6).
     */
    public boolean isDisabledFunction(String word) {
        return word != null && !disabledFunctions.isEmpty() && disabledFunctions.contains(word.toUpperCase(Locale.ROOT));
    }

    public boolean isDataType(String word) {
        return word != null && dataTypes.contains(word.toUpperCase(Locale.ROOT));
    }

    public boolean isIdentifierQuoteOpen(char ch) {
        for (QuotePair pair : recognizedIdentifierQuotes) {
            if (pair.getOpen() == ch) {
                return true;
            }
        }
        return false;
    }

    public QuotePair findIdentifierQuoteByOpen(char ch) {
        for (QuotePair pair : recognizedIdentifierQuotes) {
            if (pair.getOpen() == ch) {
                return pair;
            }
        }
        return null;
    }

    public boolean isStringQuote(char ch) {
        return stringQuotes.contains(ch);
    }

    public SqlDialect withFallbackMetadata(String requestedName, String warning) {
        return new SqlDialect(
            this.name,
            requestedName,
            true,
            warning,
            this.keywords,
            this.compoundKeywords,
            this.functions,
            this.disabledFunctions,
            this.dataTypes,
            this.primaryIdentifierQuote,
            this.recognizedIdentifierQuotes,
            this.stringQuotes,
            this.supportsDollarQuotedStrings,
            this.supportsHashLineComment,
            this.inheritanceChain
        );
    }

    public Builder toBuilder(String newName) {
        return new Builder(newName)
            .addKeywords(this.keywords)
            .addCompoundKeywords(this.compoundKeywords)
            .addFunctions(this.functions)
            .addDataTypes(this.dataTypes)
            .primaryIdentifierQuote(this.primaryIdentifierQuote)
            .addRecognizedIdentifierQuotes(this.recognizedIdentifierQuotes)
            .addStringQuotes(this.stringQuotes)
            .supportsDollarQuotedStrings(this.supportsDollarQuotedStrings)
            .supportsHashLineComment(this.supportsHashLineComment);
    }

    public static Builder builder(String name) {
        return new Builder(name);
    }

    public static final class Builder {
        private final String name;
        private final Set<String> keywords = new LinkedHashSet<>();
        private final Set<String> compoundKeywords = new LinkedHashSet<>();
        private final Set<String> functions = new LinkedHashSet<>();
        private final Set<String> dataTypes = new LinkedHashSet<>();
        private QuotePair primaryIdentifierQuote = QuotePair.DOUBLE_QUOTE;
        private final Set<QuotePair> recognizedIdentifierQuotes = new LinkedHashSet<>();
        private final Set<Character> stringQuotes = new LinkedHashSet<>();
        private boolean supportsDollarQuotedStrings;
        private boolean supportsHashLineComment;
        private final List<String> inheritanceChain = new ArrayList<>();

        public Builder(String name) {
            this.name = name;
        }

        public Builder addKeyword(String keyword) {
            if (keyword != null && !keyword.isBlank()) {
                String normalized = normalizePhrase(keyword);
                if (normalized.indexOf(' ') >= 0) {
                    this.compoundKeywords.add(normalized);
                    for (String part : normalized.split(" ")) {
                        this.keywords.add(part);
                    }
                } else {
                    this.keywords.add(normalized);
                }
            }
            return this;
        }

        public Builder addKeywords(Iterable<String> items) {
            if (items != null) {
                for (String item : items) {
                    addKeyword(item);
                }
            }
            return this;
        }

        public Builder addKeywords(String... items) {
            if (items != null) {
                for (String item : items) {
                    addKeyword(item);
                }
            }
            return this;
        }

        public Builder addCompoundKeywords(Iterable<String> items) {
            if (items != null) {
                for (String item : items) {
                    if (item != null && !item.isBlank()) {
                        this.compoundKeywords.add(normalizePhrase(item));
                    }
                }
            }
            return this;
        }

        public Builder addCompoundKeywords(String... items) {
            if (items != null) {
                for (String item : items) {
                    if (item != null && !item.isBlank()) {
                        this.compoundKeywords.add(normalizePhrase(item));
                    }
                }
            }
            return this;
        }

        public Builder addFunction(String fn) {
            if (fn != null && !fn.isBlank()) {
                this.functions.add(fn.trim().toUpperCase(Locale.ROOT));
            }
            return this;
        }

        public Builder addFunctions(Iterable<String> items) {
            if (items != null) {
                for (String item : items) {
                    addFunction(item);
                }
            }
            return this;
        }

        public Builder addFunctions(String... items) {
            if (items != null) {
                for (String item : items) {
                    addFunction(item);
                }
            }
            return this;
        }

        public Builder addDataTypes(Iterable<String> items) {
            if (items != null) {
                for (String item : items) {
                    if (item != null && !item.isBlank()) {
                        this.dataTypes.add(item.trim().toUpperCase(Locale.ROOT));
                    }
                }
            }
            return this;
        }

        public Builder addDataTypes(String... items) {
            if (items != null) {
                for (String item : items) {
                    if (item != null && !item.isBlank()) {
                        this.dataTypes.add(item.trim().toUpperCase(Locale.ROOT));
                    }
                }
            }
            return this;
        }

        public Builder primaryIdentifierQuote(QuotePair quote) {
            if (quote != null) {
                this.primaryIdentifierQuote = quote;
                this.recognizedIdentifierQuotes.add(quote);
            }
            return this;
        }

        public Builder addRecognizedIdentifierQuote(QuotePair quote) {
            if (quote != null) {
                this.recognizedIdentifierQuotes.add(quote);
            }
            return this;
        }

        public Builder addRecognizedIdentifierQuotes(Iterable<QuotePair> quotes) {
            if (quotes != null) {
                for (QuotePair quote : quotes) {
                    addRecognizedIdentifierQuote(quote);
                }
            }
            return this;
        }

        public Builder addStringQuote(char quote) {
            this.stringQuotes.add(quote);
            return this;
        }

        public Builder addStringQuotes(Iterable<Character> quotes) {
            if (quotes != null) {
                for (Character q : quotes) {
                    if (q != null) {
                        this.stringQuotes.add(q);
                    }
                }
            }
            return this;
        }

        public Builder supportsDollarQuotedStrings(boolean enabled) {
            this.supportsDollarQuotedStrings = enabled;
            return this;
        }

        public Builder supportsHashLineComment(boolean enabled) {
            this.supportsHashLineComment = enabled;
            return this;
        }

        public Builder inheritanceChain(List<String> chain) {
            this.inheritanceChain.clear();
            if (chain != null) {
                for (String item : chain) {
                    if (item != null && !item.isBlank()) {
                        this.inheritanceChain.add(item.trim());
                    }
                }
            }
            return this;
        }

        public SqlDialect build() {
            if (recognizedIdentifierQuotes.isEmpty()) {
                recognizedIdentifierQuotes.add(primaryIdentifierQuote);
            }
            if (stringQuotes.isEmpty()) {
                stringQuotes.add('\'');
            }
            return new SqlDialect(
                name,
                name,
                false,
                null,
                keywords,
                compoundKeywords,
                functions,
                Collections.emptySet(),
                dataTypes,
                primaryIdentifierQuote,
                recognizedIdentifierQuotes,
                stringQuotes,
                supportsDollarQuotedStrings,
                supportsHashLineComment,
                inheritanceChain
            );
        }

        private static String normalizePhrase(String raw) {
            return raw.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
        }
    }
}
