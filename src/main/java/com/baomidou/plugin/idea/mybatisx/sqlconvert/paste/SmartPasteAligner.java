package com.baomidou.plugin.idea.mybatisx.sqlconvert.paste;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.paste.SmartPasteParser.ParseResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.paste.SmartPasteParser.ParsedEntry;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.sample.SqlVariableColumnBindingExtractor.VariableColumnBinding;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Aligns parsed web/clipboard key-value entries onto MyBatis SQL variables using a multi-level
 * cascade: exact name -> leaf name -> camelCase/snake_case normalization -> SQL column reverse lookup
 * (e.g. {@code wl.warehouse_area_no = #{areaNo}} aligns {@code warehouse_area_no}/{@code warehouseAreaNo} -> {@code areaNo})
 * -> unambiguous suffix match. Unmatched entries are preserved so the user can assign them with one click.
 */
public final class SmartPasteAligner {

    public enum MatchLevel {
        EXACT,
        LEAF,
        NORMALIZED,
        SQL_COLUMN,
        SUFFIX
    }

    public record AlignedVariable(
        @NotNull String variableName,
        @NotNull String sourceKey,
        @NotNull ParsedEntry entry,
        @NotNull List<String> extraCandidates,
        @NotNull MatchLevel matchLevel
    ) {
    }

    public record UnmatchedEntry(
        @NotNull String sourceKey,
        @NotNull String value,
        boolean isCollectionLike
    ) {
    }

    public record AlignmentResult(
        @NotNull SmartPasteParser.FormatType format,
        @NotNull Map<String, AlignedVariable> matched,
        @NotNull List<UnmatchedEntry> unmatched
    ) {
        public static AlignmentResult empty() {
            return new AlignmentResult(SmartPasteParser.FormatType.UNKNOWN, Map.of(), List.of());
        }

        public boolean isEmpty() {
            return matched.isEmpty() && unmatched.isEmpty();
        }
    }

    private SmartPasteAligner() {
    }

    public static @NotNull AlignmentResult align(@NotNull ParseResult parseResult,
                                                 @NotNull List<SqlVariableSpec> specs,
                                                 @Nullable Map<String, VariableColumnBinding> columnBindings) {
        if (parseResult.isEmpty()) {
            return AlignmentResult.empty();
        }
        Map<String, VariableColumnBinding> bindings = columnBindings != null ? columnBindings : Map.of();

        List<ParsedEntry> entries = parseResult.entries();
        Map<String, Integer> exactIdx = new LinkedHashMap<>();
        Map<String, Integer> leafIdx = new LinkedHashMap<>();
        Map<String, Integer> normIdx = new LinkedHashMap<>();
        Map<String, Integer> normLeafIdx = new LinkedHashMap<>();

        for (int i = 0; i < entries.size(); i++) {
            String key = entries.get(i).key();
            exactIdx.putIfAbsent(key, i);
            String leaf = leafSegment(key);
            leafIdx.putIfAbsent(leaf, i);
            normIdx.putIfAbsent(normalizeIdentifier(key), i);
            normLeafIdx.putIfAbsent(normalizeIdentifier(leaf), i);
        }

        Map<String, AlignedVariable> matched = new LinkedHashMap<>();
        Set<Integer> consumedEntryIndices = new HashSet<>();

        // Pass 1..4: exact, leaf, normalized, SQL column reverse lookup
        for (SqlVariableSpec spec : specs) {
            String varName = spec.getName();
            String varLeaf = leafSegment(varName);
            String normVar = normalizeIdentifier(varName);
            String normVarLeaf = normalizeIdentifier(varLeaf);

            Integer hit = null;
            MatchLevel level = null;

            // Level 1: exact
            if (exactIdx.containsKey(varName)) {
                hit = exactIdx.get(varName);
                level = MatchLevel.EXACT;
            }
            // Level 2: leaf exact (e.g. "user.name" <-> "name")
            else if (exactIdx.containsKey(varLeaf)) {
                hit = exactIdx.get(varLeaf);
                level = MatchLevel.LEAF;
            } else if (leafIdx.containsKey(varLeaf)) {
                hit = leafIdx.get(varLeaf);
                level = MatchLevel.LEAF;
            }
            // Level 3: camelCase / snake_case normalized
            else if (!normVar.isEmpty() && normIdx.containsKey(normVar)) {
                hit = normIdx.get(normVar);
                level = MatchLevel.NORMALIZED;
            } else if (!normVarLeaf.isEmpty() && normLeafIdx.containsKey(normVarLeaf)) {
                hit = normLeafIdx.get(normVarLeaf);
                level = MatchLevel.NORMALIZED;
            }
            // Level 4: SQL column reverse lookup (e.g. wl.warehouse_area_no = #{areaNo})
            else {
                VariableColumnBinding binding = bindings.get(varName);
                if (binding != null) {
                    String normCol = normalizeIdentifier(binding.columnName());
                    if (!normCol.isEmpty()) {
                        if (normIdx.containsKey(normCol)) {
                            hit = normIdx.get(normCol);
                            level = MatchLevel.SQL_COLUMN;
                        } else if (normLeafIdx.containsKey(normCol)) {
                            hit = normLeafIdx.get(normCol);
                            level = MatchLevel.SQL_COLUMN;
                        }
                    }
                }
            }

            if (hit != null && level != null) {
                ParsedEntry e = entries.get(hit);
                consumedEntryIndices.add(hit);
                List<String> extras = parseResult.extraCandidatesByKey().getOrDefault(e.key(), List.of());
                matched.put(varName, new AlignedVariable(varName, e.key(), e, extras, level));
            }
        }

        // Pass 5: unambiguous suffix match for remaining unmatched variables (e.g. warehouseAreaNo -> areaNo)
        for (SqlVariableSpec spec : specs) {
            String varName = spec.getName();
            if (matched.containsKey(varName)) {
                continue;
            }
            String normVarLeaf = normalizeIdentifier(leafSegment(varName));
            if (normVarLeaf.length() < 5) {
                continue;
            }
            int candidateIdx = -1;
            int matchesFound = 0;
            for (int i = 0; i < entries.size(); i++) {
                if (consumedEntryIndices.contains(i)) {
                    continue;
                }
                String normEntryLeaf = normalizeIdentifier(leafSegment(entries.get(i).key()));
                if (normEntryLeaf.length() > normVarLeaf.length() && normEntryLeaf.endsWith(normVarLeaf)) {
                    candidateIdx = i;
                    matchesFound++;
                } else if (normVarLeaf.length() > normEntryLeaf.length()
                    && normEntryLeaf.length() >= 5
                    && normVarLeaf.endsWith(normEntryLeaf)) {
                    candidateIdx = i;
                    matchesFound++;
                }
            }
            if (matchesFound == 1 && candidateIdx >= 0) {
                ParsedEntry e = entries.get(candidateIdx);
                consumedEntryIndices.add(candidateIdx);
                List<String> extras = parseResult.extraCandidatesByKey().getOrDefault(e.key(), List.of());
                matched.put(varName, new AlignedVariable(varName, e.key(), e, extras, MatchLevel.SUFFIX));
            }
        }

        // Collect all non-null unmatched entries so user can one-click assign them
        List<UnmatchedEntry> unmatched = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            if (consumedEntryIndices.contains(i)) {
                continue;
            }
            ParsedEntry e = entries.get(i);
            if (!e.isNull() && e.rawValue() != null && !e.rawValue().isBlank()) {
                unmatched.add(new UnmatchedEntry(e.key(), e.rawValue(), e.isCollectionLike()));
            }
        }

        return new AlignmentResult(
            parseResult.format(),
            Collections.unmodifiableMap(matched),
            Collections.unmodifiableList(unmatched)
        );
    }

    /**
     * Applies matched entries onto {@code targetValues}, returning the number of variables updated.
     */
    public static int applyMatched(@NotNull AlignmentResult alignment,
                                   @NotNull List<SqlVariableSpec> specs,
                                   @NotNull Map<String, SqlVariableValue> targetValues) {
        int updated = 0;
        for (SqlVariableSpec spec : specs) {
            AlignedVariable aligned = alignment.matched().get(spec.getName());
            if (aligned == null) {
                continue;
            }
            SqlVariableValue current = targetValues.computeIfAbsent(
                spec.getName(), k -> new SqlVariableValue(true, spec.getType(), "")
            );
            ParsedEntry entry = aligned.entry();
            if (entry.isNull()) {
                current.setEnabled(false);
            } else {
                current.setEnabled(true);
                if (entry.isCollectionLike()) {
                    current.setType(SqlVariableType.COLLECTION);
                } else if (entry.booleanHint() != null && current.getType() != SqlVariableType.RAW) {
                    current.setType(SqlVariableType.BOOLEAN);
                } else if (entry.numberHint() != null
                    && current.getType() != SqlVariableType.RAW
                    && current.getType() != SqlVariableType.STRING) {
                    current.setType(SqlVariableType.NUMBER);
                }
                current.setRawText(entry.rawValue() != null ? entry.rawValue() : "");
            }
            updated++;
        }
        return updated;
    }

    static @NotNull String normalizeIdentifier(@NotNull String ident) {
        StringBuilder sb = new StringBuilder(ident.length());
        for (int i = 0; i < ident.length(); i++) {
            char c = ident.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    private static @NotNull String leafSegment(@NotNull String key) {
        int dot = key.lastIndexOf('.');
        return dot >= 0 && dot + 1 < key.length() ? key.substring(dot + 1) : key;
    }
}
