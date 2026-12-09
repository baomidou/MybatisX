package com.baomidou.plugin.idea.mybatisx.format.cli;

import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterFacade;
import com.baomidou.plugin.idea.mybatisx.format.config.ConfigLoader;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.StylePreset;
import com.baomidou.plugin.idea.mybatisx.format.engine.FormatResult;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Command-line batch runner invoked directly or via Gradle {@code JavaExec} tasks
 * ({@code formatSql}, {@code checkSqlFormat}) to format, check, or verify idempotency
 * across SQL and MyBatis Mapper XML files.
 */
public final class SqlFormatterCli {
    public enum Mode {
        FORMAT,
        CHECK,
        IDEMPOTENCY
    }

    public static final class ExecutionReport {
        private int scannedFiles;
        private int changedFiles;
        private int skippedFiles;
        private int degradedFiles;
        private final List<String> checkFailures = new ArrayList<>();
        private final List<String> idempotencyFailures = new ArrayList<>();
        private final List<String> warnings = new ArrayList<>();

        public int getScannedFiles() {
            return scannedFiles;
        }

        public int getChangedFiles() {
            return changedFiles;
        }

        public int getSkippedFiles() {
            return skippedFiles;
        }

        public int getDegradedFiles() {
            return degradedFiles;
        }

        public List<String> getCheckFailures() {
            return checkFailures;
        }

        public List<String> getIdempotencyFailures() {
            return idempotencyFailures;
        }

        public List<String> getWarnings() {
            return warnings;
        }

        public boolean isSuccess(Mode mode) {
            if (!idempotencyFailures.isEmpty()) {
                return false;
            }
            return mode != Mode.CHECK || checkFailures.isEmpty();
        }

        private void mergeFrom(ExecutionReport other) {
            this.scannedFiles += other.scannedFiles;
            this.changedFiles += other.changedFiles;
            this.skippedFiles += other.skippedFiles;
            this.degradedFiles += other.degradedFiles;
            this.checkFailures.addAll(other.checkFailures);
            this.idempotencyFailures.addAll(other.idempotencyFailures);
            this.warnings.addAll(other.warnings);
        }
    }

    public static void main(String[] args) {
        int exitCode = execute(args, System.out, System.err);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    public static int execute(String[] args, PrintStream out, PrintStream err) {
        try {
            CliOptions opts = parseArgs(args);
            if (opts.help) {
                printHelp(out);
                return 0;
            }
            List<String> configWarnings = new ArrayList<>();
            ExecutionReport report = new ExecutionReport();
            String resolvedDialectLabel = "ansi";
            String resolvedPresetLabel = "standard";

            if (opts.configPath != null) {
                SqlFormatterConfig config = loadExplicitConfig(opts, configWarnings);
                applyCliOverrides(config, opts);
                SqlFormatterFacade facade = new SqlFormatterFacade(config);
                resolvedDialectLabel = facade.getConfig().getDialect();
                resolvedPresetLabel = facade.getConfig().getPreset().name().toLowerCase(Locale.ROOT);
                report = runBatch(opts, opts.targets, facade);
            } else if (opts.targets.size() <= 1) {
                Path target = opts.targets.isEmpty() ? null : opts.targets.get(0);
                SqlFormatterConfig config = discoverConfigForTarget(target, opts.strict, configWarnings);
                applyCliOverrides(config, opts);
                SqlFormatterFacade facade = new SqlFormatterFacade(config);
                resolvedDialectLabel = facade.getConfig().getDialect();
                resolvedPresetLabel = facade.getConfig().getPreset().name().toLowerCase(Locale.ROOT);
                report = runBatch(opts, opts.targets, facade);
            } else {
                for (Path target : opts.targets) {
                    SqlFormatterConfig config = discoverConfigForTarget(target, opts.strict, configWarnings);
                    applyCliOverrides(config, opts);
                    SqlFormatterFacade facade = new SqlFormatterFacade(config);
                    resolvedDialectLabel = facade.getConfig().getDialect();
                    resolvedPresetLabel = facade.getConfig().getPreset().name().toLowerCase(Locale.ROOT);
                    ExecutionReport partial = runBatch(opts, List.of(target), facade);
                    report.mergeFrom(partial);
                }
            }
            report.warnings.addAll(0, configWarnings);

            for (String w : report.warnings) {
                err.println("[WARN] " + w);
            }
            out.printf(
                Locale.ROOT,
                "[sql-formatter] mode=%s dialect=%s preset=%s scanned=%d changed=%d skipped=%d degraded=%d%n",
                opts.mode.name().toLowerCase(Locale.ROOT),
                resolvedDialectLabel,
                resolvedPresetLabel,
                report.scannedFiles,
                report.changedFiles,
                report.skippedFiles,
                report.degradedFiles
            );

            if (!report.checkFailures.isEmpty()) {
                for (String path : report.checkFailures) {
                    err.println("[CHECK FAILED] Unformatted file: " + path);
                }
            }
            if (!report.idempotencyFailures.isEmpty()) {
                for (String path : report.idempotencyFailures) {
                    err.println("[IDEMPOTENCY FAILED] Second pass changed output: " + path);
                }
            }
            return report.isSuccess(opts.mode) ? 0 : 1;
        } catch (Exception ex) {
            err.println("[ERROR] " + ex.getMessage());
            return 2;
        }
    }

    private static SqlFormatterConfig loadExplicitConfig(CliOptions opts, List<String> configWarnings) throws IOException {
        if (opts.strict) {
            return ConfigLoader.load(opts.configPath, true);
        }
        ConfigLoader.LoadResult loaded = ConfigLoader.loadWithWarnings(opts.configPath);
        for (String w : loaded.getWarnings()) {
            configWarnings.add(opts.configPath + ": " + w);
        }
        return loaded.getConfig();
    }

    private static SqlFormatterConfig discoverConfigForTarget(Path rawTarget, boolean strict, List<String> configWarnings) throws IOException {
        Path cwd = Paths.get("").toAbsolutePath().normalize();
        Path normalizedTarget = rawTarget == null ? null : rawTarget.toAbsolutePath().normalize();
        List<Path> discovered = ConfigLoader.discoverProjectConfigFiles(cwd, normalizedTarget);
        if (normalizedTarget != null && !normalizedTarget.startsWith(cwd)) {
            Path targetDir = Files.isDirectory(normalizedTarget) ? normalizedTarget : normalizedTarget.getParent();
            discovered.addAll(ConfigLoader.discoverProjectConfigFiles(targetDir, null));
        }
        SqlFormatterConfig config = SqlFormatterConfig.defaults();
        for (Path cfgFile : discovered) {
            if (cfgFile != null && Files.isRegularFile(cfgFile)) {
                if (strict) {
                    SqlFormatterConfig overlay = ConfigLoader.load(cfgFile, true);
                    config = SqlFormatterConfig.merge(config, overlay);
                } else {
                    ConfigLoader.LoadResult overlay = ConfigLoader.loadWithWarnings(cfgFile);
                    config = SqlFormatterConfig.merge(config, overlay.getConfig());
                    for (String w : overlay.getWarnings()) {
                        String entry = cfgFile + ": " + w;
                        if (!configWarnings.contains(entry)) {
                            configWarnings.add(entry);
                        }
                    }
                }
            }
        }
        config.resolve();
        return config;
    }

    private static void applyCliOverrides(SqlFormatterConfig config, CliOptions opts) {
        if (opts.dialect != null && !opts.dialect.isBlank()) {
            config.setDialect(opts.dialect);
        }
        if (opts.preset != null && !opts.preset.isBlank()) {
            config.getStyle().setPreset(StylePreset.fromString(opts.preset, StylePreset.STANDARD));
        }
    }

    private static void printHelp(PrintStream out) {
        out.println("""
            Usage: SqlFormatterCli [options]
            Options:
              --mode <format|check|idempotency>   Execution mode (default: format)
              --target <path[,path...]>           Target file(s) or directory(ies)
              --config <path>                     Explicit .sqlformat / YAML / JSON config file
              --dialect <id>                      Override SQL dialect
              --preset <standard|aligned|compact> Override style preset
              --include <glob[,glob...]>         Include file patterns
              --exclude <glob[,glob...]>         Exclude file patterns
              --strict                            Fail on unknown keys in config files
              -h, --help                          Show this help message
            Config auto-discovery order: .sqlformat, .sqlformat.yml, .sqlformat.yaml, .sqlformat.json""");
    }

    public static ExecutionReport runBatch(CliOptions opts, SqlFormatterFacade facade) throws IOException {
        return runBatch(opts, opts.targets, facade);
    }

    public static ExecutionReport runBatch(CliOptions opts, List<Path> targetList, SqlFormatterFacade facade) throws IOException {
        ExecutionReport report = new ExecutionReport();
        List<Path> files = collectFiles(opts, targetList);

        for (Path file : files) {
            report.scannedFiles++;
            String original = Files.readString(file, StandardCharsets.UTF_8);
            String fileName = file.getFileName().toString();
            FormatResult once = facade.formatContent(original, fileName);

            if (once.isSkipped()) {
                report.skippedFiles++;
                continue;
            }
            if (once.isDegraded()) {
                report.degradedFiles++;
            }
            for (String w : once.getWarnings()) {
                report.warnings.add(file + ": " + w);
            }

            FormatResult twice = facade.formatContent(once.getFormattedText(), fileName);
            if (!Objects.equals(once.getFormattedText(), twice.getFormattedText())) {
                report.idempotencyFailures.add(file.toString());
            }

            boolean changed = !Objects.equals(original, once.getFormattedText());
            if (changed) {
                report.changedFiles++;
                if (opts.mode == Mode.FORMAT) {
                    Files.writeString(file, once.getFormattedText(), StandardCharsets.UTF_8);
                } else if (opts.mode == Mode.CHECK) {
                    report.checkFailures.add(file.toString());
                }
            }
        }
        return report;
    }

    private static List<Path> collectFiles(CliOptions opts, List<Path> targetList) throws IOException {
        List<PathMatcher> includes = toMatchers(opts.includes);
        List<PathMatcher> excludes = toMatchers(opts.excludes);
        Set<Path> collected = new LinkedHashSet<>();

        for (Path target : targetList) {
            if (!Files.exists(target)) {
                continue;
            }
            if (Files.isRegularFile(target)) {
                if (matchesGlobs(target, target.getParent() != null ? target.getParent() : Paths.get("."), includes, excludes)) {
                    collected.add(target.normalize());
                }
                continue;
            }
            Files.walkFileTree(target, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (matchesGlobs(file, target, includes, excludes)) {
                        collected.add(file.normalize());
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        }
        return new ArrayList<>(collected);
    }

    private static boolean matchesGlobs(Path file, Path root, List<PathMatcher> includes, List<PathMatcher> excludes) {
        Path rel;
        try {
            rel = root.toAbsolutePath().normalize().relativize(file.toAbsolutePath().normalize());
        } catch (IllegalArgumentException e) {
            rel = file.getFileName();
        }
        String normalizedPath = rel.toString().replace('\\', '/');
        Path unixPath = Paths.get(normalizedPath);
        for (PathMatcher ex : excludes) {
            if (ex.matches(unixPath) || ex.matches(file.getFileName())) {
                return false;
            }
        }
        for (PathMatcher inc : includes) {
            if (inc.matches(unixPath) || inc.matches(file.getFileName())) {
                return true;
            }
        }
        return false;
    }

    private static List<PathMatcher> toMatchers(List<String> globs) {
        List<PathMatcher> matchers = new ArrayList<>(globs.size());
        for (String glob : globs) {
            matchers.add(FileSystems.getDefault().getPathMatcher("glob:" + glob));
        }
        return matchers;
    }

    public static final class CliOptions {
        public Mode mode = Mode.FORMAT;
        public Path configPath;
        public String dialect;
        public String preset;
        public boolean strict;
        public boolean help;
        public List<Path> targets = new ArrayList<>();
        public List<String> includes = new ArrayList<>(List.of(
            "*.sql", "*.xml", "*.java", "*.kt",
            "**/*.sql", "**/*.xml", "**/*.java", "**/*.kt"
        ));
        public List<String> excludes = new ArrayList<>(List.of("**/build/**", "**/.gradle/**", "**/.git/**", "**/.idea/**"));
    }

    public static CliOptions parseArgs(String[] args) {
        CliOptions opts = new CliOptions();
        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                if (arg == null || arg.isBlank()) {
                    continue;
                }
                String key;
                String value = null;
                int eq = arg.indexOf('=');
                if (eq > 0 && arg.startsWith("--")) {
                    key = arg.substring(0, eq);
                    value = arg.substring(eq + 1);
                } else {
                    key = arg;
                    if (arg.startsWith("--") && i + 1 < args.length && !args[i + 1].startsWith("--")) {
                        value = args[++i];
                    }
                }
                switch (key) {
                    case "--mode" -> {
                        if (value != null && !value.isBlank()) {
                            opts.mode = Mode.valueOf(value.trim().toUpperCase(Locale.ROOT));
                        }
                    }
                    case "--config" -> {
                        if (value != null && !value.isBlank()) {
                            opts.configPath = Paths.get(value.trim());
                        }
                    }
                    case "--dialect" -> opts.dialect = value;
                    case "--preset" -> opts.preset = value;
                    case "--strict" -> opts.strict = true;
                    case "-h", "--help" -> opts.help = true;
                    case "--target" -> {
                        if (value != null && !value.isBlank()) {
                            for (String part : value.split(",")) {
                                if (!part.isBlank()) {
                                    opts.targets.add(Paths.get(part.trim()));
                                }
                            }
                        }
                    }
                    case "--include" -> {
                        if (value != null && !value.isBlank()) {
                            opts.includes.clear();
                            for (String part : value.split(",")) {
                                if (!part.isBlank()) {
                                    opts.includes.add(part.trim());
                                }
                            }
                        }
                    }
                    case "--exclude" -> {
                        if (value != null && !value.isBlank()) {
                            opts.excludes.clear();
                            for (String part : value.split(",")) {
                                if (!part.isBlank()) {
                                    opts.excludes.add(part.trim());
                                }
                            }
                        }
                    }
                    default -> {
                        if (!arg.startsWith("--")) {
                            opts.targets.add(Paths.get(arg));
                        }
                    }
                }
            }
        }
        if (opts.targets.isEmpty()) {
            opts.targets.add(Paths.get("sample/mybatis3-demo/src/main/resources/mapper"));
        }
        return opts;
    }
}
