package com.example.dataagent.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class ConclusionComparatorTest {

    private final ConclusionComparator comparator = new ConclusionComparator();

    private ReviewOpinion opinion(String independent) {
        return new ReviewOpinion(Verdict.PASSED, independent, List.of("结果可复算"), "可进入报告");
    }

    @Test
    void matchingNumbersPass() {
        ReviewOpinion result = comparator.compare(opinion("查询返回 3 行数据"), "查询返回 3 行数据");
        assertEquals(Verdict.PASSED, result.verdict());
    }

    @Test
    void exaggeratedNumberIsPartial() {
        // 数据对但结论夸大，既不是通过也不是失败。
        ReviewOpinion result = comparator.compare(opinion("查询返回 3 行数据"), "点击率暴跌 90%");
        assertEquals(Verdict.PARTIAL, result.verdict());
    }

    @Test
    void failedReviewStaysFailed() {
        ReviewOpinion failed = new ReviewOpinion(Verdict.FAILED, null, List.of("不可复算"), "重试");
        assertEquals(Verdict.FAILED, comparator.compare(failed, "随便写").verdict());
    }

    @Test
    void missingDraftIsPartial() {
        assertEquals(Verdict.PARTIAL, comparator.compare(opinion("查询返回 3 行"), null).verdict());
    }
}
