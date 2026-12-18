package com.example.dataagent;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.example.dataagent.generate.LlmSqlGenerator;
import org.junit.jupiter.api.Test;

class LlmSqlGeneratorTest {

    @Test
    void stripsSqlCodeFence() {
        // 模型经常带 markdown 包裹，不剥掉直接执行会失败。
        String raw = "```sql\nselect 1\n```";
        assertEquals("select 1", LlmSqlGenerator.stripCodeFence(raw));
    }

    @Test
    void keepsPlainSql() {
        assertEquals("select 1 from t", LlmSqlGenerator.stripCodeFence("select 1 from t"));
    }

    @Test
    void collapsesMultilineSql() {
        assertEquals("select a from t", LlmSqlGenerator.stripCodeFence("select a\nfrom t"));
    }

    @Test
    void handlesNull() {
        assertEquals("", LlmSqlGenerator.stripCodeFence(null));
    }
}
