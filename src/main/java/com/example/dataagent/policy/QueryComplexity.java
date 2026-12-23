package com.example.dataagent.policy;

import java.util.ArrayList;
import java.util.List;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.select.ParenthesedSelect;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.statement.select.SetOperationList;
import net.sf.jsqlparser.statement.select.WithItem;

/**
 * 基于语法树的查询复杂度度量，用于资源上限策略。
 *
 * <p>为什么在解析后而非执行后限制：执行后再截断会返回看起来正常的部分数据，
 * 比直接拒绝更危险。
 */
final class QueryComplexity {

    /** 单条查询允许的最大表/子查询引用数。 */
    static final int MAX_TABLE_REFERENCES = 8;

    private QueryComplexity() {
    }

    /** 统计语法树中的表/子查询引用数。 */
    static int countTableReferences(Statement statement) {
        int[] count = new int[1];
        if (statement instanceof Select select) {
            collect(select, count);
        }
        return count[0];
    }

    private static void collect(Select select, int[] count) {
        if (select.getWithItemsList() != null) {
            for (WithItem withItem : select.getWithItemsList()) {
                if (withItem.getSelect() != null) {
                    collect(withItem.getSelect(), count);
                }
            }
        }
        if (select instanceof PlainSelect plainSelect) {
            count[0]++;
            if (plainSelect.getFromItem() instanceof ParenthesedSelect fromSubSelect) {
                collect(fromSubSelect.getSelect(), count);
            }
            if (plainSelect.getJoins() != null) {
                plainSelect.getJoins().forEach(join -> {
                    count[0]++;
                    if (join.getRightItem() instanceof ParenthesedSelect subSelect) {
                        collect(subSelect.getSelect(), count);
                    }
                });
            }
        } else if (select instanceof SetOperationList setOperationList) {
            for (Select inner : setOperationList.getSelects()) {
                collect(inner, count);
            }
        } else if (select instanceof ParenthesedSelect parenthesedSelect) {
            collect(parenthesedSelect.getSelect(), count);
        }
    }

    /** 超过上限时返回人可读原因，否则返回空列表。 */
    static List<String> check(Statement statement, int maxReferences) {
        List<String> reasons = new ArrayList<>();
        int actual = countTableReferences(statement);
        if (actual > maxReferences) {
            reasons.add("查询复杂度超过资源上限：表/子查询引用 " + actual
                    + " 个，上限 " + maxReferences + " 个");
        }
        return reasons;
    }
}
