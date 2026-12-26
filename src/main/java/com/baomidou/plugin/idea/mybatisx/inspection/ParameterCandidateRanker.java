package com.baomidou.plugin.idea.mybatisx.inspection;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java similarity scorer and ranker for MyBatis parameter replacement suggestions.
 * Ranks actual parameters / properties by edit distance, snake_case/camelCase equivalence,
 * subsequence/substring matching, common prefix/suffix, and context hints (e.g. collection types).
 */
public final class ParameterCandidateRanker {

    private ParameterCandidateRanker() {
    }

    public enum CandidateSource {
        PARAMETER(0),
        FOREACH(1),
        BIND(1),
        POJO_PROPERTY(2),
        NESTED_PROPERTY(3);

        private final int baseOrder;

        CandidateSource(int baseOrder) {
            this.baseOrder = baseOrder;
        }

        public int baseOrder() {
            return baseOrder;
        }
    }

    public record ParameterCandidate(
        @NotNull String path,
        @Nullable String typeText,
        @NotNull CandidateSource source,
        boolean collectionLike
    ) {
        public @NotNull String leafName() {
            int dot = path.lastIndexOf('.');
            return dot >= 0 && dot + 1 < path.length() ? path.substring(dot + 1) : path;
        }
    }

    public static @NotNull List<ParameterCandidate> rank(@NotNull String query,
                                                         @NotNull Collection<ParameterCandidate> candidates,
                                                         @Nullable String failingLeaf,
                                                         boolean preferCollection) {
        if (candidates.isEmpty()) {
            return List.of();
        }
        record Scored(ParameterCandidate candidate, double score, int originalIndex) {
        }
        List<Scored> scored = new ArrayList<>(candidates.size());
        int idx = 0;
        for (ParameterCandidate candidate : candidates) {
            double s = scoreCandidate(query, candidate, failingLeaf, preferCollection);
            scored.add(new Scored(candidate, s, idx++));
        }
        scored.sort(Comparator
            .comparingDouble((Scored s) -> s.score)
            .thenComparingInt(s -> s.candidate.source().baseOrder())
            .thenComparingInt(s -> s.originalIndex));

        List<ParameterCandidate> result = new ArrayList<>(scored.size());
        for (Scored s : scored) {
            result.add(s.candidate);
        }
        return result;
    }

    /**
     * Computes a similarity score between {@code query} and {@code candidate} (lower is better).
     */
    public static double scoreCandidate(@NotNull String query,
                                        @NotNull ParameterCandidate candidate,
                                        @Nullable String failingLeaf,
                                        boolean preferCollection) {
        double fullScore = nameDistance(query, candidate.path());
        double best = fullScore;

        String candidateLeaf = candidate.leafName();
        if (failingLeaf != null && !failingLeaf.isEmpty()) {
            double leafScore = nameDistance(failingLeaf, candidateLeaf);
            if (leafScore < best) {
                best = leafScore;
            }
        } else if (!candidateLeaf.equals(candidate.path())) {
            // Query has no dot (e.g. "subjectNo") while candidate is nested (e.g. "req.subjectNo")
            double leafScore = nameDistance(query, candidateLeaf) + 0.04;
            if (leafScore < best) {
                best = leafScore;
            }
        }

        if (candidate.source() == CandidateSource.NESTED_PROPERTY) {
            best += 0.04;
        }
        if (preferCollection && candidate.collectionLike()) {
            best -= 0.12;
        }
        return best;
    }

    /**
     * Returns {@code true} when {@code topCandidate} is a strong match for {@code query}
     * (or the only candidate), warranting {@code Priority.HIGH} placement.
     */
    public static boolean isHighConfidenceMatch(@NotNull String query,
                                                @NotNull ParameterCandidate topCandidate,
                                                @Nullable String failingLeaf,
                                                int totalCandidates) {
        if (totalCandidates <= 1) {
            return true;
        }
        double rawDist = nameDistance(query, topCandidate.path());
        if (failingLeaf != null && !failingLeaf.isEmpty()) {
            rawDist = Math.min(rawDist, nameDistance(failingLeaf, topCandidate.leafName()));
        } else if (!topCandidate.leafName().equals(topCandidate.path())) {
            rawDist = Math.min(rawDist, nameDistance(query, topCandidate.leafName()));
        }
        return rawDist <= 0.45;
    }

    /**
     * Computes a normalized dissimilarity score in roughly {@code [0.0, 1.0]} (lower is better).
     */
    public static double nameDistance(@NotNull String query, @NotNull String target) {
        if (query.isEmpty() || target.isEmpty()) {
            return 1.0;
        }
        if (query.equals(target)) {
            return 0.0;
        }
        String q = query.toLowerCase(Locale.ROOT);
        String t = target.toLowerCase(Locale.ROOT);
        if (q.equals(t)) {
            return 0.01;
        }
        String qFlat = stripSeparators(q);
        String tFlat = stripSeparators(t);
        if (!qFlat.isEmpty() && qFlat.equals(tFlat)) {
            // Exact match ignoring '_' / '-' (e.g. subject_no <-> subjectNo)
            return 0.03;
        }

        int maxLen = Math.max(q.length(), t.length());
        int dist = levenshtein(q, t);
        int flatDist = (!qFlat.isEmpty() && !tFlat.isEmpty())
            ? levenshtein(qFlat, tFlat)
            : dist;
        int effectiveMax = Math.max(1, Math.max(qFlat.length(), tFlat.length()));
        double normDist = Math.min((double) dist / maxLen, (double) flatDist / effectiveMax);

        double bonus = 0.0;
        if (t.contains(q) || q.contains(t) || (!qFlat.isEmpty() && !tFlat.isEmpty() && (tFlat.contains(qFlat) || qFlat.contains(tFlat)))) {
            bonus += 0.25;
        } else {
            int minFlatLen = Math.min(qFlat.length(), tFlat.length());
            if (minFlatLen >= 3 && (isSubsequence(qFlat, tFlat) || isSubsequence(tFlat, qFlat))) {
                bonus += 0.20;
            }
        }

        int prefixLen = commonPrefixLength(q, t);
        int suffixLen = commonSuffixLength(q, t);
        bonus += 0.15 * ((double) prefixLen / maxLen);
        bonus += 0.10 * ((double) suffixLen / maxLen);

        return Math.max(0.02, normDist - bonus);
    }

    static int levenshtein(@NotNull String a, @NotNull String b) {
        int m = a.length();
        int n = b.length();
        if (m == 0) {
            return n;
        }
        if (n == 0) {
            return m;
        }
        int[] prev = new int[n + 1];
        int[] curr = new int[n + 1];
        for (int j = 0; j <= n; j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= m; i++) {
            curr[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= n; j++) {
                int cost = (ca == b.charAt(j - 1)) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[n];
    }

    private static boolean isSubsequence(@NotNull String needle, @NotNull String haystack) {
        int ni = 0;
        int nLen = needle.length();
        int hLen = haystack.length();
        if (nLen > hLen) {
            return false;
        }
        for (int hi = 0; hi < hLen && ni < nLen; hi++) {
            if (needle.charAt(ni) == haystack.charAt(hi)) {
                ni++;
            }
        }
        return ni == nLen;
    }

    private static int commonPrefixLength(@NotNull String a, @NotNull String b) {
        int limit = Math.min(a.length(), b.length());
        int i = 0;
        while (i < limit && a.charAt(i) == b.charAt(i)) {
            i++;
        }
        return i;
    }

    private static int commonSuffixLength(@NotNull String a, @NotNull String b) {
        int la = a.length();
        int lb = b.length();
        int limit = Math.min(la, lb);
        int i = 0;
        while (i < limit && a.charAt(la - 1 - i) == b.charAt(lb - 1 - i)) {
            i++;
        }
        return i;
    }

    private static @NotNull String stripSeparators(@NotNull String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '_' && c != '-') {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
