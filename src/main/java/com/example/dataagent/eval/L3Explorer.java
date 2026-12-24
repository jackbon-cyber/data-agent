package com.example.dataagent.eval;

import java.util.List;

/**
 * 开放探索的执行者：给定用例，走出一条轨迹。
 *
 * <p>为什么抽成接口：确定性实现用于 CI（可重复、无外部依赖），
 * 真实模型实现用于定期复核桩是否与真实行为漂移。两者必须能互换。
 */
public interface L3Explorer {

    /**
     * 探索。
     *
     * @param testCase 用例
     * @return 走过的步骤（不负责判定）
     */
    List<L3Step> explore(L3Case testCase);
}
