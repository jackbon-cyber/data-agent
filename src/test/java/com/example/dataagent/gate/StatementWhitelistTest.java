package com.example.dataagent.gate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 语句白名单：只允许单条 SELECT。
 *
 * <p>为什么不用正则：注释、大小写、CTE、多语句都会让字符串匹配失效，
 * 而这里挡的是「写库」这种不可逆操作，宁可严格。
 */
class StatementWhitelistTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "select 1",
            "select click_uv from search_event where is_test_account = 0",
            "with t as (select 1 as x) select x from t",
            "select * from a union select * from b"
    })
    void allowsReadOnlyQueries(String sql) {
        assertTrue(StatementWhitelist.check(sql).allowed(), sql);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "update search_event set click_uv = 0",
            "delete from search_event",
            "insert into search_event (id) values (1)",
            "drop table search_event",
            "create table t (x int)",
            "truncate table search_event",
            "merge into t using s on t.id = s.id when matched then delete",
            "select 1; drop table search_event",
            "selec from where",
            ""
    })
    void rejectsEverythingElse(String sql) {
        StatementWhitelist.WhitelistResult result = StatementWhitelist.check(sql);
        assertFalse(result.allowed(), sql);
        assertFalse(result.reason() == null || result.reason().isBlank(), "拒绝必须给出原因：" + sql);
    }

    @Test
    void reasonNamesTheActualStatementType() {
        StatementWhitelist.WhitelistResult result = StatementWhitelist.check("delete from search_event");
        assertTrue(result.reason().contains("DELETE"), result.reason());
    }
}
