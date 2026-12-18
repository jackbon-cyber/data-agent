package com.example.dataagent.verify;

/**
 * 盲审者。
 *
 * <p>之所以是接口：真实系统会用另一个模型实例，示例用可复现的确定性实现。
 *
 * <p>注意签名里没有草稿结论：复核者必须独立从数据推出结论，
 * 再由外部比较两份结论。若把草稿交给它，它会被带着走，自检就走过场。
 */
public interface BlindReviewer {

    /**
     * 复核一次。
     *
     * @param input 受限的四样输入
     * @return 对数据可信度的判定，以及复核者独立得出的结论
     */
    ReviewOpinion review(BlindReviewInput input);
}
