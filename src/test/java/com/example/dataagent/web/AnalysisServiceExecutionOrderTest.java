package com.example.dataagent.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.semantic.MetricDefinition;
import com.example.dataagent.semantic.SemanticRegistry;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

/**
 * 门禁必须在执行之前拦下不合规的 SQL。
 *
 * <p>为什么用计数数据源：只看响应说「门禁失败」无法证明 SQL 没跑过，
 * 数连接次数才能证明。
 */
class AnalysisServiceExecutionOrderTest {

    private final AtomicInteger connectionsOpened = new AtomicInteger();

    /** 包装真实数据源，记录被取用连接的次数。 */
    private DataSource counting(DataSource real) {
        return (DataSource) Proxy.newProxyInstance(
                DataSource.class.getClassLoader(),
                new Class<?>[]{DataSource.class},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                        if ("getConnection".equals(method.getName())) {
                            connectionsOpened.incrementAndGet();
                        }
                        return method.invoke(real, args);
                    }
                });
    }

    private AnalysisService service() {
        SemanticRegistry registry = new SemanticRegistry();
        registry.registerObject("search_event", "搜索事件");
        registry.registerColumns("search_event",
                List.of("id", "category", "exposure_uv", "click_uv", "is_test_account"));
        registry.registerMetric(new MetricDefinition(
                "有效点击率", "sum(click_uv) / sum(exposure_uv)",
                List.of("is_test_account = 0"), List.of("category")));
        AnalysisService service = new AnalysisService(registry, new QueryExecutor(counting(DemoData.create())));
        // 故意不带强制过滤的生成器：模拟模型漏写口径过滤。
        service.useGenerator((intent, metric) -> "select category, sum(click_uv) from search_event group by category");
        return service;
    }

    @Test
    void missingRequiredFilterNeverExecutesSql() {
        // 模板生成器不会自动带强制过滤，正好构造出「缺过滤」的场景。
        AnalysisResponse response = service().analyze(
                "有效点击率为什么下降", "有效点击率", "search_event", "category", List.of());

        assertFalse(response.gatePassed());
        assertTrue(response.gateIssues().contains("MISSING_REQUIRED_FILTER"), String.valueOf(response.gateIssues()));
        assertFalse(response.trusted());
        // 没有执行过一次查询。
        assertEquals(0, connectionsOpened.get());
        assertTrue(response.trajectory().contains("SQL_BLOCKED"), String.valueOf(response.trajectory()));
        assertFalse(response.trajectory().contains("SQL_EXECUTED"));
    }
}
