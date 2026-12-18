package com.example.dataagent.feedback;

import java.util.ArrayList;
import java.util.List;

/**
 * 评测集：累积错题，并区分「至少一轮通过」与「两轮均通过」。
 *
 * <p>为什么区分两者：前者是能力上限，后者是生产稳定性。
 * 只报前者会让人误以为系统可靠。
 */
public class EvaluationSet {

    private final List<CaseRecord> records = new ArrayList<>();

    /**
     * 加入一条记录。
     *
     * @param record 记录
     */
    public void add(CaseRecord record) {
        records.add(record);
    }

    /**
     * 错题数量。
     *
     * @return 错题数
     */
    public long failureCount() {
        return records.stream().filter(CaseRecord::isFailure).count();
    }

    /**
     * 至少一轮通过率（能力上限）。
     *
     * @return 通过率，无记录时为 0
     */
    public double passAtLeastOnce() {
        if (records.isEmpty()) {
            return 0.0;
        }
        long passed = records.stream().filter(r -> !r.isFailure()).count();
        return (double) passed / records.size();
    }

    /**
     * 两轮均通过率（生产稳定性）。
     *
     * @param firstRound 第一轮
     * @param secondRound 第二轮
     * @return 两轮都通过的用例占比
     */
    public double passBothRounds(EvaluationSet firstRound, EvaluationSet secondRound) {
        int total = Math.min(firstRound.records.size(), secondRound.records.size());
        if (total == 0) {
            return 0.0;
        }
        int both = 0;
        for (int i = 0; i < total; i++) {
            boolean first = !firstRound.records.get(i).isFailure();
            boolean second = !secondRound.records.get(i).isFailure();
            if (first && second) {
                both++;
            }
        }
        return (double) both / total;
    }

    public List<CaseRecord> records() {
        return List.copyOf(records);
    }
}
