package com.baomidou.plugin.idea.mybatisx.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * The type String utils.
 */
public class StringUtils {
    /**
     * Upper case first char string.
     *
     * @param str the str
     * @return the string
     */
    public static String upperCaseFirstChar(String str) {
        if (str == null) {
            return null;
        } else {
            return str.isEmpty() ? str : str.substring(0, 1).toUpperCase() + str.substring(1);
        }
    }


    /**
     * Lower case first char string.
     *
     * @param str the str
     * @return the string
     */
    public static String lowerCaseFirstChar(String str) {
        if (str == null) {
            return null;
        } else {
            return str.isEmpty() ? str : str.substring(0, 1).toLowerCase() + str.substring(1);
        }
    }


    /**
     * convert string from slash style to camel style, such as my_course will convert to MyCourse
     *
     * @param str the str
     * @return string
     */
    public static String dbStringToCamelStyle(String str) {
        if (str != null) {
            str = str.toLowerCase();
            StringBuilder sb = new StringBuilder();
            sb.append(String.valueOf(str.charAt(0)).toUpperCase());
            for (int i = 1; i < str.length(); i++) {
                char c = str.charAt(i);
                if (c != '_') {
                    sb.append(c);
                } else {
                    if (i + 1 < str.length()) {
                        sb.append(String.valueOf(str.charAt(i + 1)).toUpperCase());
                        i++;
                    }
                }
            }
            return sb.toString();
        }
        return null;
    }

    /**
     * Is empty boolean.
     *
     * @param str the str
     * @return the boolean
     */
    public static boolean isEmpty(Object str) {
        return str == null || "".equals(str);
    }

    /**
     * commons-lang3.StringUtils#isEmpty(CharSequence) 的本地等价实现。
     */
    public static boolean isEmpty(final CharSequence cs) {
        final int strLen = cs == null ? 0 : cs.length();
        return strLen == 0;
    }

    /**
     * commons-lang3.StringUtils#isBlank(CharSequence) 的本地等价实现。
     */
    public static boolean isBlank(final CharSequence cs) {
        final int strLen;
        if (cs == null || (strLen = cs.length()) == 0) {
            return true;
        }
        for (int i = 0; i < strLen; i++) {
            if (!Character.isWhitespace(cs.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * commons-lang3.StringUtils#isNotEmpty(CharSequence) 的本地等价实现。
     */
    public static boolean isNotEmpty(final CharSequence cs) {
        return !isEmpty(cs);
    }

    /**
     * commons-lang3.StringUtils#isNotBlank(CharSequence) 的本地等价实现。
     */
    public static boolean isNotBlank(final CharSequence cs) {
        return !isBlank(cs);
    }

    /**
     * commons-lang3.StringUtils#isNoneBlank(CharSequence...) 的本地等价实现。
     */
    public static boolean isNoneBlank(final CharSequence... css) {
        if (ArrayUtils.isEmpty(css)) {
            return false;
        }
        for (final CharSequence cs : css) {
            if (isBlank(cs)) {
                return false;
            }
        }
        return true;
    }

    /**
     * commons-lang3.StringUtils#split(String, char) 的本地等价实现。
     */
    public static String[] split(final String str, final char separatorChar) {
        return split(str, String.valueOf(separatorChar));
    }

    /**
     * commons-lang3.StringUtils#split(String, String) 的本地等价实现，按字符集合拆分。
     */
    public static String[] split(final String str, final String separatorChars) {
        return split(str, separatorChars, null, -1);
    }

    /**
     * commons-lang3.StringUtils#split(String, String, String, int) 的本地等价实现。
     */
    public static String[] split(final String str, final String separatorChars, final String remove, final int size) {
        if (str == null) {
            return null;
        }
        final int len = str.length();
        if (len == 0) {
            return ArrayUtils.EMPTY_STRING_ARRAY;
        }
        final List<String> list = new ArrayList<>();
        int i = 0;
        int start = 0;
        while (i < len) {
            if (separatorChars != null && separatorChars.indexOf(str.charAt(i)) >= 0) {
                if (i - start > 0) {
                    list.add(str.substring(start, i));
                } else if (remove != null && i == len - 1) {
                    list.add("");
                }
                start = i + 1;
            }
            i++;
            if (size > 0 && list.size() >= size - 1 && i < len) {
                list.add(str.substring(start));
                return list.toArray(ArrayUtils.EMPTY_STRING_ARRAY);
            }
        }
        if (start < len) {
            list.add(str.substring(start, len));
        }
        return list.toArray(ArrayUtils.EMPTY_STRING_ARRAY);
    }

    /**
     * commons-lang3.StringUtils#split(String, char, String, int) 的本地等价实现，统一委托到 String 重载。
     */
    public static String[] split(final String str, final char separatorChar, final String remove, final int size) {
        return split(str, String.valueOf(separatorChar), remove, size);
    }

    /**
     * commons-lang3.StringUtils#substringAfterLast(String, String) 的本地等价实现。
     */
    public static String substringAfterLast(final String str, final String separator) {
        if (isEmpty(str)) {
            return str;
        }
        if (isEmpty(separator)) {
            return "";
        }
        final int pos = str.lastIndexOf(separator);
        if (pos == -1 || pos == (str.length() - separator.length())) {
            return "";
        }
        return str.substring(pos + separator.length());
    }

    /**
     * commons-lang3.StringUtils#substringBeforeLast(String, String) 的本地等价实现。
     */
    public static String substringBeforeLast(final String str, final String separator) {
        if (isEmpty(str) || isEmpty(separator)) {
            return str;
        }
        final int pos = str.lastIndexOf(separator);
        if (pos == -1) {
            return str;
        }
        return str.substring(0, pos);
    }

    /**
     * 驼峰转下划线
     *
     * @param camelStr
     * @return
     */
    public static String camelToSlash(String camelStr) {
        String[] strings = splitByCharacterType(camelStr, true);
        return Arrays.stream(strings).map(StringUtils::lowerCaseFirstChar).collect(Collectors.joining("_"));
    }

    private static String[] splitByCharacterType(String str, boolean camelCase) {
        if (str == null) {
            return null;
        } else if (str.isEmpty()) {
            return ArrayUtils.EMPTY_STRING_ARRAY;
        } else {
            char[] c = str.toCharArray();
            List<String> list = new ArrayList<>();
            int tokenStart = 0;
            int currentType = Character.getType(c[tokenStart]);

            for (int pos = tokenStart + 1; pos < c.length; ++pos) {
                int type = Character.getType(c[pos]);
                if (type != currentType) {
                    if (camelCase && type == 2 && currentType == 1) {
                        int newTokenStart = pos - 1;
                        if (newTokenStart != tokenStart) {
                            list.add(new String(c, tokenStart, newTokenStart - tokenStart));
                            tokenStart = newTokenStart;
                        }
                    } else {
                        list.add(new String(c, tokenStart, pos - tokenStart));
                        tokenStart = pos;
                    }

                    currentType = type;
                }
            }

            list.add(new String(c, tokenStart, c.length - tokenStart));
            return list.toArray(ArrayUtils.EMPTY_STRING_ARRAY);
        }
    }

    /**
     * commons-lang3.StringUtils#splitByCharacterTypeCamelCase(String) 的本地等价实现。
     */
    public static String[] splitByCharacterTypeCamelCase(String str) {
        return splitByCharacterType(str, true);
    }

    public static String firstToLowerCase(String shortClassName) {
        if (shortClassName != null) {
            String lowerCase = shortClassName.substring(0, 1).toLowerCase();
            if (shortClassName.length() > 1) {
                lowerCase = lowerCase + shortClassName.substring(1);
            }
            return lowerCase;
        }
        return null;
    }
}
