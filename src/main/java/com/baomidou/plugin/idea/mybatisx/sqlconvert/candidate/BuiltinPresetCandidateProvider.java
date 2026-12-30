package com.baomidou.plugin.idea.mybatisx.sqlconvert.candidate;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.candidate.VariableCandidate.CandidateSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import org.jetbrains.annotations.NotNull;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Generates type-aware built-in preset candidates (booleans, common dates/datetimes, pagination limits/offsets).
 */
public final class BuiltinPresetCandidateProvider {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATETIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private BuiltinPresetCandidateProvider() {
    }

    public static @NotNull List<VariableCandidate> provide(@NotNull SqlVariableSpec spec,
                                                           @NotNull SqlVariableType effectiveType) {
        return provide(spec, effectiveType, Clock.systemDefaultZone());
    }

    public static @NotNull List<VariableCandidate> provide(@NotNull SqlVariableSpec spec,
                                                           @NotNull SqlVariableType effectiveType,
                                                           @NotNull Clock clock) {
        if (spec.getPaginationRole() == SqlVariableSpec.PaginationRole.LIMIT
            && effectiveType != SqlVariableType.COLLECTION
            && effectiveType != SqlVariableType.BOOLEAN) {
            return List.of(
                VariableCandidate.of("20", CandidateSource.PRESET),
                VariableCandidate.of("50", CandidateSource.PRESET),
                VariableCandidate.of("100", CandidateSource.PRESET),
                VariableCandidate.of("200", CandidateSource.PRESET),
                VariableCandidate.of("500", CandidateSource.PRESET)
            );
        }
        if (spec.getPaginationRole() == SqlVariableSpec.PaginationRole.OFFSET
            && effectiveType != SqlVariableType.COLLECTION
            && effectiveType != SqlVariableType.BOOLEAN) {
            return List.of(
                VariableCandidate.of("0", CandidateSource.PRESET),
                VariableCandidate.of("20", CandidateSource.PRESET),
                VariableCandidate.of("100", CandidateSource.PRESET)
            );
        }
        return switch (effectiveType) {
            case BOOLEAN -> List.of(
                VariableCandidate.of("true", CandidateSource.PRESET),
                VariableCandidate.of("false", CandidateSource.PRESET)
            );
            case DATE -> {
                LocalDate today = LocalDate.now(clock);
                String todayVal = today.format(DATE_FMT);
                String yesterdayVal = today.minusDays(1).format(DATE_FMT);
                String last7Val = today.minusDays(7).format(DATE_FMT);
                String monthStartVal = today.withDayOfMonth(1).format(DATE_FMT);
                yield List.of(
                    VariableCandidate.of(todayVal, msg("sqlConvert.preset.today", "今天"), CandidateSource.PRESET, todayVal),
                    VariableCandidate.of(yesterdayVal, msg("sqlConvert.preset.yesterday", "昨天"), CandidateSource.PRESET, yesterdayVal),
                    VariableCandidate.of(last7Val, msg("sqlConvert.preset.last7Days", "近7天"), CandidateSource.PRESET, last7Val),
                    VariableCandidate.of(monthStartVal, msg("sqlConvert.preset.monthStart", "本月1日"), CandidateSource.PRESET, monthStartVal)
                );
            }
            case DATETIME -> {
                LocalDateTime now = LocalDateTime.now(clock).withNano(0);
                LocalDate today = now.toLocalDate();
                String nowVal = now.format(DATETIME_FMT);
                String todayStartVal = today.atStartOfDay().format(DATETIME_FMT);
                String last7Val = today.minusDays(7).atStartOfDay().format(DATETIME_FMT);
                String monthStartVal = today.withDayOfMonth(1).atStartOfDay().format(DATETIME_FMT);
                yield List.of(
                    VariableCandidate.of(nowVal, msg("sqlConvert.preset.now", "此刻"), CandidateSource.PRESET, nowVal),
                    VariableCandidate.of(todayStartVal, msg("sqlConvert.preset.todayStart", "今日零点"), CandidateSource.PRESET, todayStartVal),
                    VariableCandidate.of(last7Val, msg("sqlConvert.preset.last7Days", "近7天"), CandidateSource.PRESET, last7Val),
                    VariableCandidate.of(monthStartVal, msg("sqlConvert.preset.monthStart", "本月1日"), CandidateSource.PRESET, monthStartVal)
                );
            }
            default -> List.of();
        };
    }

    private static @NotNull String msg(@NotNull String key, @NotNull String fallback) {
        try {
            return MybatisXBundle.message(key);
        } catch (Throwable ignored) {
            return fallback;
        }
    }
}
