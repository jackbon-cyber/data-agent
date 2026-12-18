package com.example.dataagent.trajectory;

import java.util.ArrayList;
import java.util.List;

/**
 * 收集执行轨迹。
 *
 * <p>之所以单独一个类：轨迹只应被「记录」，不应被业务逻辑随意改写。
 */
public class TrajectoryRecorder {

    private final List<Trajectory.Step> steps = new ArrayList<>();

    /**
     * 记录一步。
     *
     * @param step 步骤
     */
    public void mark(Trajectory.Step step) {
        steps.add(step);
    }

    /**
     * 当前轨迹。
     *
     * @return 轨迹
     */
    public Trajectory trajectory() {
        return new Trajectory(steps);
    }
}
