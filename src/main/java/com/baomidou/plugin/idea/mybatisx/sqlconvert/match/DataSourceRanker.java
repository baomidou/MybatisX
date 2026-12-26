package com.baomidou.plugin.idea.mybatisx.sqlconvert.match;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.DataSourceDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SchemaDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.JdbcUrlParser.ParsedJdbcUrl;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.XmlDataSourceContext.JdbcEndpointHint;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure-Java scoring and ranking engine that ranks configured DataSources and their Schemas/Databases
 * by likelihood for a given Mapper XML statement and its owning engineering project.
 * <p>
 * Rules:
 * <ul>
 *   <li>Highest-likelihood DataSources and Schemas are always placed first.</li>
 *   <li>System schemas ({@code information_schema}, {@code mysql}, {@code performance_schema}, {@code sys},
 *       {@code pg_catalog}, etc.) are heavily penalized so business databases always rank ahead.</li>
 *   <li>First open never defaults to empty: if only 1 DataSource or 1 non-system Schema exists it is
 *       selected directly; if multiple exist, the highest-likelihood candidate is auto-selected.</li>
 *   <li>Explicit user overrides persisted for the same project/module scope are respected when still valid.</li>
 * </ul>
 * <p>
 * IMPORTANT: Contains ZERO {@code com.intellij.database.*} imports.
 */
public final class DataSourceRanker {

    private static final Set<String> SYSTEM_SCHEMAS = Set.of(
        "information_schema",
        "performance_schema",
        "mysql",
        "sys",
        "pg_catalog",
        "pg_toast",
        "pg_temp_1",
        "pg_toast_temp_1",
        "tempdb",
        "model",
        "msdb",
        "master",
        "sysaux",
        "system",
        "xdb",
        "ctxsys",
        "mdsys",
        "outln",
        "wmsys",
        "ordsys",
        "orddata",
        "olapsys",
        "dbsnmp",
        "appqossys",
        "gsmadmin_internal",
        "dvsys",
        "lbacsys",
        "au_sys",
        "default_system"
    );

    private DataSourceRanker() {
    }

    public record RankResult(@NotNull List<DataSourceDescriptor> rankedDataSources,
                             @Nullable DataSourceDescriptor recommendedDataSource,
                             @NotNull Map<String, @Nullable String> recommendedSchemaByDsId,
                             @NotNull Map<String, Integer> dataSourceScores,
                             @NotNull Map<String, Map<String, Integer>> schemaScoresByDsId) {

        public @Nullable String getRecommendedSchema(@Nullable String dataSourceId) {
            return dataSourceId == null ? null : recommendedSchemaByDsId.get(dataSourceId);
        }
    }

    /**
     * Ranks DataSources and their Schemas for the given {@link XmlDataSourceContext}.
     *
     * @param rawDataSources         DataSources returned by {@code SqlExecutionBridge.listDataSources()}
     * @param context                Project/module/SQL clues for the target Mapper XML
     * @param tableHitsByDsAndSchema Map of {@code dataSourceId -> (schemaKey -> matchedTableCount)}
     * @param savedDataSourceId      Previously user-selected DataSource ID for this scope (nullable)
     * @param savedSchemaByDsId      Previously user-selected Schema key per DataSource ID for this scope (nullable)
     * @param sqlIsMutating          Whether the SQL is a write/DDL statement (mild tie-breaker against read-only DS)
     */
    public static @NotNull RankResult rank(@NotNull List<DataSourceDescriptor> rawDataSources,
                                           @NotNull XmlDataSourceContext context,
                                           @NotNull Map<String, Map<String, Integer>> tableHitsByDsAndSchema,
                                           @Nullable String savedDataSourceId,
                                           @Nullable Map<String, String> savedSchemaByDsId,
                                           boolean sqlIsMutating) {
        if (rawDataSources.isEmpty()) {
            return new RankResult(List.of(), null, Map.of(), Map.of(), Map.of());
        }

        int totalReferencedTables = context.getReferencedTableNames().size();
        Set<String> explicitSqlSchemas = context.getExplicitSqlSchemas();
        Set<String> tablePrefixTokens = context.getTablePrefixTokens();
        Set<String> projectDbmsSet = collectConfiguredDbms(context);

        List<ScoredDataSource> scoredList = new ArrayList<>(rawDataSources.size());
        Map<String, Map<String, Integer>> schemaScoresByDsId = new LinkedHashMap<>();

        for (DataSourceDescriptor ds : rawDataSources) {
            ParsedJdbcUrl dsUrl = JdbcUrlParser.parse(ds.url());
            String dsDbms = JdbcUrlParser.normalizeDbms(
                ds.dbmsName().isBlank() && dsUrl != null ? dsUrl.dbms() : ds.dbmsName(),
                ds.url()
            );
            Map<String, Integer> schemaTableHits = tableHitsByDsAndSchema.getOrDefault(ds.id(), Map.of());

            // 1. Score and rank all schemas inside this DataSource
            List<ScoredSchema> scoredSchemas = new ArrayList<>(ds.schemas().size());
            Map<String, Integer> scoreMapForDs = new LinkedHashMap<>();
            int bestNonSystemSchemaScore = Integer.MIN_VALUE;

            for (SchemaDescriptor schema : ds.schemas()) {
                int tableHits = schemaTableHits.getOrDefault(schema.key(), 0);
                int sScore = scoreSchema(
                    schema,
                    dsUrl,
                    dsDbms,
                    context,
                    explicitSqlSchemas,
                    tablePrefixTokens,
                    tableHits,
                    totalReferencedTables
                );
                scoredSchemas.add(new ScoredSchema(schema, sScore));
                scoreMapForDs.put(schema.key(), sScore);
                if (!isSystemSchema(schema.key()) && sScore > bestNonSystemSchemaScore) {
                    bestNonSystemSchemaScore = sScore;
                }
            }

            scoredSchemas.sort(
                Comparator.comparingInt(ScoredSchema::score).reversed()
                    .thenComparing(s -> s.schema().displayName(), String.CASE_INSENSITIVE_ORDER)
            );

            List<SchemaDescriptor> rankedSchemas = new ArrayList<>(scoredSchemas.size());
            for (ScoredSchema ss : scoredSchemas) {
                rankedSchemas.add(ss.schema());
            }

            // Rebuild descriptor with schemas in ranked order
            DataSourceDescriptor rankedDs = new DataSourceDescriptor(
                ds.id(),
                ds.name(),
                ds.dbmsName(),
                ds.url(),
                ds.readOnly(),
                ds.icon(),
                ds.groupPath(),
                rankedSchemas
            );

            // 2. Score this DataSource itself
            int dsScore = scoreDataSource(
                rankedDs,
                dsUrl,
                dsDbms,
                bestNonSystemSchemaScore == Integer.MIN_VALUE ? 0 : bestNonSystemSchemaScore,
                context,
                projectDbmsSet,
                sqlIsMutating
            );

            scoredList.add(new ScoredDataSource(rankedDs, dsScore, scoredSchemas));
            schemaScoresByDsId.put(ds.id(), scoreMapForDs);
        }

        // 3. Sort DataSources by descending score, then case-insensitive name
        scoredList.sort(
            Comparator.comparingInt(ScoredDataSource::score).reversed()
                .thenComparing(s -> s.descriptor().name(), String.CASE_INSENSITIVE_ORDER)
        );

        List<DataSourceDescriptor> rankedDataSources = new ArrayList<>(scoredList.size());
        Map<String, Integer> dataSourceScores = new LinkedHashMap<>();
        Map<String, @Nullable String> recommendedSchemaByDsId = new LinkedHashMap<>();
        DataSourceDescriptor savedDsMatch = null;

        for (ScoredDataSource sds : scoredList) {
            DataSourceDescriptor ds = sds.descriptor();
            rankedDataSources.add(ds);
            dataSourceScores.put(ds.id(), sds.score());
            if (savedDataSourceId != null && Objects.equals(ds.id(), savedDataSourceId)) {
                savedDsMatch = ds;
            }
            String savedSchemaForThisDs = savedSchemaByDsId != null ? savedSchemaByDsId.get(ds.id()) : null;
            recommendedSchemaByDsId.put(ds.id(), pickRecommendedSchema(sds.scoredSchemas(), savedSchemaForThisDs));
        }

        // 4. Pick recommended DataSource:
        //    - If only 1 DataSource -> direct fill
        //    - Else if explicit saved preference exists -> honor it
        //    - Else -> highest-likelihood DataSource (never empty!)
        DataSourceDescriptor recommendedDs;
        if (rankedDataSources.size() == 1) {
            recommendedDs = rankedDataSources.get(0);
        } else if (savedDsMatch != null) {
            recommendedDs = savedDsMatch;
        } else {
            recommendedDs = rankedDataSources.get(0);
        }

        return new RankResult(
            rankedDataSources,
            recommendedDs,
            recommendedSchemaByDsId,
            dataSourceScores,
            schemaScoresByDsId
        );
    }

    /**
     * Picks the initial Schema key for a DataSource, never returning blank/null when at least one
     * non-system schema exists (unless the user explicitly saved a valid non-blank choice).
     */
    private static @Nullable String pickRecommendedSchema(@NotNull List<ScoredSchema> rankedSchemas,
                                                          @Nullable String savedSchemaKey) {
        if (rankedSchemas.isEmpty()) {
            return null;
        }
        // If only 1 schema exists -> directly fill it in!
        if (rankedSchemas.size() == 1) {
            return rankedSchemas.get(0).schema().key();
        }
        // If user explicitly chose a schema for this (scope, ds) and it still exists -> respect it
        if (savedSchemaKey != null && !savedSchemaKey.isBlank()) {
            for (ScoredSchema ss : rankedSchemas) {
                if (Objects.equals(ss.schema().key(), savedSchemaKey)) {
                    return ss.schema().key();
                }
            }
        }
        // Otherwise pick the highest-ranked non-system schema (index 0 is highest-ranked overall)
        for (ScoredSchema ss : rankedSchemas) {
            if (!isSystemSchema(ss.schema().key())) {
                return ss.schema().key();
            }
        }
        // Fallback if only system schemas exist: pick top one if it scored > -500, otherwise null (<default>)
        ScoredSchema top = rankedSchemas.get(0);
        return top.score() > -400 ? top.schema().key() : null;
    }

    private static int scoreSchema(@NotNull SchemaDescriptor schema,
                                   @Nullable ParsedJdbcUrl dsUrl,
                                   @NotNull String dsDbms,
                                   @NotNull XmlDataSourceContext context,
                                   @NotNull Set<String> explicitSqlSchemas,
                                   @NotNull Set<String> tablePrefixTokens,
                                   int tableHits,
                                   int totalReferencedTables) {
        int score = 0;
        String key = schema.key();
        String lowerKey = key.toLowerCase(Locale.ROOT);
        String leafName = extractSchemaLeaf(lowerKey);
        String catalogName = extractSchemaCatalog(lowerKey);

        // 0. Heavy penalty for system schemas so business schemas always float to the top
        if (isSystemSchema(lowerKey) || isSystemSchema(leafName)) {
            score -= 500;
        }

        // 1. Explicit SQL qualifier (e.g. FROM test_f1_ftw.ftw_factory_location)
        if (!explicitSqlSchemas.isEmpty()
            && (explicitSqlSchemas.contains(lowerKey)
                || explicitSqlSchemas.contains(leafName)
                || (catalogName != null && explicitSqlSchemas.contains(catalogName)))) {
            score += 1000;
        }

        // 2. Project/Module config JDBC URL database/schema match
        int bestConfigSchemaScore = 0;
        for (JdbcEndpointHint hint : context.getJdbcEndpoints()) {
            ParsedJdbcUrl ep = hint.parsedUrl();
            boolean dbMatches = matchesSchemaName(lowerKey, leafName, catalogName, ep.database());
            boolean schemaParamMatches = matchesSchemaName(lowerKey, leafName, catalogName, ep.schema());
            if (!dbMatches && !schemaParamMatches) {
                continue;
            }
            int candidateScore = switch (hint.moduleTier()) {
                case 1 -> 500;
                case 2 -> 450;
                default -> 380;
            };
            if (hint.activeProfileMatch()) {
                candidateScore += 160;
            } else if (isDevOrLocalProfile(hint.profile())) {
                candidateScore += 60;
            } else if (isProdProfile(hint.profile())) {
                candidateScore -= 40;
            }
            if (hint.configKey() != null && context.getDsAnnotationHints().contains(hint.configKey())) {
                candidateScore += 200;
            }
            // Extra bonus when the DataSource itself matches the exact same config endpoint's host+port
            if (dsUrl != null && hostPortMatches(dsUrl, ep)) {
                candidateScore += 220;
            } else if (!dsDbms.isBlank() && JdbcUrlParser.areDbmsCompatible(dsDbms, ep.dbms())) {
                candidateScore += 30;
            }
            if (candidateScore > bestConfigSchemaScore) {
                bestConfigSchemaScore = candidateScore;
            }
        }
        score += bestConfigSchemaScore;

        // 3. Introspected SQL table match in this schema
        if (tableHits > 0 && totalReferencedTables > 0) {
            int ratioBonus = (int) Math.round(240.0 * Math.min(tableHits, totalReferencedTables) / totalReferencedTables);
            int countBonus = Math.min(tableHits, 5) * 25;
            score += 260 + ratioBonus + countBonus;
        }

        // 4. DataSource's own JDBC URL default database/schema
        if (dsUrl != null) {
            if (matchesSchemaName(lowerKey, leafName, catalogName, dsUrl.schema())
                || matchesSchemaName(lowerKey, leafName, catalogName, dsUrl.database())) {
                score += 180;
            }
        }

        // 5. Name / token similarity with XML's owning engineering root, module, path, app name, @DS
        Set<String> schemaTokens = XmlDataSourceContext.tokenizeIdentifier(key);
        if (exactNameMatch(lowerKey, leafName, context)) {
            score += 150;
        }
        int sharedTokenScore = scoreSharedTokens(schemaTokens, context.getNameTokens(), 45, 135);
        score += sharedTokenScore;

        // 6. Table prefix token match (e.g. table `ftw_factory_location` -> prefix `ftw` matches `test_f1_ftw`)
        int prefixHits = 0;
        for (String prefix : tablePrefixTokens) {
            if (schemaTokens.contains(prefix)) {
                prefixHits++;
            }
        }
        score += Math.min(prefixHits, 2) * 35;

        return score;
    }

    private static int scoreDataSource(@NotNull DataSourceDescriptor ds,
                                       @Nullable ParsedJdbcUrl dsUrl,
                                       @NotNull String dsDbms,
                                       int bestSchemaScore,
                                       @NotNull XmlDataSourceContext context,
                                       @NotNull Set<String> projectDbmsSet,
                                       boolean sqlIsMutating) {
        int score = 0;

        // 1. Config JDBC URL match (host/port/database/dbms)
        int bestConfigDsScore = 0;
        for (JdbcEndpointHint hint : context.getJdbcEndpoints()) {
            ParsedJdbcUrl ep = hint.parsedUrl();
            int cand = 0;
            boolean hpMatch = dsUrl != null && hostPortMatches(dsUrl, ep);
            boolean hostOnlyMatch = dsUrl != null && !hpMatch && hostMatches(dsUrl, ep);
            boolean dbmsCompat = !dsDbms.isBlank() && JdbcUrlParser.areDbmsCompatible(dsDbms, ep.dbms());
            boolean dbInUrl = dsUrl != null && equalsIgnoreCaseNonBlank(dsUrl.database(), ep.database());
            boolean dbInSchemas = hasSchemaMatching(ds.schemas(), ep.database())
                || hasSchemaMatching(ds.schemas(), ep.schema());

            if (hpMatch && (dbInUrl || dbInSchemas)) {
                cand = 650;
            } else if (hpMatch) {
                cand = 480;
            } else if (hostOnlyMatch && dbmsCompat) {
                cand = 260;
            } else if ((dbInUrl || dbInSchemas) && dbmsCompat) {
                cand = 320;
            } else if (dbmsCompat) {
                cand = 40;
            }

            if (cand >= 200) {
                if (hint.moduleTier() == 1) {
                    cand += 60;
                } else if (hint.moduleTier() == 2) {
                    cand += 35;
                }
                if (hint.activeProfileMatch()) {
                    cand += 120;
                } else if (isDevOrLocalProfile(hint.profile())) {
                    cand += 45;
                } else if (isProdProfile(hint.profile())) {
                    cand -= 35;
                }
                if (hint.configKey() != null && context.getDsAnnotationHints().contains(hint.configKey())) {
                    cand += 160;
                }
            }
            if (cand > bestConfigDsScore) {
                bestConfigDsScore = cand;
            }
        }
        score += bestConfigDsScore;

        // Penalize DBMS mismatch if project explicitly configured a different DBMS
        if (!projectDbmsSet.isEmpty() && !dsDbms.isBlank()) {
            boolean anyCompat = false;
            for (String projDbms : projectDbmsSet) {
                if (JdbcUrlParser.areDbmsCompatible(projDbms, dsDbms)) {
                    anyCompat = true;
                    break;
                }
            }
            if (!anyCompat) {
                score -= 60;
            }
        }

        // 2. Lift DataSource by its best matching schema (captures introspected table hits + explicit SQL schema!)
        if (bestSchemaScore > 0) {
            score += (int) Math.round(bestSchemaScore * 0.85);
        }

        // 3. Name & folder groupPath similarity with engineering root / module / @DS / app name
        String dsNameLower = ds.name().toLowerCase(Locale.ROOT);
        if (context.getDsAnnotationHints().contains(dsNameLower)) {
            score += 250;
        }
        if (exactNameMatch(dsNameLower, dsNameLower, context)) {
            score += 180;
        }
        Set<String> dsTokens = new java.util.LinkedHashSet<>(XmlDataSourceContext.tokenizeIdentifier(ds.name()));
        if (ds.groupPath() != null && !ds.groupPath().isBlank()) {
            dsTokens.addAll(XmlDataSourceContext.tokenizeIdentifier(ds.groupPath()));
        }
        score += scoreSharedTokens(dsTokens, context.getNameTokens(), 45, 135);

        // 4. Mild tie-breaker: prefer writable DataSource for mutating SQL (INSERT/UPDATE/DELETE)
        if (sqlIsMutating && ds.readOnly()) {
            score -= 15;
        }

        return score;
    }

    public static boolean isSystemSchema(@Nullable String schemaKey) {
        if (schemaKey == null || schemaKey.isBlank()) {
            return false;
        }
        String lower = schemaKey.trim().toLowerCase(Locale.ROOT);
        if (SYSTEM_SCHEMAS.contains(lower)) {
            return true;
        }
        String leaf = extractSchemaLeaf(lower);
        return SYSTEM_SCHEMAS.contains(leaf) || leaf.startsWith("apex_") || leaf.startsWith("pg_temp_");
    }

    private static @NotNull String extractSchemaLeaf(@NotNull String lowerKey) {
        int dot = lowerKey.lastIndexOf('.');
        return dot >= 0 && dot + 1 < lowerKey.length() ? lowerKey.substring(dot + 1) : lowerKey;
    }

    private static @Nullable String extractSchemaCatalog(@NotNull String lowerKey) {
        int dot = lowerKey.indexOf('.');
        return dot > 0 ? lowerKey.substring(0, dot) : null;
    }

    private static boolean matchesSchemaName(@NotNull String lowerKey,
                                             @NotNull String leafName,
                                             @Nullable String catalogName,
                                             @Nullable String target) {
        if (target == null || target.isBlank()) {
            return false;
        }
        String t = target.trim().toLowerCase(Locale.ROOT);
        return lowerKey.equals(t) || leafName.equals(t) || (catalogName != null && catalogName.equals(t));
    }

    private static boolean hasSchemaMatching(@NotNull List<SchemaDescriptor> schemas, @Nullable String target) {
        if (target == null || target.isBlank()) {
            return false;
        }
        for (SchemaDescriptor s : schemas) {
            String lower = s.key().toLowerCase(Locale.ROOT);
            if (matchesSchemaName(lower, extractSchemaLeaf(lower), extractSchemaCatalog(lower), target)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hostPortMatches(@NotNull ParsedJdbcUrl a, @NotNull ParsedJdbcUrl b) {
        if (!hostMatches(a, b)) {
            return false;
        }
        Integer pa = a.effectivePort();
        Integer pb = b.effectivePort();
        return pa != null && pb != null && Objects.equals(pa, pb);
    }

    private static boolean hostMatches(@NotNull ParsedJdbcUrl a, @NotNull ParsedJdbcUrl b) {
        String ha = a.normalizedHost();
        String hb = b.normalizedHost();
        return ha != null && hb != null && ha.equals(hb);
    }

    private static boolean equalsIgnoreCaseNonBlank(@Nullable String a, @Nullable String b) {
        return a != null && !a.isBlank() && b != null && !b.isBlank() && a.equalsIgnoreCase(b);
    }

    private static boolean isDevOrLocalProfile(@Nullable String profile) {
        if (profile == null) {
            return false;
        }
        String p = profile.toLowerCase(Locale.ROOT);
        return p.equals("local") || p.equals("dev") || p.equals("development") || p.equals("test");
    }

    private static boolean isProdProfile(@Nullable String profile) {
        if (profile == null) {
            return false;
        }
        String p = profile.toLowerCase(Locale.ROOT);
        return p.equals("prod") || p.equals("prd") || p.equals("production") || p.equals("release");
    }

    private static boolean exactNameMatch(@NotNull String lowerKey,
                                          @NotNull String leafName,
                                          @NotNull XmlDataSourceContext context) {
        if (equalsIgnoreCaseNonBlank(lowerKey, context.getEngineeringRootName())
            || equalsIgnoreCaseNonBlank(leafName, context.getEngineeringRootName())
            || equalsIgnoreCaseNonBlank(lowerKey, context.getModuleName())
            || equalsIgnoreCaseNonBlank(leafName, context.getModuleName())) {
            return true;
        }
        for (String app : context.getApplicationNames()) {
            if (equalsIgnoreCaseNonBlank(lowerKey, app) || equalsIgnoreCaseNonBlank(leafName, app)) {
                return true;
            }
        }
        for (String dsHint : context.getDsAnnotationHints()) {
            if (equalsIgnoreCaseNonBlank(lowerKey, dsHint) || equalsIgnoreCaseNonBlank(leafName, dsHint)) {
                return true;
            }
        }
        return false;
    }

    private static int scoreSharedTokens(@NotNull Set<String> candidateTokens,
                                         @NotNull Set<String> contextTokens,
                                         int perTokenWeight,
                                         int cap) {
        if (candidateTokens.isEmpty() || contextTokens.isEmpty()) {
            return 0;
        }
        int total = 0;
        for (String tok : candidateTokens) {
            if (contextTokens.contains(tok)) {
                total += tok.length() >= 3 ? perTokenWeight : (perTokenWeight / 2);
                if (total >= cap) {
                    return cap;
                }
            }
        }
        return total;
    }

    private static @NotNull Set<String> collectConfiguredDbms(@NotNull XmlDataSourceContext context) {
        Set<String> set = new java.util.LinkedHashSet<>();
        for (JdbcEndpointHint hint : context.getJdbcEndpoints()) {
            String dbms = hint.parsedUrl().dbms();
            if (!dbms.isBlank()) {
                set.add(dbms);
            }
        }
        return set;
    }

    private record ScoredSchema(@NotNull SchemaDescriptor schema, int score) {
    }

    private record ScoredDataSource(@NotNull DataSourceDescriptor descriptor,
                                    int score,
                                    @NotNull List<ScoredSchema> scoredSchemas) {
    }
}
