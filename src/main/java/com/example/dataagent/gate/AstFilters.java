package com.example.dataagent.gate;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.operators.conditional.AndExpression;
import net.sf.jsqlparser.expression.operators.relational.ComparisonOperator;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.schema.Column;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.select.ParenthesedSelect;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.statement.select.SetOperationList;
import net.sf.jsqlparser.statement.select.WithItem;

/**
 * 从 SQL 语法树里收集谓词，判断某个过滤条件是否真实存在。
 *
 * <p>为什么不用字符串匹配：注释、别名、大小写、括号都会让子串判断出错。
 * 太死会误杀正确查询，太松会漏掉真正的过滤缺失。AST 天然不含注释，
 * 也天然处理别名与大小写。
 */
public final class AstFilters {

    private AstFilters() {
    }

    /**
     * 解析 SQL。
     *
     * @param sql SQL 文本
     * @return 语句
     * @throws net.sf.jsqlparser.JSQLParserException 无法解析时
     */
    public static Statement parse(String sql) throws net.sf.jsqlparser.JSQLParserException {
        return CCJSqlParserUtil.parse(sql);
    }

    /**
     * 收集语句中所有比较谓词（含 JOIN ON、HAVING、子查询、CTE）。
     *
     * @param statement 已解析的语句
     * @return 归一化后的谓词，形如 {@code is_test_account=0}
     */
    public static List<String> collect(Statement statement) {
        List<String> predicates = new ArrayList<>();
        if (statement instanceof Select select) {
            collectFromSelect(select, predicates);
        }
        return predicates;
    }

    /**
     * 判断某个过滤条件是否出现在语句中。
     *
     * <p>不看字面写法，只看语法树里是否存在同一列与同一常量的比较，
     * 因此别名、大小写、括号都不影响结论，而注释里的过滤不算数。
     *
     * @param statement 已解析的语句
     * @param requiredFilter 口径要求的过滤，形如 {@code is_test_account = 0}
     * @return 是否存在
     */
    public static boolean contains(Statement statement, String requiredFilter) {
        String normalized = normalize(requiredFilter);
        int equals = normalized.indexOf('=');
        if (equals < 0) {
            // 不是等值比较时退化为整体包含判断，仍基于 AST 文本
            return collect(statement).stream().anyMatch(p -> p.contains(normalized));
        }
        String column = normalized.substring(0, equals);
        String value = normalized.substring(equals + 1);
        for (String predicate : collect(statement)) {
            int predicateEquals = predicate.lastIndexOf('=');
            if (predicateEquals < 0 || !predicate.substring(predicateEquals + 1).equals(value)) {
                continue;
            }
            String predicateColumn = predicate.substring(0, predicateEquals);
            if (predicateColumn.equals(column) || predicateColumn.endsWith("." + column)) {
                return true;
            }
        }
        return false;
    }

    private static void collectFromSelect(Select select, List<String> predicates) {
        if (select.getWithItemsList() != null) {
            for (WithItem withItem : select.getWithItemsList()) {
                if (withItem.getSelect() != null) {
                    collectFromSelect(withItem.getSelect(), predicates);
                }
            }
        }
        // 4.9 起 Select 本身就是 body，直接按具体类型分派。
        if (select instanceof PlainSelect plainSelect) {
            collectFromPlainSelect(plainSelect, predicates);
        } else if (select instanceof SetOperationList setOperationList) {
            for (Select inner : setOperationList.getSelects()) {
                collectFromSelect(inner, predicates);
            }
        } else if (select instanceof ParenthesedSelect parenthesedSelect) {
            collectFromSelect(parenthesedSelect.getSelect(), predicates);
        }
    }

    private static void collectFromPlainSelect(PlainSelect plainSelect, List<String> predicates) {
        collectExpression(plainSelect.getWhere(), predicates);
        collectExpression(plainSelect.getHaving(), predicates);
        if (plainSelect.getJoins() != null) {
            plainSelect.getJoins().forEach(join -> {
                if (join.getOnExpressions() != null) {
                    join.getOnExpressions().forEach(expression -> collectExpression(expression, predicates));
                }
                if (join.getRightItem() instanceof ParenthesedSelect subSelect) {
                    collectFromSelect(subSelect.getSelect(), predicates);
                }
            });
        }
        if (plainSelect.getFromItem() instanceof ParenthesedSelect fromSubSelect) {
            collectFromSelect(fromSubSelect.getSelect(), predicates);
        }
    }

    /** 展开 AND 与括号树，收集每个比较谓词。 */
    private static void collectExpression(Expression expression, List<String> predicates) {
        if (expression == null) {
            return;
        }
        if (expression instanceof AndExpression and) {
            collectExpression(and.getLeftExpression(), predicates);
            collectExpression(and.getRightExpression(), predicates);
            return;
        }
        if (expression instanceof net.sf.jsqlparser.expression.Parenthesis parenthesis) {
            // 多一层括号不该改变判断。
            collectExpression(parenthesis.getExpression(), predicates);
            return;
        }
        if (expression instanceof ComparisonOperator comparison
                && comparison.getLeftExpression() instanceof Column column) {
            predicates.add(normalize(column.getColumnName()
                    + comparison.getStringExpression()
                    + comparison.getRightExpression()));
        }
    }

    /**
     * 归一化：去空白、去表别名、转小写、统一比较符。
     *
     * @param predicate 原始谓词
     * @return 归一化结果
     */
    static String normalize(String predicate) {
        String text = predicate.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
        text = text.replace("<>", "!=");
        int equals = text.indexOf('=');
        if (equals > 0) {
            String left = text.substring(0, equals);
            int dot = left.lastIndexOf('.');
            if (dot >= 0) {
                left = left.substring(dot + 1);
            }
            text = left + text.substring(equals);
        }
        return text;
    }
}
