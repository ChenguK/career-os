package com.chengukargbo.careeros.preparation;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RestorationFailureProjectionService {
    public record Failure(String externalId, String category, String safeMessage) {}

    private final JdbcTemplate jdbc;

    public RestorationFailureProjectionService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Failure latest(Long preparationSessionId) {
        var values =
                jdbc.query(
                        "select external_id,failure_category,safe_message from text_restoration_progress_events where session_id=? and progress_state='FAILED' order by id desc limit 1",
                        (rs, row) -> new Failure(rs.getString(1), rs.getString(2), rs.getString(3)),
                        preparationSessionId);
        return values.isEmpty() ? null : values.getFirst();
    }
}
