package com.example.dataagent.gate;

import net.sf.jsqlparser.JSQLParserException;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.Statements;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;

/**
 * 语句白名单：只允许单条 SELECT。
 *
 * <p>为什么基于语法树：正则会被注释、大小写、CTE 绕过，而这里挡的是写库这类
 * 不可逆操作，必须严格。为什么拒绝多语句：一条合法查询后面跟一条 DROP，
 * 只看第一句就会放行。
 */
public final class StatementWhitelist {

    /** 只有 SELECT 能进入执行。 */
    public static final String MESSAGE_ONLY_SELECT = "只允许 SELECT 查询";

    private StatementWhitelist() {
    }

    /**
     * 一条语句的检查结果。
     *
     * @param allowed 是否允许执行
     * @param reason 不允许时的原因
     * @param statement 解析出的语句，允许时非空
     */
    public record WhitelistResult(boolean allowed, String reason, Statement statement) {

        static WhitelistResult allow(Statement statement) {
            return new WhitelistResult(true, null, statement);
        }

        static WhitelistResult deny(String reason) {
            return new WhitelistResult(false, reason, null);
        }
    }

    /**
     * 检查 SQL 是否可以执行。
     *
     * @param sql 待执行 SQL
     * @return 检查结果
     */
    public static WhitelistResult check(String sql) {
        if (sql == null || sql.isBlank()) {
            return WhitelistResult.deny("SQL 为空");
        }
        Statement statement;
        try {
            // 先按多语句解析：能解析出多条就说明是拼接语句。
            Statements statements = CCJSqlParserUtil.parseStatements(sql);
            var list = statements.getStatements();
            if (list.size() > 1) {
                return WhitelistResult.deny("只允许单条语句，实际有 " + list.size() + " 条");
            }
            statement = list.isEmpty() ? null : list.get(0);
        } catch (JSQLParserException e) {
            return WhitelistResult.deny("SQL 无法解析：" + rootMessage(e));
        }
        if (statement == null) {
            return WhitelistResult.deny("SQL 为空");
        }
        if (!(statement instanceof Select)) {
            return WhitelistResult.deny(
                    MESSAGE_ONLY_SELECT + "，实际是 " + typeNameOf(statement));
        }
        return WhitelistResult.allow(statement);
    }

    /** 语句类型名，统一大写，便于人读与断言。 */
    private static String typeNameOf(Statement statement) {
        return statement.getClass().getSimpleName().toUpperCase(java.util.Locale.ROOT);
    }

    private static String rootMessage(Exception e) {
        Throwable cause = e.getCause() == null ? e : e.getCause();
        return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
    }
}
