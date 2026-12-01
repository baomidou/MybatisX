package com.baomidou.plugin.idea.mybatisx.dom.model;

import com.intellij.util.xml.Attribute;
import com.intellij.util.xml.DomElement;
import com.intellij.util.xml.GenericAttributeValue;
import com.intellij.util.xml.Required;
import org.jetbrains.annotations.NotNull;

/**
 * The interface Bind.
 *
 * @author yanglin
 */
public interface Bind extends DomElement {

    /**
     * Gets name.
     *
     * @return the name
     */
    @NotNull
    @Required
    @Attribute("name")
    GenericAttributeValue<String> getName();

    /**
     * Gets value.
     *
     * @return the value
     */
    @NotNull
    @Required
    @Attribute("value")
    GenericAttributeValue<String> getValue();

}
