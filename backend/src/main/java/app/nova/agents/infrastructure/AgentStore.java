package app.nova.agents.infrastructure;

import app.nova.agents.domain.AgentTypes.ApprovalStatus;
import app.nova.agents.domain.AgentTypes.Permission;
import app.nova.agents.domain.AgentTypes.RunStatus;
import app.nova.agents.domain.AgentTypes.StepStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Persistence for runs, steps, approvals and agent preferences. Every query is scoped to one user. */
@Repository
public class AgentStore {

    public record RunRow(UUID id, UUID userId, String goal, RunStatus status, String summary, String error, String model,
                         Instant createdAt, Instant finishedAt) {}

    public record StepRow(UUID id, UUID runId, int ordinal, String agent, String tool, Permission permission, String argsJson,
                          String why, StepStatus status, String result, Instant createdAt) {}

    public record ApprovalRow(UUID id, UUID userId, UUID runId, Integer stepOrdinal, String agent, String tool, String argsJson, String summary,
                              String warningsJson, ApprovalStatus status, String result, Instant createdAt, Instant expiresAt,
                              Instant decidedAt) {}

    private final JdbcTemplate jdbc;

    public AgentStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static Timestamp ts(Instant i) { return i == null ? null : Timestamp.from(i); }
    private static Instant inst(ResultSet rs, String col) throws SQLException {
        Timestamp t = rs.getTimestamp(col);
        return t == null ? null : t.toInstant();
    }

    // ---- runs

    public void insertRun(UUID id, UUID userId, String goal, String model, Instant now) {
        jdbc.update("insert into agent_run (id, user_id, goal, status, model, created_at) values (?, ?, ?, 'RUNNING', ?, ?)",
                id, userId, goal, model, ts(now));
    }

    public void finishRun(UUID id, RunStatus status, String summary, String error, Instant now) {
        jdbc.update("update agent_run set status = ?, summary = ?, error = ?, finished_at = ? where id = ?",
                status.name(), summary, error, ts(now), id);
    }

    /** A run waiting for approvals completes once none of its approvals is pending any more. */
    public void completeRunIfSettled(UUID runId) {
        jdbc.update("""
                update agent_run set status = 'COMPLETED'
                where id = ? and status = 'WAITING_APPROVAL'
                  and not exists (select 1 from approval_request a where a.run_id = ? and a.status in ('PENDING', 'EXECUTING'))""",
                runId, runId);
    }

    private static final String RUN_COLS = "id, user_id, goal, status, summary, error, model, created_at, finished_at";

    private static RunRow run(ResultSet rs, int n) throws SQLException {
        return new RunRow(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class), rs.getString("goal"),
                RunStatus.valueOf(rs.getString("status")), rs.getString("summary"), rs.getString("error"), rs.getString("model"),
                inst(rs, "created_at"), inst(rs, "finished_at"));
    }

    public Optional<RunRow> findRun(UUID userId, UUID id) {
        return jdbc.query("select " + RUN_COLS + " from agent_run where id = ? and user_id = ?", AgentStore::run, id, userId).stream().findFirst();
    }

    public List<RunRow> recentRuns(UUID userId, int limit) {
        return jdbc.query("select " + RUN_COLS + " from agent_run where user_id = ? order by created_at desc limit ?", AgentStore::run, userId, limit);
    }

    // ---- steps

    public void insertStep(StepRow s) {
        jdbc.update("""
                insert into agent_step (id, run_id, ordinal, agent, tool, permission, args, why, status, result, created_at)
                values (?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?)""",
                s.id(), s.runId(), s.ordinal(), s.agent(), s.tool(), s.permission().name(), s.argsJson(), s.why(),
                s.status().name(), s.result(), ts(s.createdAt()));
    }

    public List<StepRow> steps(UUID runId) {
        return jdbc.query("""
                select id, run_id, ordinal, agent, tool, permission, args::text as args, why, status, result, created_at
                from agent_step where run_id = ? order by ordinal""",
                (rs, n) -> new StepRow(rs.getObject("id", UUID.class), rs.getObject("run_id", UUID.class), rs.getInt("ordinal"),
                        rs.getString("agent"), rs.getString("tool"), Permission.valueOf(rs.getString("permission")), rs.getString("args"),
                        rs.getString("why"), StepStatus.valueOf(rs.getString("status")), rs.getString("result"), inst(rs, "created_at")),
                runId);
    }

    // ---- approvals

    public void insertApproval(ApprovalRow a) {
        jdbc.update("""
                insert into approval_request (id, user_id, run_id, step_ordinal, agent, tool, args, summary, warnings, status, created_at, expires_at)
                values (?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?::jsonb, 'PENDING', ?, ?)""",
                a.id(), a.userId(), a.runId(), a.stepOrdinal(), a.agent(), a.tool(), a.argsJson(), a.summary(), a.warningsJson(),
                ts(a.createdAt()), ts(a.expiresAt()));
    }

    private static final String APPROVAL_COLS = """
            id, user_id, run_id, step_ordinal, agent, tool, args::text as args, summary, warnings::text as warnings, status, result,
            created_at, expires_at, decided_at""";

    private static ApprovalRow approval(ResultSet rs, int n) throws SQLException {
        return new ApprovalRow(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class), rs.getObject("run_id", UUID.class),
                (Integer) rs.getObject("step_ordinal"), rs.getString("agent"), rs.getString("tool"), rs.getString("args"), rs.getString("summary"), rs.getString("warnings"),
                ApprovalStatus.valueOf(rs.getString("status")), rs.getString("result"), inst(rs, "created_at"), inst(rs, "expires_at"),
                inst(rs, "decided_at"));
    }

    public Optional<ApprovalRow> findApproval(UUID userId, UUID id) {
        return jdbc.query("select " + APPROVAL_COLS + " from approval_request where id = ? and user_id = ?", AgentStore::approval, id, userId)
                .stream().findFirst();
    }

    public List<ApprovalRow> approvals(UUID userId, ApprovalStatus status, int limit) {
        return status == null
                ? jdbc.query("select " + APPROVAL_COLS + " from approval_request where user_id = ? order by created_at desc limit ?",
                        AgentStore::approval, userId, limit)
                : jdbc.query("select " + APPROVAL_COLS + " from approval_request where user_id = ? and status = ? order by created_at desc limit ?",
                        AgentStore::approval, userId, status.name(), limit);
    }

    public List<ApprovalRow> approvalsOfRun(UUID userId, UUID runId) {
        return jdbc.query("select " + APPROVAL_COLS + " from approval_request where user_id = ? and run_id = ? order by created_at",
                AgentStore::approval, userId, runId);
    }

    public int countPending(UUID userId) {
        Integer n = jdbc.queryForObject("select count(*) from approval_request where user_id = ? and status = 'PENDING'", Integer.class, userId);
        return n == null ? 0 : n;
    }

    public void expireOld(UUID userId, Instant now) {
        jdbc.update("update approval_request set status = 'EXPIRED', decided_at = ? where user_id = ? and status = 'PENDING' and expires_at <= ?",
                ts(now), userId, ts(now));
    }

    /**
     * Atomically moves a pending, unexpired approval to EXECUTING (or REJECTED). Returns false if someone else got
     * there first, so a double click can never run the same change twice.
     */
    public boolean claim(UUID userId, UUID id, ApprovalStatus to, Instant now) {
        return jdbc.update("""
                update approval_request set status = ?, decided_at = ?
                where id = ? and user_id = ? and status = 'PENDING' and expires_at > ?""",
                to.name(), ts(now), id, userId, ts(now)) == 1;
    }

    public void settle(UUID id, ApprovalStatus status, String result) {
        jdbc.update("update approval_request set status = ?, result = ? where id = ? and status = 'EXECUTING'", status.name(), result, id);
    }

    // ---- preferences

    public Map<String, Boolean> preferences(UUID userId) {
        Map<String, Boolean> out = new HashMap<>();
        jdbc.query("select agent, enabled from agent_preference where user_id = ?", rs -> {
            out.put(rs.getString("agent"), rs.getBoolean("enabled"));
        }, userId);
        return out;
    }

    public void setPreference(UUID userId, String agent, boolean enabled) {
        jdbc.update("""
                insert into agent_preference (user_id, agent, enabled) values (?, ?, ?)
                on conflict (user_id, agent) do update set enabled = excluded.enabled""", userId, agent, enabled);
    }
}
