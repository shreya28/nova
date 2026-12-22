package app.nova.automations.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Automations and their executions. Every query is scoped to one user except the scheduler's due-list. */
@Repository
public class AutomationStore {

    public record AutomationRow(UUID id, UUID userId, String name, String triggerType, String triggerEvent, LocalTime scheduleTime,
                                String conditionsJson, String actionType, String paramsJson, String approvalMode, String status, String origin,
                                Instant nextRunAt, Instant lastRunAt, Instant createdAt, Instant updatedAt) {}

    public record ExecutionRow(UUID id, UUID automationId, String automationName, String triggerRef, String status, String plannedJson,
                               String detail, String outputRef, Instant startedAt, Instant finishedAt) {}

    private static final String COLS = "id, user_id, name, trigger_type, trigger_event, schedule_time, conditions::text, action_type, action_params::text, "
            + "approval_mode, status, origin, next_run_at, last_run_at, created_at, updated_at";
    private static final String EXEC_COLS = "e.id, e.automation_id, a.name, e.trigger_ref, e.status, e.planned::text, e.detail, e.output_ref, e.started_at, e.finished_at";

    private final JdbcTemplate jdbc;

    public AutomationStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(AutomationRow a) {
        jdbc.update("insert into automation (" + COLS.replace("::text", "") + ") values (?, ?, ?, ?, ?, ?, cast(? as jsonb), ?, cast(? as jsonb), ?, ?, ?, ?, ?, ?, ?)",
                a.id(), a.userId(), a.name(), a.triggerType(), a.triggerEvent(), a.scheduleTime(),
                a.conditionsJson(), a.actionType(), a.paramsJson(), a.approvalMode(), a.status(), a.origin(), ts(a.nextRunAt()), ts(a.lastRunAt()),
                ts(a.createdAt()), ts(a.updatedAt()));
    }

    public void update(AutomationRow a) {
        jdbc.update("""
                update automation set name = ?, trigger_type = ?, trigger_event = ?, schedule_time = ?, conditions = cast(? as jsonb), action_type = ?,
                    action_params = cast(? as jsonb), approval_mode = ?, status = ?, next_run_at = ?, updated_at = ? where id = ? and user_id = ?""",
                a.name(), a.triggerType(), a.triggerEvent(), a.scheduleTime(), a.conditionsJson(),
                a.actionType(), a.paramsJson(), a.approvalMode(), a.status(), ts(a.nextRunAt()), ts(a.updatedAt()), a.id(), a.userId());
    }

    public boolean delete(UUID userId, UUID id) {
        return jdbc.update("delete from automation where id = ? and user_id = ?", id, userId) == 1;
    }

    public Optional<AutomationRow> find(UUID userId, UUID id) {
        return jdbc.query("select " + COLS + " from automation where id = ? and user_id = ?", this::row, id, userId).stream().findFirst();
    }

    /** Locks the row for the rest of the transaction (pause/resume and scheduled runs don't interleave). */
    public Optional<AutomationRow> findForUpdate(UUID userId, UUID id) {
        return jdbc.query("select " + COLS + " from automation where id = ? and user_id = ? for update", this::row, id, userId).stream().findFirst();
    }

    public List<AutomationRow> list(UUID userId) {
        return jdbc.query("select " + COLS + " from automation where user_id = ? order by created_at", this::row, userId);
    }

    public long count(UUID userId) {
        Long n = jdbc.queryForObject("select count(*) from automation where user_id = ?", Long.class, userId);
        return n == null ? 0 : n;
    }

    public List<AutomationRow> activeForEvent(UUID userId, String eventType) {
        return jdbc.query("select " + COLS + " from automation where user_id = ? and trigger_event = ? and status = 'ACTIVE' order by created_at",
                this::row, userId, eventType);
    }

    /** Scheduled automations that are due, locked so that two scheduler instances never run the same one. */
    public List<AutomationRow> lockDue(Instant now, int limit) {
        return jdbc.query("select " + COLS + " from automation where status = 'ACTIVE' and trigger_type = 'SCHEDULE' and next_run_at <= ? "
                + "order by next_run_at limit ? for update skip locked", this::row, ts(now), limit);
    }

    public void scheduled(UUID id, Instant lastRunAt, Instant nextRunAt) {
        jdbc.update("update automation set last_run_at = ?, next_run_at = ? where id = ?", ts(lastRunAt), ts(nextRunAt), id);
    }

    public void ran(UUID id, Instant at) {
        jdbc.update("update automation set last_run_at = ? where id = ?", ts(at), id);
    }

    // ---------- executions ----------

    /** Records that a trigger reached an automation. Returns false if this trigger was already handled (duplicate). */
    public boolean startExecution(UUID id, UUID automationId, UUID userId, String triggerRef, Instant now) {
        return jdbc.update("""
                insert into automation_execution (id, automation_id, user_id, trigger_ref, status, started_at)
                values (?, ?, ?, ?, 'SKIPPED', ?) on conflict (automation_id, trigger_ref) do nothing""",
                id, automationId, userId, triggerRef, ts(now)) == 1;
    }

    public void finishExecution(UUID id, String status, String plannedJson, String detail, String outputRef, Instant now) {
        jdbc.update("update automation_execution set status = ?, planned = cast(? as jsonb), detail = ?, output_ref = ?, finished_at = ? where id = ?",
                status, plannedJson, cap(detail), outputRef, ts(now), id);
    }

    public Optional<ExecutionRow> executionForUpdate(UUID userId, UUID id) {
        return jdbc.query("select " + EXEC_COLS + " from automation_execution e join automation a on a.id = e.automation_id "
                + "where e.id = ? and e.user_id = ? for update of e", this::exec, id, userId).stream().findFirst();
    }

    public List<ExecutionRow> executions(UUID userId, UUID automationId, String status, int limit) {
        StringBuilder sql = new StringBuilder("select " + EXEC_COLS + " from automation_execution e join automation a on a.id = e.automation_id where e.user_id = ?");
        List<Object> args = new java.util.ArrayList<>(List.of(userId));
        if (automationId != null) {
            sql.append(" and e.automation_id = ?");
            args.add(automationId);
        }
        if (status != null) {
            sql.append(" and e.status = ?");
            args.add(status);
        }
        sql.append(" order by e.started_at desc, e.id desc limit ?");
        args.add(limit);
        return jdbc.query(sql.toString(), this::exec, args.toArray());
    }

    private AutomationRow row(ResultSet rs, int i) throws SQLException {
        return new AutomationRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getObject(6, LocalTime.class), rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10), rs.getString(11), rs.getString(12),
                inst(rs.getTimestamp(13)), inst(rs.getTimestamp(14)), inst(rs.getTimestamp(15)), inst(rs.getTimestamp(16)));
    }

    private ExecutionRow exec(ResultSet rs, int i) throws SQLException {
        return new ExecutionRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
                rs.getString(7), rs.getString(8), inst(rs.getTimestamp(9)), inst(rs.getTimestamp(10)));
    }

    static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }

    static Instant inst(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private static String cap(String s) {
        return s == null || s.length() <= 300 ? s : s.substring(0, 297) + "...";
    }
}
