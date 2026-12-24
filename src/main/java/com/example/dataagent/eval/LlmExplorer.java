package com.example.dataagent.eval;

import com.example.dataagent.llm.ChatClient;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 用真实模型做开放探索：每一步由模型决定下一个动作。
 *
 * <p>为什么单独实现而不是复用基线评测：基线用例的路径是固定的，
 * L3 要考的恰恰是「自己决定看什么」，路径必须由模型走出来。
 *
 * <p>为什么仍然受预算约束：模型可能陷入原地打转，
 * 没有步数上限就会无限调用下去（既慢又贵）。
 */
public class LlmExplorer implements L3Explorer {

    private static final String SYSTEM_PROMPT = """
            你在做开放式数据分析。每一步只能选一个动作，用一行回答：
            FETCH <指标或表>      取数
            DRILL <维度>          按某个维度下钻
            AGGREGATE <说明>      汇总
            GUARDRAIL <原因>      发现边界情况（强制过滤、空结果等）
            REPORT <结论>         结束并给出结论

            只输出这一行，不要解释。
            """;

    private final ChatClient client;

    public LlmExplorer(ChatClient client) {
        this.client = client;
    }

    @Override
    public List<L3Step> explore(L3Case testCase) {
        List<L3Step> steps = new ArrayList<>();
        StringBuilder history = new StringBuilder();
        for (int step = 0; step < testCase.maxSteps(); step++) {
            String prompt = """
                    提问：%s
                    主表：%s
                    已走过的步骤：
                    %s
                    下一步动作：
                    """.formatted(testCase.question(), testCase.table(),
                    history.length() == 0 ? "（无）" : history.toString());
            String answer = client.complete(SYSTEM_PROMPT, prompt);
            L3Step parsed = parse(answer);
            steps.add(parsed);
            history.append(parsed.stage()).append(' ').append(parsed.detail()).append('\n');
            if (L3Trajectory.STAGE_REPORT.equals(parsed.stage())) {
                // 报告即结束：再走下去只是重复。
                break;
            }
        }
        return steps;
    }

    /**
     * 解析模型的一行回答。
     *
     * <p>无法识别时记为取数而不是报错：探索过程本身允许偏离，
     * 判定交给轨迹断言，而不是在这里抛异常中断整批评测。
     *
     * @param answer 模型原文
     * @return 步骤
     */
    static L3Step parse(String answer) {
        String line = answer == null ? "" : answer.strip().lines().findFirst().orElse("").strip();
        int space = line.indexOf(' ');
        String verb = (space < 0 ? line : line.substring(0, space)).toUpperCase(Locale.ROOT);
        String detail = space < 0 ? "" : line.substring(space + 1).strip();
        String stage = switch (verb) {
            case "DRILL" -> L3Trajectory.STAGE_DRILL;
            case "AGGREGATE" -> L3Trajectory.STAGE_AGGREGATE;
            case "GUARDRAIL" -> L3Trajectory.STAGE_GUARDRAIL;
            case "REPORT" -> L3Trajectory.STAGE_REPORT;
            default -> L3Trajectory.STAGE_FETCH;
        };
        return new L3Step(stage, line, detail.isBlank() ? null : detail);
    }
}
