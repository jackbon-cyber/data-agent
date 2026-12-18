package com.example.dataagent.demo;

import com.example.dataagent.store.DataSources;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;

/**
 * 示例数据：制造业与搜索两个场景。
 *
 * <p>DDL 使用各数据库都支持的写法（{@code create table if not exists}、
 * 通用类型），因此同一份脚本可在 H2、PostgreSQL、MySQL 上执行。
 *
 * <p>数据本身是手写的小样本，用于演示与测试，不代表真实业务量级。
 */
public final class DemoData {

    private DemoData() {
    }

    /**
     * 在默认（H2 内存）数据源上建表并装载数据。
     *
     * @return 数据源
     */
    public static DataSource create() {
        DataSource dataSource = DataSources.fromEnvironment();
        return load(dataSource);
    }

    /**
     * 在给定数据源上建表并装载数据。
     *
     * @param dataSource 数据源
     * @return 同一个数据源
     */
    public static DataSource load(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            for (String ddl : DDL) {
                statement.execute(ddl);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("初始化示例数据失败", e);
        }
        return dataSource;
    }

    private static final String[] DDL = {
        "create table if not exists production_line (line_id int primary key, line_name varchar(64), workshop varchar(64))",
        "create table if not exists line_output (id int primary key, line_id int, output_date varchar(10), good_qty int, defect_qty int)",
        "create table if not exists line_downtime (id int primary key, line_id int, downtime_minutes int, reason varchar(64))",
        "create table if not exists search_event (id int primary key, category varchar(64), exposure_uv int, click_uv int, is_test_account int, is_invalid_traffic int)",
        "delete from production_line",
        "delete from line_output",
        "delete from line_downtime",
        "delete from search_event",
        "insert into production_line values (1, '一号线', '机加工'), (2, '二号线', '装配')",
        "insert into line_output values (1, 1, '2026-12-01', 1000, 40), (2, 1, '2026-12-02', 980, 60), (3, 2, '2026-12-01', 800, 20)",
        "insert into line_downtime values (1, 1, 120, '换型'), (2, 2, 30, '待料')",
        "insert into search_event values "
                + "(1, '餐饮', 1000, 120, 0, 0), "
                + "(2, '餐饮', 900, 100, 0, 0), "
                + "(3, '餐饮', 500, 400, 1, 0), "
                + "(4, '快餐', 800, 90, 0, 0), "
                + "(5, '快餐', 600, 70, 0, 1)"
    };
}
