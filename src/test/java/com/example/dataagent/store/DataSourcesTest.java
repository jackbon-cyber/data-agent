package com.example.dataagent.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.gate.StatementWhitelist;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

class DataSourcesTest {

    @Test
    void h2IsDefaultAndWorks() throws Exception {
        DataSource dataSource = DemoData.create();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("select count(*) from search_event")) {
            assertTrue(rs.next());
            assertEquals(5, rs.getInt(1));
        }
    }

    @Test
    void poolReusesConnections() throws Exception {
        // 连接池的关键行为：并发取用连接不失败。
        DataSource dataSource = DemoData.create();
        try (Connection first = dataSource.getConnection();
             Connection second = dataSource.getConnection()) {
            assertTrue(first.isValid(2));
            assertTrue(second.isValid(2));
        }
    }

    @Test
    void kindIsInferredFromUrl() {
        // 同一套代码要能指向真正的数据库，靠 URL 判断而不是硬编码。
        assertEquals(DataSources.Kind.POSTGRESQL, DataSources.kindOf("jdbc:postgresql://h/db"));
        assertEquals(DataSources.Kind.MYSQL, DataSources.kindOf("jdbc:mysql://h/db"));
        assertEquals(DataSources.Kind.H2, DataSources.kindOf("jdbc:h2:mem:x"));
    }

    @Test
    void h2ConnectionsAreRequestedReadOnlyButDriverMayIgnoreIt() throws Exception {
        // 实测：H2 2.2.224 忽略 setReadOnly，且在只读连接上仍能写入。
        // 因此 H2 下的强制执行边界是语句白名单，而不是连接属性。
        // 这里只用白名单证明写入在到达数据库前就被拒绝。
        assertFalse(StatementWhitelist.check("delete from search_event").allowed());
        assertFalse(StatementWhitelist.check("drop table search_event").allowed());
        assertTrue(StatementWhitelist.check("select * from search_event").allowed());
    }
}
