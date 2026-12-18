package com.example.dataagent.store;

import com.example.dataagent.feedback.CaseRecord;
import com.example.dataagent.feedback.RulePatch;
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
 * 错题与规则补充的持久化存储。
 *
 * <p>为什么必须落盘：只存在内存里的错题集，重启即丢，
 * 等于「回流」这件事从未发生过。
 *
 * <p>为什么用 H2 文件库而不是再引一个依赖：项目已经依赖 H2，
 * 复用它比引入另一套存储驱动更简单，也少一份漏洞面。
 */
public class FeedbackStore {

    private static final ObjectMapper MAPPER = new ObjectMapper();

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
                      target varchar(64),
                      description clob,
                      source_failure clob,
                      approved boolean,
                      created_at timestamp default current_timestamp)
                    """);
        } catch (SQLException e) {
            throw new IllegalStateException("初始化存储失败", e);
        }
    }

    private Connection open() throws SQLException {
        return DriverManager.getConnection(jdbcUrl, "sa", "");
    }

    /**
     * 保存一条错题。
     *
     * @param record 记录
     */
    public void saveCase(CaseRecord record) {
        String sql = "insert into case_record (question, sql_text, verdict, reasons, category) values (?,?,?,?,?)";
        try (Connection connection = open(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, record.question());
            statement.setString(2, record.sql());
            statement.setString(3, record.verdict().name());
            statement.setString(4, MAPPER.writeValueAsString(record.reasons()));
            statement.setString(5, record.category());
            statement.executeUpdate();
        } catch (SQLException | com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("保存错题失败", e);
        }
    }

    /**
     * 保存一条规则补充。
     *
     * @param patch 规则
     */
    public void savePatch(RulePatch patch) {
        String sql = "insert into rule_patch (target, description, source_failure, approved) values (?,?,?,?)";
        try (Connection connection = open(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, patch.target());
            statement.setString(2, patch.description());
            statement.setString(3, patch.sourceFailure());
            statement.setBoolean(4, patch.approved());
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("保存规则补充失败", e);
        }
    }

    /**
     * 读取全部错题。
     *
     * @return 记录
     */
    public List<CaseRecord> loadCases() {
        List<CaseRecord> records = new ArrayList<>();
        try (Connection connection = open();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "select question, sql_text, verdict, reasons, category from case_record order by id")) {
            while (rs.next()) {
                List<String> reasons = MAPPER.readValue(rs.getString("reasons"),
                        MAPPER.getTypeFactory().constructCollectionType(List.class, String.class));
                records.add(new CaseRecord(rs.getString("question"), rs.getString("sql_text"),
                        Verdict.valueOf(rs.getString("verdict")), reasons, rs.getString("category")));
            }
        } catch (SQLException | com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("读取错题失败", e);
        }
        return records;
    }

    /**
     * 读取已批准的规则补充。
     *
     * @return 规则
     */
    public List<RulePatch> loadApprovedPatches() {
        List<RulePatch> patches = new ArrayList<>();
        try (Connection connection = open();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "select target, description, source_failure, approved from rule_patch where approved = true")) {
            while (rs.next()) {
                patches.add(new RulePatch(rs.getString("target"), rs.getString("description"),
                        rs.getString("source_failure"), rs.getBoolean("approved")));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取规则补充失败", e);
        }
        return patches;
    }

    /**
     * 读取全部规则补充，含未批准的。
     *
     * @return 带 id 的规则
     */
    public List<PatchRow> loadAllPatches() {
        List<PatchRow> rows = new ArrayList<>();
        try (Connection connection = open();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "select id, target, description, source_failure, approved from rule_patch order by id desc")) {
            while (rs.next()) {
                rows.add(new PatchRow(rs.getLong("id"), rs.getString("target"),
                        rs.getString("description"), rs.getString("source_failure"), rs.getBoolean("approved")));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取规则补充失败", e);
        }
        return rows;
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
     * 拒绝（删除）一条规则补充。
     *
     * @param id 记录 id
     * @return 是否删除成功
     */
    public boolean rejectPatch(long id) {
        try (Connection connection = open();
             PreparedStatement statement = connection.prepareStatement(
                     "delete from rule_patch where id = ? and approved = false")) {
            statement.setLong(1, id);
            return statement.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new IllegalStateException("拒绝规则失败", e);
        }
    }

    /**
     * 批准一条规则补充。
     *
     * @param id 记录 id
     * @return 是否更新成功
     */
    public boolean approvePatch(long id) {
        try (Connection connection = open();
             PreparedStatement statement = connection.prepareStatement(
                     "update rule_patch set approved = true where id = ?")) {
            statement.setLong(1, id);
            return statement.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new IllegalStateException("批准规则失败", e);
        }
    }

    /** 存储文件是否存在（用于测试）。 */
    public boolean exists() {
        return Files.exists(Path.of(jdbcUrl.replace("jdbc:h2:file:", "").split(";")[0]));
    }
}
