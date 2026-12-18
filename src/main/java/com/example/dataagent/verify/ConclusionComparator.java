package com.example.dataagent.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 比较草稿结论与复核者的独立结论，得出最终判定。
 *
 * <p>为什么单独一步：复核者不看见草稿，才能保证它的结论是独立的；
 * 比较放在它交卷之后做，隔离与判定两件事才都成立。
 */
public class ConclusionComparator {

    private static final Pattern NUMBER = Pattern.compile("-?\\d+(?:\\.\\d+)?");

    /**
     * 比较两份结论。
     *
     * @param opinion 盲审意见
     * @param draftConclusion 草稿结论；可空
     * @return 最终判定：数据不可复算为失败；可复算但结论夸大或矛盾为部分通过；一致为通过
     */
    public ReviewOpinion compare(ReviewOpinion opinion, String draftConclusion) {
        if (opinion.verdict() == Verdict.FAILED) {
            return opinion;
        }
        if (draftConclusion == null || draftConclusion.isBlank()) {
            return new ReviewOpinion(Verdict.PARTIAL, opinion.independentConclusion(),
                    List.of("缺少草稿结论，无法核对"), "补充结论后重审");
        }

        List<String> draftNumbers = numbers(draftConclusion);
        List<String> independentNumbers = numbers(opinion.independentConclusion());
        List<String> mismatched = new ArrayList<>();
        for (String number : draftNumbers) {
            if (!independentNumbers.contains(number)) {
                mismatched.add(number);
            }
        }
        if (!mismatched.isEmpty()) {
            return new ReviewOpinion(Verdict.PARTIAL, opinion.independentConclusion(),
                    List.of("草稿中的数字无法由数据支持：" + String.join(", ", mismatched)),
                    "按复核结论修正报告");
        }
        return new ReviewOpinion(Verdict.PASSED, opinion.independentConclusion(),
                opinion.reasons(), "可进入报告");
    }

    private List<String> numbers(String text) {
        List<String> found = new ArrayList<>();
        Matcher matcher = NUMBER.matcher(text == null ? "" : text);
        while (matcher.find()) {
            found.add(matcher.group());
        }
        return found;
    }
}
