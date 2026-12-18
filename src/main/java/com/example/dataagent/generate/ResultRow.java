package com.example.dataagent.generate;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 查询结果中的一行：列名到值的映射，保持列顺序。
 *
 * @param values 列名到值
 */
public record ResultRow(Map<String, Object> values) {

    public ResultRow {
        values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    /**
     * 取某列的值。
     *
     * @param column 列名
     * @return 值，不存在时为 null
     */
    public Object get(String column) {
        return values.get(column);
    }
}
