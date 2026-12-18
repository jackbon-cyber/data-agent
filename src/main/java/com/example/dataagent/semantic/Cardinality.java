package com.example.dataagent.semantic;

/** 对象间关系的基数。 */
public enum Cardinality {
    /** 一对一。 */
    ONE_TO_ONE,
    /** 一对多：join 后行数会膨胀，查询必须去重或聚合。 */
    ONE_TO_MANY,
    /** 多对一。 */
    MANY_TO_ONE
}
