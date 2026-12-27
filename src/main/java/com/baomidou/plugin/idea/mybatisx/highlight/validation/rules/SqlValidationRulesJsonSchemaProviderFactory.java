package com.baomidou.plugin.idea.mybatisx.highlight.validation.rules;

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
 * Provides bilingual JSON Schema completion, documentation, and validation for
 * {@code mybatisx-sql-validation-rules.json}.
 */
public class SqlValidationRulesJsonSchemaProviderFactory implements JsonSchemaProviderFactory {

    @Override
    public @NotNull List<JsonSchemaFileProvider> getProviders(@NotNull Project project) {
        return Collections.singletonList(new JsonSchemaFileProvider() {
            @Override
            public boolean isAvailable(@NotNull VirtualFile file) {
                if (file.isDirectory()) {
                    return false;
                }
                return SqlValidationRulesFileStore.FILE_NAME.equals(file.getName().toLowerCase(Locale.ROOT));
            }

            @Override
            public @NotNull String getName() {
                return "MyBatisX SQL Validation Rules";
            }

            @Override
            public @Nullable VirtualFile getSchemaFile() {
                boolean isZh = MybatisXBundle.resolveEffectiveLanguage(MybatisXBundle.getConfiguredLanguage())
                    == PluginLanguage.CHINESE;
                String resourcePath = isZh
                    ? "/schemas/sql-validation-rules.schema.zh_CN.json"
                    : "/schemas/sql-validation-rules.schema.json";
                return JsonSchemaProviderFactory.getResourceFile(
                    SqlValidationRulesJsonSchemaProviderFactory.class,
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
