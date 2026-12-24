package com.example.dataagent.verify;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 比较草稿结论与复核者的独立结论，得出最终判定。
 *
 * <p>为什么单独一步：复核者不看见草稿，才能保证它的结论是独立的；
 * 比较放在它交卷之后做，隔离与判定两件事才都成立。
 *
 * <p>为什么按字段比较：从文本里抽数字做包含匹配，
 * 会把「同样的数字、不同的口径」判成一致。
 */
public class ConclusionComparator {

    /** 数值比较的默认容差。浮点求和顺序不同会产生末位差异。 */
    public static final BigDecimal DEFAULT_TOLERANCE = new BigDecimal("0.0001");

    /**
     * 比较两份结构化结论。
     *
     * @param draft 草稿结论
     * @param independent 复核者的独立结论
     * @return 最终判定
     */
    public ReviewOpinion compare(StructuredConclusion draft, StructuredConclusion independent) {
        return compare(draft, independent, DEFAULT_TOLERANCE);
    }

    /**
     * 带容差的比较。
     *
     * @param draft 草稿结论
     * @param independent 独立结论
     * @param tolerance 数值容差
     * @return 最终判定
     */
    public ReviewOpinion compare(StructuredConclusion draft, StructuredConclusion independent, BigDecimal tolerance) {
        if (draft == null || independent == null) {
            return new ReviewOpinion(Verdict.PARTIAL, null,
                    List.of("缺少可比对的结论"), "补充结论后重审");
        }
        List<String> reasons = new ArrayList<>();

        if (!java.util.Objects.equals(draft.metricName(), independent.metricName())) {
            reasons.add("口径不一致：草稿为 " + draft.metricName() + "，复核为 " + independent.metricName());
        }
        if (draft.assertion() != independent.assertion()) {
            reasons.add("断言类型不一致：草稿为 " + draft.assertion() + "，复核为 " + independent.assertion());
        }
        for (Map.Entry<String, String> dimension : independent.dimensions().entrySet()) {
            String draftValue = draft.dimensions().get(dimension.getKey());
            if (!java.util.Objects.equals(draftValue, dimension.getValue())) {
                reasons.add("维度不一致 " + dimension.getKey() + "：草稿为 " + draftValue
                        + "，复核为 " + dimension.getValue());
            }
        }
        for (Map.Entry<String, BigDecimal> value : independent.values().entrySet()) {
            BigDecimal draftValue = draft.values().get(value.getKey());
            if (draftValue == null) {
                reasons.add("草稿缺少数值：" + value.getKey());
                continue;
            }
            BigDecimal difference = draftValue.subtract(value.getValue()).abs();
            if (difference.compareTo(tolerance) > 0) {
                reasons.add("数值不一致 " + value.getKey() + "：草稿为 " + draftValue
                        + "，复核为 " + value.getValue());
            }
        }
        // 反向也要查：草稿多出来的数值意味着草稿说了复核没证实的东西。
        for (String key : draft.values().keySet()) {
            if (!independent.values().containsKey(key)) {
                reasons.add("复核没有核对草稿中的数值：" + key);
            }
        }

        if (reasons.isEmpty()) {
            return new ReviewOpinion(Verdict.PASSED, independent.displayText(),
                    List.of("结论与数据一致"), "可进入报告");
        }
        return new ReviewOpinion(Verdict.PARTIAL, independent.displayText(), reasons, "按复核结论修正报告");
    }

    /**
     * 比较盲审意见与草稿文本。
     *
     * <p>保留此签名只为兼容旧调用。文本比对无法判断口径，
     * 新代码必须使用结构化比较。
     *
     * @param opinion 盲审意见
     * @param draftConclusion 草稿文本
     * @return 最终判定
     * @deprecated 使用 {@link #compare(StructuredConclusion, StructuredConclusion)}
     */
    @Deprecated
    public ReviewOpinion compare(ReviewOpinion opinion, String draftConclusion) {
        if (opinion.verdict() == Verdict.FAILED) {
            return opinion;
        }
        if (draftConclusion == null || draftConclusion.isBlank()) {
            return new ReviewOpinion(Verdict.PARTIAL, opinion.independentConclusion(),
                    List.of("缺少草稿结论，无法核对"), "补充结论后重审");
        }
        StructuredConclusion draft = new StructuredConclusion(null,
                extracted(draftConclusion), Map.of(), AssertionType.UNKNOWN, draftConclusion);
        StructuredConclusion independent = new StructuredConclusion(null,
                extracted(opinion.independentConclusion()), Map.of(), AssertionType.UNKNOWN,
                opinion.independentConclusion());
        ReviewOpinion compared = compare(draft, independent);
        // 口径与断言都未知时，不因它们不同而判部分通过。
        return compared.verdict() == Verdict.PARTIAL && onlyMetricReasons(compared)
                ? new ReviewOpinion(Verdict.PASSED, opinion.independentConclusion(),
                        opinion.reasons(), "可进入报告")
                : compared;
    }

    private boolean onlyMetricReasons(ReviewOpinion opinion) {
        return opinion.reasons().stream().allMatch(r -> r.startsWith("口径不一致") || r.startsWith("断言类型不一致"));
    }

    private Map<String, BigDecimal> extracted(String text) {
        Map<String, BigDecimal> found = new java.util.LinkedHashMap<>();
        var matcher = java.util.regex.Pattern.compile("-?\\d+(?:\\.\\d+)?").matcher(text == null ? "" : text);
        int index = 0;
        while (matcher.find()) {
            found.put("n" + index++, new BigDecimal(matcher.group()));
        }
        return found;
    }
}
