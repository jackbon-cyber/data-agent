package com.example.dataagent.generate;

import java.util.List;

/**
 * 一次执行的结果集。
 *
 * @param columns 列名
 * @param rows 数据行
 * @param elapsedMillis 耗时
 * @param error 执行失败时的错误信息，成功时为 null
 */
public record QueryResult(
        List<String> columns,
        List<ResultRow> rows,
        long elapsedMillis,
        String error) {

    public QueryResult {
        columns = List.copyOf(columns == null ? List.of() : columns);
        rows = List.copyOf(rows == null ? List.of() : rows);
    }

    /** 成功且无数据行。 */
    public boolean isEmpty() {
        return !failed() && rows.isEmpty();
    }

    /** 执行是否失败。 */
    public boolean failed() {
        return error != null;
    }

    public int rowCount() {
        return rows.size();
    }
}
