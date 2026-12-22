package app.nova.insights.infrastructure;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class InsightsStore {

    public record EvaluationRow(String model, String version, String status, int trainedOn, String metricsJson, String reason, Instant evaluatedAt) {}

    private final JdbcTemplate jdbc;

    public InsightsStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void saveEvaluation(UUID userId, String model, String version, String status, int trainedOn, String metricsJson, String reason, Instant now) {
        jdbc.update("""
                insert into model_evaluation (user_id, model, version, status, trained_on, metrics, reason, evaluated_at)
                values (?, ?, ?, ?, ?, cast(? as jsonb), ?, ?)
                on conflict (user_id, model) do update set version = excluded.version, status = excluded.status,
                    trained_on = excluded.trained_on, metrics = excluded.metrics, reason = excluded.reason, evaluated_at = excluded.evaluated_at
                """, userId, model, version, status, trainedOn, metricsJson, reason, Timestamp.from(now));
    }

    public List<EvaluationRow> evaluations(UUID userId) {
        return jdbc.query("select model, version, status, trained_on, metrics::text, reason, evaluated_at from model_evaluation where user_id = ? order by model",
                (rs, i) -> new EvaluationRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getInt(4), rs.getString(5),
                        rs.getString(6), rs.getTimestamp(7).toInstant()), userId);
    }

    /** Only the user's own transactions can be dismissed; returns false if it isn't theirs. */
    public boolean dismiss(UUID userId, UUID transactionId, Instant now) {
        return jdbc.update("""
                insert into insight_dismissal (user_id, transaction_id, dismissed_at)
                select ?, id, ? from finance_transaction where id = ? and user_id = ?
                on conflict do nothing
                """, userId, Timestamp.from(now), transactionId, userId) > 0
                || Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from insight_dismissal where user_id = ? and transaction_id = ?)", Boolean.class, userId, transactionId));
    }

    public Set<UUID> dismissed(UUID userId) {
        return new HashSet<>(jdbc.queryForList("select transaction_id from insight_dismissal where user_id = ?", UUID.class, userId));
    }
}
