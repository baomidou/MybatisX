package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat.CompatColumn;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat.CompatDialect;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat.CompatFormatter;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat.CompatOut;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat.CompatRow;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat.CompatRowList;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat.CompatTable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.ThrowableComputable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.script.Bindings;
import javax.script.ScriptContext;
import javax.script.ScriptEngine;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Executes custom {@code .groovy} and {@code .js} extractor scripts using DataGrip-compatible
 * bindings ({@code COLUMNS}, {@code ALL_COLUMNS}, {@code ROWS}, {@code OUT}, {@code FORMATTER},
 * {@code TRANSPOSED}, {@code TABLE}, {@code DIALECT}, {@code NEWLINE}, {@code PROJECT}).
 */
public final class ScriptExtractorRunner {

    private static final String GROOVY_BINDING_CLASS = "groovy.lang.Binding";
    private static final String GROOVY_SHELL_CLASS = "groovy.lang.GroovyShell";

    private static final String JS_POLYFILL = """
        function eachWithIdx(iterable, callback) {
          var i = 0;
          if (iterable && typeof iterable.iterator === 'function') {
            var it = iterable.iterator();
            while (it.hasNext()) { callback(it.next(), i++); }
          } else if (Array.isArray(iterable)) {
            for (i = 0; i < iterable.length; i++) { callback(iterable[i], i); }
          }
        }
        """;

    private ScriptExtractorRunner() {
    }

    public static @NotNull String runGroovyScript(@NotNull Path scriptPath,
                                                  @NotNull ResultSelectionData rawData,
                                                  @Nullable String manualGroovyPath) throws Exception {
        return runGroovyScript(scriptPath, rawData, manualGroovyPath, null, null);
    }

    public static @NotNull String runGroovyScript(@NotNull Path scriptPath,
                                                  @NotNull ResultSelectionData rawData,
                                                  @Nullable String manualGroovyPath,
                                                  @Nullable Project project) throws Exception {
        return runGroovyScript(scriptPath, rawData, manualGroovyPath, project, null);
    }

    public static @NotNull String runGroovyScript(@NotNull Path scriptPath,
                                                  @NotNull ResultSelectionData rawData,
                                                  @Nullable String manualGroovyPath,
                                                  @Nullable Project project,
                                                  @Nullable String updateKeyToken) throws Exception {
        String scriptText = readScript(scriptPath);
        GroovyRuntimeLocator.GroovyRuntimeInfo runtime = GroovyRuntimeLocator.resolveGroovy(manualGroovyPath);
        String fileName = scriptPath.getFileName() != null ? scriptPath.getFileName().toString() : "extractor.groovy";
        return runGroovyScriptText(scriptText, fileName, rawData, runtime, project, updateKeyToken);
    }

    public static @NotNull String runGroovyScriptText(@NotNull String scriptText,
                                                      @NotNull String fileName,
                                                      @NotNull ResultSelectionData rawData,
                                                      @Nullable String manualGroovyPath,
                                                      @Nullable Project project,
                                                      @Nullable String updateKeyToken) throws Exception {
        GroovyRuntimeLocator.GroovyRuntimeInfo runtime = GroovyRuntimeLocator.resolveGroovy(manualGroovyPath);
        return runGroovyScriptText(scriptText, fileName, rawData, runtime, project, updateKeyToken);
    }

    static @NotNull String runGroovyScriptText(@NotNull String scriptText,
                                               @NotNull String fileName,
                                               @NotNull ResultSelectionData rawData,
                                               @NotNull GroovyRuntimeLocator.GroovyRuntimeInfo runtime,
                                               @Nullable Project project) throws Exception {
        return runGroovyScriptText(scriptText, fileName, rawData, runtime, project, null);
    }

    static @NotNull String runGroovyScriptText(@NotNull String scriptText,
                                               @NotNull String fileName,
                                               @NotNull ResultSelectionData rawData,
                                               @NotNull GroovyRuntimeLocator.GroovyRuntimeInfo runtime,
                                               @Nullable Project project,
                                               @Nullable String updateKeyToken) throws Exception {
        if (!runtime.available() || runtime.classLoader() == null) {
            throw new IllegalStateException(
                runtime.detail() != null ? runtime.detail() : "Groovy runtime is not configured or detected."
            );
        }

        Map<String, Object> vars = buildDataGripBindings(rawData.filtered(), project, updateKeyToken);
        CompatOut out = (CompatOut) vars.get("OUT");

        ClassLoader runtimeCl = runtime.classLoader();
        ClassLoader scriptParentCl = GroovyRuntimeLocator.createScriptParentClassLoader(runtime);
        Class<?> bindingClass = Class.forName(GROOVY_BINDING_CLASS, true, runtimeCl);
        Class<?> shellClass = Class.forName(GROOVY_SHELL_CLASS, true, runtimeCl);

        Object binding = bindingClass.getDeclaredConstructor().newInstance();
        Method setVariable = bindingClass.getMethod("setVariable", String.class, Object.class);
        for (Map.Entry<String, Object> entry : vars.entrySet()) {
            setVariable.invoke(binding, entry.getKey(), entry.getValue());
        }

        Method evaluate = shellClass.getMethod("evaluate", String.class, String.class);

        ClassLoader prevTccl = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(scriptParentCl);
        try {
            Object shell = instantiateGroovyShell(shellClass, bindingClass, scriptParentCl, binding);
            Object returnValue = evaluateWithReadAction(project, () -> evaluate.invoke(shell, scriptText, fileName));
            if (out.length() > 0) {
                return out.toString();
            }
            return returnValue != null ? String.valueOf(returnValue) : "";
        } catch (InvocationTargetException ex) {
            Throwable cause = ex.getTargetException() != null ? ex.getTargetException() : ex;
            throw enhanceScriptException(cause, scriptText);
        } finally {
            Thread.currentThread().setContextClassLoader(prevTccl);
        }
    }

    public static @NotNull String runJsScript(@NotNull Path scriptPath,
                                              @NotNull ResultSelectionData rawData) throws Exception {
        return runJsScript(scriptPath, rawData, null);
    }

    public static @NotNull String runJsScript(@NotNull Path scriptPath,
                                              @NotNull ResultSelectionData rawData,
                                              @Nullable Project project) throws Exception {
        return runJsScriptText(readScript(scriptPath), rawData, project);
    }

    public static @NotNull String runJsScriptText(@NotNull String scriptText,
                                                  @NotNull ResultSelectionData rawData,
                                                  @Nullable Project project) throws Exception {
        ScriptEngine engine = GroovyRuntimeLocator.createJavaScriptEngine();
        if (engine == null) {
            throw new IllegalStateException("No JavaScript ScriptEngine available in current IDE runtime.");
        }

        Map<String, Object> vars = buildDataGripBindings(rawData.filtered(), project, null);
        CompatOut out = (CompatOut) vars.get("OUT");

        Bindings bindings = engine.getBindings(ScriptContext.ENGINE_SCOPE);
        bindings.putAll(vars);

        Object returnValue = evaluateWithReadAction(project, () -> engine.eval(JS_POLYFILL + "\n" + scriptText));
        if (out.length() > 0) {
            return out.toString();
        }
        return returnValue != null ? String.valueOf(returnValue) : "";
    }

    public static @NotNull Map<String, Object> buildDataGripBindings(@NotNull ResultSelectionData data) {
        return buildDataGripBindings(data, null, null);
    }

    public static @NotNull Map<String, Object> buildDataGripBindings(@NotNull ResultSelectionData data,
                                                                     @Nullable Project project) {
        return buildDataGripBindings(data, project, null);
    }

    public static @NotNull Map<String, Object> buildDataGripBindings(@NotNull ResultSelectionData data,
                                                                     @Nullable Project project,
                                                                     @Nullable String updateKeyToken) {
        CompatTable schemaNode = (data.getSchemaName() != null && !data.getSchemaName().isBlank())
            ? new CompatTable(data.getSchemaName().trim(), null)
            : null;
        CompatTable tableNode = (data.getTableName() != null && !data.getTableName().isBlank())
            ? new CompatTable(data.getTableName().trim(), schemaNode)
            : null;

        List<ResultColumnMeta> colMetas = data.getColumns();
        List<CompatColumn> columns = new ArrayList<>(colMetas.size());
        Map<String, Integer> colIndexByName = new LinkedHashMap<>();
        for (int i = 0; i < colMetas.size(); i++) {
            ResultColumnMeta meta = colMetas.get(i);
            CompatTable colTable = (meta.tableName() != null && !meta.tableName().isBlank())
                ? new CompatTable(meta.tableName().trim(), schemaNode)
                : tableNode;
            columns.add(new CompatColumn(meta, i, colTable));
            colIndexByName.putIfAbsent(meta.name(), i);
        }

        int rowCount = data.getRowCount();
        CompatRowList rows = new CompatRowList();
        for (int r = 0; r < rowCount; r++) {
            List<Object> rowVals = new ArrayList<>(colMetas.size());
            boolean[] maskRow = new boolean[colMetas.size()];
            for (int c = 0; c < colMetas.size(); c++) {
                boolean selected = data.isCellSelected(r, c);
                maskRow[c] = selected;
                rowVals.add(selected ? data.getValueAt(r, c) : null);
            }
            rows.add(new CompatRow(r + 1, r == 0, r == rowCount - 1, rowVals, colIndexByName, maskRow));
        }

        CompatOut out = new CompatOut();
        CompatFormatter formatter = new CompatFormatter();
        CompatDialect dialect = new CompatDialect(data.getDialectId());

        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("COLUMNS", columns);
        vars.put("ALL_COLUMNS", columns);
        vars.put("ROWS", rows);
        vars.put("OUT", out);
        vars.put("FORMATTER", formatter);
        vars.put("TRANSPOSED", data.isTransposed());
        vars.put("TABLE", tableNode);
        vars.put("DIALECT", dialect);
        vars.put("NEWLINE", "\n");
        vars.put("PROJECT", project);
        vars.put("CLIPBOARD", null);
        // Optional MybatisX extensions (safely guarded via binding.hasVariable(...) in bundled scripts)
        vars.put("TABLE_KEYS", data.getTableKeys());
        vars.put("UPDATE_KEY_TOKEN", TableKeyInfo.isAutoToken(updateKeyToken) ? TableKeyInfo.TOKEN_AUTO : updateKeyToken.trim());
        return vars;
    }

    private static @NotNull Object instantiateGroovyShell(@NotNull Class<?> shellClass,
                                                          @NotNull Class<?> bindingClass,
                                                          @NotNull ClassLoader parentLoader,
                                                          @NotNull Object binding) throws Exception {
        try {
            return shellClass
                .getDeclaredConstructor(ClassLoader.class, bindingClass)
                .newInstance(parentLoader, binding);
        } catch (NoSuchMethodException ignored) {
            return shellClass.getDeclaredConstructor(bindingClass).newInstance(binding);
        }
    }

    private static @Nullable Object evaluateWithReadAction(@Nullable Project project,
                                                           @NotNull ThrowableComputable<Object, Exception> action) throws Exception {
        if (project != null && ApplicationManager.getApplication() != null) {
            return ReadAction.compute(action);
        }
        return action.compute();
    }

    private static @NotNull Exception enhanceScriptException(@NotNull Throwable cause, @NotNull String scriptText) {
        String msg = cause.getMessage();
        if (!DataGripExtractorPaths.isDatabasePluginAvailable()
            && scriptText.contains("com.intellij.database.")
            && msg != null
            && (msg.contains("No such property: com") || msg.contains("com.intellij.database"))) {
            return new IllegalStateException(
                "This script references com.intellij.database.* APIs which require IntelliJ IDEA Ultimate / DataGrip Database Tools plugin. Original error: " + msg,
                cause
            );
        }
        if (cause instanceof Exception e) {
            return e;
        }
        return new RuntimeException(msg != null ? msg : cause.toString(), cause);
    }

    private static @NotNull String readScript(@NotNull Path path) throws IOException {
        return Files.readString(path, StandardCharsets.UTF_8);
    }
}
