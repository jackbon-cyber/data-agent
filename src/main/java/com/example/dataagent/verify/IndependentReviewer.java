package com.example.dataagent.verify;

import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.generate.QueryResult;
import java.util.ArrayList;
import java.util.List;

/**
 * 盲审的确定性实现：独立重跑 SQL 并比对结果。
 *
 * <p>为什么要重跑而不是只看给定的结果：给定的结果可能来自错误的代码路径，
 * 独立执行才能证明「这条 SQL 确实产出这组数字」。
 */
public class IndependentReviewer implements BlindReviewer {

    private final QueryExecutor executor;

    public IndependentReviewer(QueryExecutor executor) {
        this.executor = executor;
    }

    @Override
    public ReviewOpinion review(BlindReviewInput input) {
        if (input.sql() == null || input.sql().isBlank()) {
            return new ReviewOpinion(Verdict.FAILED, null, List.of("没有可审的 SQL"), "重新生成");
        }
        QueryResult rerun = executor.execute(input.sql());
        if (rerun.failed()) {
            return new ReviewOpinion(Verdict.FAILED, null,
                    List.of("复核执行失败：" + rerun.error()), "修正 SQL 后重试");
        }

        List<String> reasons = new ArrayList<>();
        if (!sameData(rerun, input.result())) {
            reasons.add("复核结果与给定结果不一致");
            return new ReviewOpinion(Verdict.FAILED, null, reasons, "检查结果是否来自这条 SQL");
        }
        if (rerun.isEmpty()) {
            reasons.add("结果为空，无法支持任何结论");
            return new ReviewOpinion(Verdict.FAILED, null, reasons, "补充数据或调整口径");
        }

        String conclusion = "查询返回 " + rerun.rowCount() + " 行数据，可复算。";
        // 口径名取自复核自己的输入（口径文档），不是从草稿抄来的。
        String metricName = input.metric() == null ? null : input.metric().name();
        return new ReviewOpinion(Verdict.PASSED, conclusion, List.of("结果可复算"), "可进入报告",
                com.example.dataagent.generate.GeneratorAgent.conclude(metricName, rerun));
    }

    /** 比较列名与每行的值。 */
    private boolean sameData(QueryResult left, QueryResult right) {
        if (right == null) {
            return false;
        }
        if (!left.columns().equals(right.columns()) || left.rowCount() != right.rowCount()) {
            return false;
        }
        for (int i = 0; i < left.rowCount(); i++) {
            if (!left.rows().get(i).values().equals(right.rows().get(i).values())) {
                return false;
            }
        }
        return true;
    }
}
