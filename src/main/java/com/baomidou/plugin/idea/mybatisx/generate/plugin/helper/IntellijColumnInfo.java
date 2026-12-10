package com.baomidou.plugin.idea.mybatisx.generate.plugin.helper;


import lombok.Getter;
import lombok.Setter;

@Setter
@Getter
public class IntellijColumnInfo {
    private String name;
    /**
     * 数据库原始类型名，例如 int unsigned、number(10,0)。
     */
    private String typeName;
    private int dataType;
    private boolean generatedColumn;
    private boolean autoIncrement;
    private int size;
    private int decimalDigits;
    private String remarks;
    private String columnDefaultValue;
    private Boolean nullable;
    private short keySeq;

    public IntellijColumnInfo() {
    }

    /**
     * Create a shallow copy of this column metadata (all fields are primitives or immutable Strings/Booleans).
     */
    public IntellijColumnInfo copy() {
        IntellijColumnInfo copy = new IntellijColumnInfo();
        copy.name = this.name;
        copy.typeName = this.typeName;
        copy.dataType = this.dataType;
        copy.generatedColumn = this.generatedColumn;
        copy.autoIncrement = this.autoIncrement;
        copy.size = this.size;
        copy.decimalDigits = this.decimalDigits;
        copy.remarks = this.remarks;
        copy.columnDefaultValue = this.columnDefaultValue;
        copy.nullable = this.nullable;
        copy.keySeq = this.keySeq;
        return copy;
    }

}
