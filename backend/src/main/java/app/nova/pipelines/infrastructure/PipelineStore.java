package app.nova.pipelines.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Pipeline runs, their steps (lineage) and the review queue (quarantine). Every query is scoped to one user. */
@Repository
public class PipelineStore {

    public record RunRow(UUID id, String pipeline, String trigger, String inputRef, String outputRef, String outcome, String detail,
                         Instant startedAt, Integer durationMs) {}

    public record StepRow(UUID runId, int seq, String step, String status, String inputRef, String outputRef, String detail, int durationMs) {}

    public record IssueRow(UUID id, UUID documentId, UUID runId, String reasonsJson, String extractedJson, String status, UUID resolvedBillId,
                           Instant createdAt, Instant updatedAt) {}

    private static final String RUN_COLS = "id, pipeline, trigger, input_ref, output_ref, outcome, detail, started_at, duration_ms";
    private static final String ISSUE_COLS = "id, document_id, run_id, reasons::text, extracted::text, status, resolved_bill_id, created_at, updated_at";

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public PipelineStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    /**
     * Starts a run. With an event id, a second delivery of the same event inserts nothing and returns false, which is
     * how duplicate Kafka deliveries are ignored.
     */
    public boolean startRun(UUID runId, UUID userId, String pipeline, String trigger, UUID eventId, String inputRef, Instant now) {
        return jdbc.update("""
                insert into pipeline_run (id, user_id, pipeline, trigger, event_id, input_ref, outcome, started_at)
                values (?, ?, ?, ?, ?, ?, 'RUNNING', ?) on conflict (event_id) do nothing""",
                runId, userId, pipeline, trigger, eventId, inputRef, Timestamp.from(now)) == 1;
    }

    public void addStep(UUID id, UUID runId, int seq, String step, String status, String inputRef, String outputRef, String detail,
                        int durationMs, Instant startedAt) {
        jdbc.update("""
                insert into pipeline_step_run (id, run_id, seq, step, status, input_ref, output_ref, detail, duration_ms, started_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                id, runId, seq, step, status, inputRef, outputRef, cap(detail), durationMs, Timestamp.from(startedAt));
    }

    public void finishRun(UUID runId, String outcome, String outputRef, String detail, Instant finishedAt, int durationMs) {
        jdbc.update("update pipeline_run set outcome = ?, output_ref = ?, detail = ?, finished_at = ?, duration_ms = ? where id = ?",
                outcome, outputRef, cap(detail), Timestamp.from(finishedAt), durationMs, runId);
    }

    public boolean userExists(UUID userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from app_user where id = ?)", Boolean.class, userId));
    }

    /** Serialises pipeline work on one document across threads and instances, for the rest of the transaction. */
    public void lock(UUID documentId) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 8))", rs -> {}, documentId.toString());
    }

    public List<RunRow> runs(UUID userId, String inputRef, int limit) {
        return inputRef == null
                ? jdbc.query("select " + RUN_COLS + " from pipeline_run where user_id = ? order by started_at desc, id desc limit ?", this::run, userId, limit)
                : jdbc.query("select " + RUN_COLS + " from pipeline_run where user_id = ? and input_ref = ? order by started_at desc, id desc limit ?",
                this::run, userId, inputRef, limit);
    }

    public List<RunRow> runsProducing(UUID userId, String outputRef) {
        return jdbc.query("select " + RUN_COLS + " from pipeline_run where user_id = ? and output_ref = ? order by started_at", this::run, userId, outputRef);
    }

    public Optional<RunRow> run(UUID userId, UUID runId) {
        return jdbc.query("select " + RUN_COLS + " from pipeline_run where user_id = ? and id = ?", this::run, userId, runId).stream().findFirst();
    }

    public Map<UUID, List<StepRow>> steps(Collection<UUID> runIds) {
        Map<UUID, List<StepRow>> out = new LinkedHashMap<>();
        if (runIds.isEmpty()) return out;
        named.query("""
                select run_id, seq, step, status, input_ref, output_ref, detail, duration_ms from pipeline_step_run
                where run_id in (:ids) order by run_id, seq""", new MapSqlParameterSource("ids", runIds), rs -> {
            StepRow s = new StepRow(rs.getObject(1, UUID.class), rs.getInt(2), rs.getString(3), rs.getString(4), rs.getString(5),
                    rs.getString(6), rs.getString(7), rs.getInt(8));
            out.computeIfAbsent(s.runId(), k -> new java.util.ArrayList<>()).add(s);
        });
        return out;
    }

    public Map<String, Long> outcomeCounts(UUID userId, Instant since) {
        Map<String, Long> out = new LinkedHashMap<>();
        jdbc.query("select outcome, count(*) from pipeline_run where user_id = ? and started_at >= ? group by outcome order by outcome",
                rs -> { out.put(rs.getString(1), rs.getLong(2)); }, userId, Timestamp.from(since));
        return out;
    }

    /** Average and 95th-percentile run time in ms over finished runs since {@code since}; nulls when there are none. */
    public long[] durations(UUID userId, Instant since) {
        return jdbc.queryForObject("""
                select coalesce(round(avg(duration_ms)), -1), coalesce(round(percentile_cont(0.95) within group (order by duration_ms)), -1)
                from pipeline_run where user_id = ? and started_at >= ? and duration_ms is not null""",
                (rs, i) -> new long[] {rs.getLong(1), rs.getLong(2)}, userId, Timestamp.from(since));
    }

    // ---------- Review queue ----------

    public Optional<IssueRow> openIssueFor(UUID userId, UUID documentId) {
        return jdbc.query("select " + ISSUE_COLS + " from document_extraction_issue where user_id = ? and document_id = ? and status = 'NEEDS_REVIEW'",
                this::issue, userId, documentId).stream().findFirst();
    }

    public Optional<IssueRow> issue(UUID userId, UUID id) {
        return jdbc.query("select " + ISSUE_COLS + " from document_extraction_issue where user_id = ? and id = ?", this::issue, userId, id)
                .stream().findFirst();
    }

    public List<IssueRow> issues(UUID userId, String status, int limit) {
        return jdbc.query("select " + ISSUE_COLS + " from document_extraction_issue where user_id = ? and status = ? order by created_at desc limit ?",
                this::issue, userId, status, limit);
    }

    public long openIssueCount(UUID userId) {
        Long n = jdbc.queryForObject("select count(*) from document_extraction_issue where user_id = ? and status = 'NEEDS_REVIEW'", Long.class, userId);
        return n == null ? 0 : n;
    }

    public void insertIssue(UUID id, UUID userId, UUID documentId, UUID runId, String reasonsJson, String extractedJson, Instant now) {
        jdbc.update("""
                insert into document_extraction_issue (id, user_id, document_id, run_id, reasons, extracted, status, created_at, updated_at)
                values (?, ?, ?, ?, cast(? as jsonb), cast(? as jsonb), 'NEEDS_REVIEW', ?, ?)""",
                id, userId, documentId, runId, reasonsJson, extractedJson, Timestamp.from(now), Timestamp.from(now));
    }

    /** Updates an open review item; false if it was closed meanwhile. */
    public boolean updateIssue(UUID id, UUID runId, String reasonsJson, String extractedJson, Instant now) {
        return jdbc.update("""
                update document_extraction_issue set run_id = ?, reasons = cast(? as jsonb), extracted = cast(? as jsonb), updated_at = ?
                where id = ? and status = 'NEEDS_REVIEW'""", runId, reasonsJson, extractedJson, Timestamp.from(now), id) == 1;
    }

    public boolean closeIssue(UUID userId, UUID id, String status, UUID billId, Instant now) {
        return jdbc.update("""
                update document_extraction_issue set status = ?, resolved_bill_id = ?, updated_at = ?
                where id = ? and user_id = ? and status = 'NEEDS_REVIEW'""", status, billId, Timestamp.from(now), id, userId) == 1;
    }

    private RunRow run(ResultSet rs, int i) throws SQLException {
        Object d = rs.getObject(9);
        return new RunRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
                rs.getString(7), rs.getTimestamp(8).toInstant(), d == null ? null : ((Number) d).intValue());
    }

    private IssueRow issue(ResultSet rs, int i) throws SQLException {
        return new IssueRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5),
                rs.getString(6), rs.getObject(7, UUID.class), rs.getTimestamp(8).toInstant(), rs.getTimestamp(9).toInstant());
    }

    private static String cap(String s) {
        return s == null || s.length() <= 300 ? s : s.substring(0, 297) + "...";
    }
}
