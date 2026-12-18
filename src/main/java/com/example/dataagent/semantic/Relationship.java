package com.example.dataagent.semantic;

/**
 * 关系必须是可执行的契约，不是一句描述。
 *
 * <p>为什么粒度与基数必填：关联键不去重会让行数膨胀，过滤条件遗漏会让口径悄悄变。
 * 缺这两项时宁可拒绝注册，也不能用默认值放行，否则错误会被包装得更规范。
 *
 * @param name 关系名
 * @param from 起点对象名
 * @param to 终点对象名
 * @param joinKey 关联键
 * @param grain 粒度，例如「一行一个订单」
 * @param cardinality 基数
 */
public record Relationship(
        String name,
        String from,
        String to,
        String joinKey,
        String grain,
        Cardinality cardinality) {

    public Relationship {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("关系必须有名字");
        }
        if (joinKey == null || joinKey.isBlank()) {
            throw new IllegalArgumentException("关系 " + name + " 必须声明关联键");
        }
        if (grain == null || grain.isBlank()) {
            throw new IllegalArgumentException(
                    "关系 " + name + " 必须声明粒度：不知道粒度就无法判断 join 后会不会行数膨胀");
        }
        if (cardinality == null) {
            throw new IllegalArgumentException("关系 " + name + " 必须声明基数");
        }
    }
}
