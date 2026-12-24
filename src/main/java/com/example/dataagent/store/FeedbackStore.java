package com.example.dataagent.store;

import com.example.dataagent.feedback.CaseRecord;
import com.example.dataagent.feedback.RulePatch;
import com.example.dataagent.feedback.approval.PatchApprovalRecord;
import com.example.dataagent.feedback.approval.PatchIdempotencyKey;
import com.example.dataagent.feedback.approval.PatchStatus;
import com.example.dataagent.verify.Verdict;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * 错题与规则补充的持久化存储，按租户隔离。
 *
 * <p>为什么必须落盘：只存在内存里的错题集，重启即丢，
 * 等于「回流」这件事从未发生过。
 *
 * <p>为什么每个查询都带租户条件：多租户如果只在入口校验身份，
 * 数据层仍能互相读取，那只是名义上的隔离。审批同样要校验租户，
 * 否则任何租户都能批准别人的规则。
 */
public class FeedbackStore {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 未指定租户时的默认值，兼容旧数据。 */
    public static final String DEFAULT_TENANT = "default";

    private final String jdbcUrl;

    public FeedbackStore(Path file) {
        this.jdbcUrl = "jdbc:h2:file:" + file.toAbsolutePath().toString().replace('\\', '/') + ";AUTO_SERVER=FALSE";
        init();
    }

    private void init() {
        try (Connection connection = open(); Statement statement = connection.createStatement()) {
            statement.execute("""
                    create table if not exists case_record (
                      id bigint auto_increment primary key,
                      tenant varchar(64) default 'default',
                      question clob,
                      sql_text clob,
                      verdict varchar(16),
                      reasons clob,
                      category varchar(64),
                      created_at timestamp default current_timestamp)
                    """);
            statement.execute("""
                    create table if not exists rule_patch (
                      id bigint auto_increment primary key,
                      tenant varchar(64) default 'default',
                      target varchar(64),
                      description clob,
                      source_failure clob,
                      approved boolean,
                      created_at timestamp default current_timestamp)
                    """);
            // 老库升级：补上 tenant 列，避免既有数据丢失。
            addTenantColumnIfMissing(connection, "case_record");
            addTenantColumnIfMissing(connection, "rule_patch");
            // 回流产生的评测用例：先待审，批准后才参与通过率。
            statement.execute("""
                    create table if not exists pending_case (
                      id bigint auto_increment primary key,
                      tenant varchar(64) default 'default',
                      question clob,
                      metric varchar(128),
                      table_name varchar(128),
                      dimension varchar(128),
                      expected_verdict varchar(16),
                      approved boolean default false,
                      created_at timestamp default current_timestamp)
                    """);
            // 统一审批账本：幂等键为主键，重启后审批结论与追溯链完整恢复。
            // 为什么用整记录 upsert 而不是事件流水：账本条数以补丁量级增长，
            // 整记录覆盖可保证内存与库中状态强一致，事件重放只会增加恢复复杂度。
            statement.execute("""
                    create table if not exists approval_record (
                      seq bigint auto_increment unique,
                      idempotency_key varchar(512) primary key,
                      tenant varchar(64),
                      outcome_id varchar(256),
                      category varchar(64),
                      description clob,
                      status varchar(16),
                      reviewer varchar(256),
                      reason clob,
                      history clob,
                      updated_at timestamp default current_timestamp)
                    """);
        } catch (SQLException e) {
            throw new IllegalStateException("初始化存储失败", e);
        }
    }

    private void addTenantColumnIfMissing(Connection connection, String table) throws SQLException {
        try (ResultSet rs = connection.getMetaData().getColumns(null, null, table.toUpperCase(), "TENANT")) {
            if (rs.next()) {
                return;
            }
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute("alter table " + table + " add column tenant varchar(64) default 'default'");
        }
    }

    private Connection open() throws SQLException {
        return DriverManager.getConnection(jdbcUrl, "sa", "");
    }

    /**
     * 保存一条错题。
     *
     * @param tenant 租户
     * @param record 记录
     */
    public void saveCase(String tenant, CaseRecord record) {
        String sql = "insert into case_record (tenant, question, sql_text, verdict, reasons, category) "
                + "values (?,?,?,?,?,?)";
        try (Connection connection = open(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenant);
            statement.setString(2, record.question());
            statement.setString(3, record.sql());
            statement.setString(4, record.verdict().name());
            statement.setString(5, MAPPER.writeValueAsString(record.reasons()));
            statement.setString(6, record.category());
            statement.executeUpdate();
        } catch (SQLException | com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("保存错题失败", e);
        }
    }

    /**
     * 保存一条规则补充。
     *
     * @param tenant 租户
     * @param patch 规则
     */
    public void savePatch(String tenant, RulePatch patch) {
        String sql = "insert into rule_patch (tenant, target, description, source_failure, approved) "
                + "values (?,?,?,?,?)";
        try (Connection connection = open(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenant);
            statement.setString(2, patch.target());
            statement.setString(3, patch.description());
            statement.setString(4, patch.sourceFailure());
            statement.setBoolean(5, patch.approved());
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("保存规则补充失败", e);
        }
    }

    /**
     * 读取某租户的全部错题。
     *
     * @param tenant 租户
     * @return 记录
     */
    public List<CaseRecord> loadCases(String tenant) {
        List<CaseRecord> records = new ArrayList<>();
        String sql = "select question, sql_text, verdict, reasons, category from case_record "
                + "where tenant = ? order by id";
        try (Connection connection = open(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenant);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    List<String> reasons = MAPPER.readValue(rs.getString("reasons"),
                            MAPPER.getTypeFactory().constructCollectionType(List.class, String.class));
                    records.add(new CaseRecord(rs.getString("question"), rs.getString("sql_text"),
                            Verdict.valueOf(rs.getString("verdict")), reasons, rs.getString("category")));
                }
            }
        } catch (SQLException | com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("读取错题失败", e);
        }
        return records;
    }

    /**
     * 读取某租户已批准的规则补充。
     *
     * @param tenant 租户
     * @return 规则
     */
    public List<RulePatch> loadApprovedPatches(String tenant) {
        List<RulePatch> patches = new ArrayList<>();
        String sql = "select target, description, source_failure, approved from rule_patch "
                + "where approved = true and tenant = ?";
        try (Connection connection = open(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenant);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    patches.add(new RulePatch(rs.getString("target"), rs.getString("description"),
                            rs.getString("source_failure"), rs.getBoolean("approved")));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取规则补充失败", e);
        }
        return patches;
    }

    /**
     * 一条规则补充的存储视图。
     *
     * @param id 主键
     * @param target 目标
     * @param description 内容
     * @param sourceFailure 来源
     * @param approved 是否已批准
     */
    public record PatchRow(long id, String target, String description, String sourceFailure, boolean approved) {
    }

    /**
     * 读取某租户的全部规则补充，含未批准的。
     *
     * @param tenant 租户
     * @return 带 id 的规则
     */
    public List<PatchRow> loadAllPatches(String tenant) {
        List<PatchRow> rows = new ArrayList<>();
        String sql = "select id, target, description, source_failure, approved from rule_patch "
                + "where tenant = ? order by id desc";
        try (Connection connection = open(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenant);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    rows.add(new PatchRow(rs.getLong("id"), rs.getString("target"),
                            rs.getString("description"), rs.getString("source_failure"),
                            rs.getBoolean("approved")));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取规则补充失败", e);
        }
        return rows;
    }

    /**
     * 拒绝（删除）一条未批准的规则补充。
     *
     * @param tenant 租户
     * @param id 记录 id
     * @return 是否删除成功
     */
    public boolean rejectPatch(String tenant, long id) {
        String sql = "delete from rule_patch where id = ? and approved = false and tenant = ?";
        try (Connection connection = open(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            statement.setString(2, tenant);
            return statement.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new IllegalStateException("拒绝规则失败", e);
        }
    }

    /**
     * 批准一条规则补充。
     *
     * @param tenant 租户
     * @param id 记录 id
     * @return 是否更新成功
     */
    public boolean approvePatch(String tenant, long id) {
        String sql = "update rule_patch set approved = true where id = ? and tenant = ?";
        try (Connection connection = open(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            statement.setString(2, tenant);
            return statement.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new IllegalStateException("批准规则失败", e);
        }
    }

    /** 存储文件是否存在（用于测试）。 */
    public boolean exists() {
        return Files.exists(Path.of(jdbcUrl.replace("jdbc:h2:file:", "").split(";")[0]));
    }

    /**
     * 一条待审评测用例。
     *
     * @param id 主键
     * @param question 提问
     * @param metric 指标
     * @param table 表
     * @param dimension 维度
     * @param expectedVerdict 期望判定
     * @param approved 是否已批准
     */
    public record PendingCase(long id, String question, String metric, String table, String dimension,
                              String expectedVerdict, boolean approved) {
    }

    /**
     * 保存一条待审用例。
     *
     * @param tenant 租户
     * @param pending 用例
     */
    public void savePendingCase(String tenant, PendingCase pending) {
        String sql = "insert into pending_case (tenant, question, metric, table_name, dimension, expected_verdict) "
                + "values (?,?,?,?,?,?)";
        try (Connection connection = open(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenant);
            statement.setString(2, pending.question());
            statement.setString(3, pending.metric());
            statement.setString(4, pending.table());
            statement.setString(5, pending.dimension());
            statement.setString(6, pending.expectedVerdict());
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("保存待审用例失败", e);
        }
    }

    /**
     * 读取某租户的全部待审用例。
     *
     * @param tenant 租户
     * @return 用例
     */
    public List<PendingCase> loadPendingCases(String tenant) {
        List<PendingCase> cases = new ArrayList<>();
        String sql = "select id, question, metric, table_name, dimension, expected_verdict, approved "
                + "from pending_case where tenant = ? order by id";
        try (Connection connection = open(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenant);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    cases.add(new PendingCase(rs.getLong("id"), rs.getString("question"),
                            rs.getString("metric"), rs.getString("table_name"),
                            rs.getString("dimension"), rs.getString("expected_verdict"),
                            rs.getBoolean("approved")));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取待审用例失败", e);
        }
        return cases;
    }

    /**
     * 批准一条待审用例。
     *
     * @param tenant 租户
     * @param id 主键
     * @return 是否更新成功
     */
    public boolean approvePendingCase(String tenant, long id) {
        String sql = "update pending_case set approved = true where id = ? and tenant = ?";
        try (Connection connection = open(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            statement.setString(2, tenant);
            return statement.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new IllegalStateException("批准待审用例失败", e);
        }
    }

    /**
     * 读取已批准的用例，只有它们参与通过率。
     *
     * @param tenant 租户
     * @return 已批准的用例
     */
    public List<PendingCase> loadApprovedCases(String tenant) {
        return loadPendingCases(tenant).stream().filter(PendingCase::approved).toList();
    }

    /**
     * 保存或更新一条审批账本记录（按幂等键 upsert）。
     *
     * <p>落库先于内存更新：调用方应在落库成功后再更新内存状态，
     * 避免「内存已批准、库中仍待审」导致重启后审批结论回退。
     *
     * @param record 审批记录
     */
    public void saveApprovalRecord(PatchApprovalRecord record) {
        PatchIdempotencyKey key = record.idempotencyKey();
        String sql = "merge into approval_record (idempotency_key, tenant, outcome_id, category, "
                + "description, status, reviewer, reason, history) key(idempotency_key) values (?,?,?,?,?,?,?,?,?)";
        try (Connection connection = open(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, key.asText());
            statement.setString(2, key.tenant());
            statement.setString(3, key.outcomeId());
            statement.setString(4, key.category());
            statement.setString(5, record.description());
            statement.setString(6, record.status().name());
            statement.setString(7, record.reviewer());
            statement.setString(8, record.reason());
            statement.setString(9, MAPPER.writeValueAsString(record.history()));
            statement.executeUpdate();
        } catch (SQLException | com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("保存审批记录失败", e);
        }
    }

    /**
     * 加载全部审批账本记录，按首次提交顺序（seq 升序）。
     *
     * @return 审批记录
     */
    public List<PatchApprovalRecord> loadApprovalRecords() {
        List<PatchApprovalRecord> records = new ArrayList<>();
        String sql = "select tenant, outcome_id, category, description, status, reviewer, reason, history "
                + "from approval_record order by seq";
        try (Connection connection = open(); PreparedStatement statement = connection.prepareStatement(sql)) {
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    List<String> history = MAPPER.readValue(rs.getString("history"),
                            MAPPER.getTypeFactory().constructCollectionType(List.class, String.class));
                    records.add(new PatchApprovalRecord(
                            new PatchIdempotencyKey(
                                    rs.getString("tenant"), rs.getString("outcome_id"), rs.getString("category")),
                            rs.getString("description"),
                            PatchStatus.valueOf(rs.getString("status")),
                            rs.getString("reviewer"),
                            rs.getString("reason"),
                            history));
                }
            }
        } catch (SQLException | com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("读取审批记录失败", e);
        }
        return records;
    }
}
