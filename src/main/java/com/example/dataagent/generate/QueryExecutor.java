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
    private final QueryLimits limits;

    public QueryExecutor(DataSource dataSource) {
        this(dataSource, QueryLimits.fromEnvironment());
    }

    /**
     * @param dataSource 数据源
     * @param limits 超时与行数上限
     */
    public QueryExecutor(DataSource dataSource, QueryLimits limits) {
        this.dataSource = dataSource;
        this.limits = limits;
    }

    /** 当前使用的上限。 */
    public QueryLimits limits() {
        return limits;
    }

    /**
     * 数据源当前是否可用。
     *
     * <p>为什么放在这里而不是让探针直接摸 DataSource：
     * 数据源是执行器的内部依赖，探针不应该绕过它去拿连接；
     * 由持有者回答「我能不能干活」也更贴近真实语义。
     *
     * @return 能取到连接时为 true
     */
    public boolean canConnect() {
        try (Connection connection = dataSource.getConnection()) {
            return connection.isValid(1);
        } catch (SQLException e) {
            return false;
        }
    }

    /**
     * 执行一条查询。
     *
     * <p>为什么多读一行：只有读到上限之外的下一行，才能确定结果是「恰好满页」
     * 还是「被截断」。恰好满页不该误报截断。
     *
     * @param sql 待执行 SQL
     * @return 结果；失败时 {@link QueryResult#error()} 非空
     */
    public QueryResult execute(String sql) {
        long start = System.currentTimeMillis();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            // 硬边界：慢了就中止，多了就不读。
            statement.setQueryTimeout(limits.queryTimeoutSeconds());
            statement.setMaxRows(limits.maxRows() + 1);
            try (ResultSet resultSet = statement.executeQuery(sql)) {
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
                boolean truncated = rows.size() > limits.maxRows();
                if (truncated) {
                    rows = rows.subList(0, limits.maxRows());
                }
                return new QueryResult(columns, rows, System.currentTimeMillis() - start, null, truncated);
            }
        } catch (SQLException e) {
            return new QueryResult(List.of(), List.of(), System.currentTimeMillis() - start, e.getMessage());
        }
    }
}
