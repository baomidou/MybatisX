package com.baomidou.plugin.idea.mybatisx.generate.typemapping;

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
 * 为 extensions/type-mapping/*.json 提供 JSON Schema 自动补全与校验。
 */
public class TypeMappingJsonSchemaProviderFactory implements JsonSchemaProviderFactory {

    @Override
    public @NotNull List<JsonSchemaFileProvider> getProviders(@NotNull Project project) {
        return Collections.singletonList(new JsonSchemaFileProvider() {
            @Override
            public boolean isAvailable(@NotNull VirtualFile file) {
                if (file.isDirectory() || !file.getName().toLowerCase(Locale.ROOT).endsWith(".json")) {
                    return false;
                }
                VirtualFile parent = file.getParent();
                return parent != null && "type-mapping".equals(parent.getName());
            }

            @Override
            public @NotNull String getName() {
                return "MyBatisX Type Mapping";
            }

            @Override
            public @Nullable VirtualFile getSchemaFile() {
                return JsonSchemaProviderFactory.getResourceFile(
                    TypeMappingJsonSchemaProviderFactory.class,
                    "/schemas/type-mapping.schema.json"
                );
            }

            @Override
            public @NotNull SchemaType getSchemaType() {
                return SchemaType.embeddedSchema;
            }
        });
    }
}
