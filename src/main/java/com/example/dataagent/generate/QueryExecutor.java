package com.example.dataagent.generate;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;

/**
 * 在给定的数据源上只读执行 SQL。
 *
 * <p>为什么失败要变成结果而不是抛异常：失败本身是门禁必须判断的状态，
 * 吞成异常会让上层只看到「崩了」，看不到「哪条 SQL 为什么崩」。
 */
public class QueryExecutor {

    private final DataSource dataSource;

    public QueryExecutor(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * 执行一条查询。
     *
     * @param sql 待执行 SQL
     * @return 结果；失败时 {@link QueryResult#error()} 非空
     */
    public QueryResult execute(String sql) {
        long start = System.currentTimeMillis();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            ResultSetMetaData meta = resultSet.getMetaData();
            List<String> columns = new ArrayList<>();
            for (int i = 1; i <= meta.getColumnCount(); i++) {
                columns.add(meta.getColumnLabel(i));
            }
            List<ResultRow> rows = new ArrayList<>();
            while (resultSet.next()) {
                Map<String, Object> values = new LinkedHashMap<>();
                for (String column : columns) {
                    values.put(column, resultSet.getObject(column));
                }
                rows.add(new ResultRow(values));
            }
            return new QueryResult(columns, rows, System.currentTimeMillis() - start, null);
        } catch (SQLException e) {
            return new QueryResult(List.of(), List.of(), System.currentTimeMillis() - start, e.getMessage());
        }
    }
}
