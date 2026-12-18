package com.example.dataagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import org.junit.jupiter.api.Test;

/**
 * 工具链预检：确认 H2 可执行、JSqlParser 可解析。
 *
 * <p>为什么先跑这个：门禁依赖 SQL AST 解析而不是正则，若解析器拉不下来，
 * 后面的设计全部作废。
 */
class ToolchainSmokeTest {

    @Test
    void h2ExecutesSql() throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:h2:mem:smoke", "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("create table t (id int, amount decimal(10,2))");
            statement.execute("insert into t values (1, 10.00), (2, 20.00)");
            try (ResultSet rs = statement.executeQuery("select sum(amount) from t")) {
                assertTrue(rs.next());
                assertEquals(30.00, rs.getDouble(1), 1e-9);
            }
        }
    }

    @Test
    void jsqlparserParsesSql() throws Exception {
        var statement = CCJSqlParserUtil.parse("select a from t where b = 1");
        assertTrue(statement.toString().toLowerCase().contains("select"));
    }
}
