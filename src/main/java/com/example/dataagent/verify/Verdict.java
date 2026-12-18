package com.example.dataagent.verify;

/** 盲审三级判定。 */
public enum Verdict {
    /** 数据可复算且结论与数据相符。 */
    PASSED,
    /** 数据可复算，但结论夸大或归因不当。 */
    PARTIAL,
    /** 数据不可复算，或结论与数据矛盾。 */
    FAILED
}
