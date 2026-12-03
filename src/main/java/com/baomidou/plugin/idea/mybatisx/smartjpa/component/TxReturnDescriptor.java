package com.baomidou.plugin.idea.mybatisx.smartjpa.component;

import com.intellij.psi.PsiClass;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 返回值描述符
 */
public class TxReturnDescriptor implements TypeDescriptor {

    private static final String JAVA_UTIL_OPTIONAL = "java.util.Optional";

    private boolean wrapperList = false;
    private boolean wrapperOptional = false;
    /**
     * 返回类型的导入全称
     * 例如方法:
     * public Collection<User> selectByTitle(String title);
     * simpleName 指的是:  java.util.Collection
     */
    private List<String> qualifiedName;
    /**
     * 未包装 List / Optional 时的基础简单类型名称
     */
    private String baseSimpleName;
    /**
     * 返回类型的简单名称;
     * 例如方法:
     * public Collection<User> selectByTitle(String title);
     * simpleName 指的是:   Collection<User>
     */
    private String simpleName;

    private TxReturnDescriptor() {
    }

    /**
     * Create collection by psi class tx return descriptor.
     *
     * @param psiClass the psi class
     * @return the tx return descriptor
     */
    public static TxReturnDescriptor createCollectionByPsiClass(PsiClass psiClass) {
        TxReturnDescriptor txReturnDescriptor = new TxReturnDescriptor();
        txReturnDescriptor.qualifiedName = Arrays.asList("java.util.List", psiClass.getQualifiedName());
        txReturnDescriptor.baseSimpleName = psiClass.getName();
        txReturnDescriptor.wrapperList = true;
        txReturnDescriptor.rebuildSimpleName();
        return txReturnDescriptor;
    }

    /**
     * Create by psi class tx return descriptor.
     *
     * @param psiClass the psi class
     * @return the tx return descriptor
     */
    public static TxReturnDescriptor createByPsiClass(PsiClass psiClass) {
        TxReturnDescriptor txReturnDescriptor = new TxReturnDescriptor();
        txReturnDescriptor.qualifiedName = Collections.singletonList(psiClass.getQualifiedName());
        txReturnDescriptor.baseSimpleName = psiClass.getName();
        txReturnDescriptor.wrapperList = false;
        txReturnDescriptor.rebuildSimpleName();
        return txReturnDescriptor;
    }

    /**
     * Create by origin tx return descriptor.
     *
     * @param qualifiedName the qualified name
     * @param simpleName    the simple name
     * @return the tx return descriptor
     */
    public static TxReturnDescriptor createByOrigin(String qualifiedName, String simpleName) {
        TxReturnDescriptor txReturnDescriptor = new TxReturnDescriptor();
        txReturnDescriptor.qualifiedName = StringUtils.isBlank(qualifiedName) ? Collections.emptyList() : Collections.singletonList(qualifiedName);
        txReturnDescriptor.baseSimpleName = simpleName;
        txReturnDescriptor.wrapperList = false;
        txReturnDescriptor.rebuildSimpleName();
        return txReturnDescriptor;
    }

    @Override
    public List<String> getImportList() {
        List<String> imports = new ArrayList<>();
        if (wrapperOptional) {
            imports.add(JAVA_UTIL_OPTIONAL);
        }
        if (qualifiedName != null) {
            for (String item : qualifiedName) {
                if (item != null && !imports.contains(item)) {
                    imports.add(item);
                }
            }
        }
        return imports;
    }

    @Override
    public String getContent(List<String> defaultDateList) {
        return simpleName;
    }

    @Override
    public void initResultType(String qualifiedName, String simpleName) {
        List<String> strings = new ArrayList<>();
        if (qualifiedName != null) {
            strings.add(qualifiedName);
        }
        if (this.qualifiedName != null) {
            for (String existing : this.qualifiedName) {
                if (existing != null && !strings.contains(existing)) {
                    strings.add(existing);
                }
            }
        }
        this.qualifiedName = strings;
        this.baseSimpleName = simpleName;
        rebuildSimpleName();
    }

    /**
     * Whether this descriptor represents a single-entity select return type eligible for Optional wrapping.
     */
    public boolean isSingleEntitySelect() {
        return !wrapperList && qualifiedName != null && !qualifiedName.isEmpty();
    }

    /**
     * Enable or disable {@code Optional<...>} wrapping for single-entity select return types.
     */
    public void setWrapperOptional(boolean wrapperOptional) {
        this.wrapperOptional = wrapperOptional && isSingleEntitySelect();
        rebuildSimpleName();
    }

    private void rebuildSimpleName() {
        if (wrapperList) {
            this.simpleName = "List<" + baseSimpleName + ">";
        } else if (wrapperOptional) {
            this.simpleName = "Optional<" + baseSimpleName + ">";
        } else {
            this.simpleName = baseSimpleName;
        }
    }

    public boolean isWrapperList() {
        return wrapperList;
    }

    public boolean isWrapperOptional() {
        return wrapperOptional;
    }

    public List<String> getQualifiedName() {
        return qualifiedName;
    }

    public String getSimpleName() {
        return simpleName;
    }
}
