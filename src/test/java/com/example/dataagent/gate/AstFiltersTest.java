package com.example.dataagent.gate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.sf.jsqlparser.JSQLParserException;
import org.junit.jupiter.api.Test;

class AstFiltersTest {

    private static final String FILTER = "is_test_account = 0";

    private boolean has(String sql) throws JSQLParserException {
        return AstFilters.contains(AstFilters.parse(sql), FILTER);
    }

    @Test
    void plainFilterIsFound() throws Exception {
        assertTrue(has("select 1 from search_event where is_test_account = 0"));
    }

    @Test
    void tableAliasDoesNotMatter() throws Exception {
        // 同一条件写成别名形式必须同判。
        assertTrue(has("select 1 from search_event t where t.is_test_account = 0"));
    }

    @Test
    void caseDoesNotMatter() throws Exception {
        assertTrue(has("select 1 from search_event where IS_TEST_ACCOUNT = 0"));
    }

    @Test
    void extraParenthesesDoNotMatter() throws Exception {
        assertTrue(has("select 1 from search_event where ((is_test_account = 0)) and category = '餐饮'"));
    }

    @Test
    void filterInCommentDoesNotCount() throws Exception {
        // 这是最关键的一条：注释不是过滤。
        assertFalse(has("select 1 from search_event -- where is_test_account = 0"));
    }

    @Test
    void filterInBlockCommentDoesNotCount() throws Exception {
        assertFalse(has("select 1 from search_event /* where is_test_account = 0 */"));
    }

    @Test
    void filterInSubqueryCounts() throws Exception {
        assertTrue(has("select * from (select * from search_event where is_test_account = 0) s"));
    }

    @Test
    void filterInCteCounts() throws Exception {
        assertTrue(has("with base as (select * from search_event where is_test_account = 0) select * from base"));
    }

    @Test
    void differentValueDoesNotCount() throws Exception {
        assertFalse(has("select 1 from search_event where is_test_account = 1"));
    }

    @Test
    void differentColumnDoesNotCount() throws Exception {
        assertFalse(has("select 1 from search_event where is_invalid_traffic = 0"));
    }

    @Test
    void missingFilterIsDetected() throws Exception {
        assertFalse(has("select 1 from search_event where category = '餐饮'"));
    }
}
