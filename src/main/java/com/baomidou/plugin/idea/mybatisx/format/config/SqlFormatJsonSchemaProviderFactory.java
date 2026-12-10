package com.baomidou.plugin.idea.mybatisx.format.config;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.PluginLanguage;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.jetbrains.jsonSchema.extension.JsonSchemaFileProvider;
import com.jetbrains.jsonSchema.extension.JsonSchemaProviderFactory;
import com.jetbrains.jsonSchema.extension.SchemaType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Provides JSON Schema auto-completion, documentation, and validation for
 * {@code .sqlformat}, {@code .sqlformat.yml}, {@code .sqlformat.yaml}, and {@code .sqlformat.json}.
 */
public class SqlFormatJsonSchemaProviderFactory implements JsonSchemaProviderFactory {

    @Override
    public @NotNull List<JsonSchemaFileProvider> getProviders(@NotNull Project project) {
        return Collections.singletonList(new JsonSchemaFileProvider() {
            @Override
            public boolean isAvailable(@NotNull VirtualFile file) {
                if (file.isDirectory()) {
                    return false;
                }
                String name = file.getName().toLowerCase(Locale.ROOT);
                return ConfigLoader.DEFAULT_CONFIG_FILE_NAMES.contains(name);
            }

            @Override
            public @NotNull String getName() {
                return "MyBatisX SQL Formatter";
            }

            @Override
            public @Nullable VirtualFile getSchemaFile() {
                boolean isZh = MybatisXBundle.resolveEffectiveLanguage(MybatisXBundle.getConfiguredLanguage())
                    == PluginLanguage.CHINESE;
                String resourcePath = isZh
                    ? "/schemas/sqlformat.schema.zh_CN.json"
                    : "/schemas/sqlformat.schema.json";
                return JsonSchemaProviderFactory.getResourceFile(
                    SqlFormatJsonSchemaProviderFactory.class,
                    resourcePath
                );
            }

            @Override
            public @NotNull SchemaType getSchemaType() {
                return SchemaType.embeddedSchema;
            }
        });
    }
}
