package com.example.dataagent.eval;

import com.example.dataagent.llm.ChatClient;
import com.example.dataagent.llm.LlmConfig;
import java.nio.file.Path;
import java.util.List;

/**
 * 跑 L3 评测并写出轨迹与报告。
 *
 * <p>为什么真实模型结果必须单独报告：桩是可重复的、模型是不稳定的，
 * 把两者混算会得到一个既不能当门禁、也不能当能力评估的平均数。
 *
 * <p>用法：默认跑确定性脚本；设置 {@code L3_REAL_MODEL=true} 且有模型密钥时
 * 额外跑一遍真实模型，两份报告分别落盘。
 */
public final class L3Runner {

    /** 开启真实模型执行的配置项。 */
    public static final String ENV_REAL_MODEL = "L3_REAL_MODEL";

    private L3Runner() {
    }

    /**
     * 执行。
     *
     * @param args 可选：输出目录，默认 {@code target/eval/l3}
     * @throws Exception 写入失败
     */
    public static void main(String[] args) throws Exception {
        Path out = Path.of(args.length > 0 ? args[0] : "target/eval/l3");
        List<L3Case> cases = L3Cases.all();

        L3Evaluator offline = new L3Evaluator(new ScriptedExplorer(L3Cases.scripts()));
        L3Evaluator.Report offlineReport = offline.run(cases, "offline");
        L3Evaluator.writeTrajectories(offlineReport, out.resolve("offline"));
        print(offlineReport);

        if (!Boolean.parseBoolean(System.getenv().getOrDefault(ENV_REAL_MODEL, "false"))) {
            System.out.println("未开启 " + ENV_REAL_MODEL + "，只跑确定性用例。");
            return;
        }
        try {
            ChatClient client = new ChatClient(LlmConfig.fromEnvironment());
            L3Evaluator real = new L3Evaluator(new LlmExplorer(client));
            L3Evaluator.Report realReport = real.run(cases, "real-model");
            L3Evaluator.writeTrajectories(realReport, out.resolve("real-model"));
            print(realReport);
        } catch (IllegalStateException missingConfig) {
            // 明确说明为什么没跑，而不是悄悄跳过。
            System.out.println("已要求真实模型，但缺少配置：" + missingConfig.getMessage());
        }
    }

    private static void print(L3Evaluator.Report report) {
        System.out.printf("[%s] L3 通过率 %.0f%%（%d/%d），平均 %.1f 步%n",
                report.label(), report.passRate() * 100, report.passed(), report.total(),
                report.averageSteps());
        report.trajectories().stream().filter(t -> !t.passed()).forEach(t ->
                System.out.printf("  FAIL %s %s%n", t.caseId(), String.join(" | ", t.reasons())));
    }
}
