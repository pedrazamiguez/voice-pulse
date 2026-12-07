package com.voicepulse.routing.infrastructure.persistence.repository;

import com.voicepulse.routing.infrastructure.persistence.model.OperatorHandoffLogEntity;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jdbc.repository.query.Query;
import org.springframework.data.repository.ListCrudRepository;
import org.springframework.data.repository.query.Param;

/** Spring Data JDBC repository for {@code operator_handoff_logs}. */
public interface OperatorHandoffLogRepository
        extends ListCrudRepository<OperatorHandoffLogEntity, Long> {

    /** Returns all audit log entries for a call session ordered chronologically by sequence ID. */
    List<OperatorHandoffLogEntity> findByCallIdOrderByIdAsc(UUID callId);

    /**
     * Batch-fetches the latest audit log entry per {@code call_id} matching {@code eventType} using
     * PostgreSQL {@code DISTINCT ON (call_id)}.
     */
    @Query(
            "SELECT DISTINCT ON (call_id) * FROM operator_handoff_logs"
                    + " WHERE call_id IN (:callIds) AND event_type = :eventType"
                    + " ORDER BY call_id, occurred_at DESC, id DESC")
    List<OperatorHandoffLogEntity> findLatestByCallIdInAndEventType(
            @Param("callIds") Collection<UUID> callIds, @Param("eventType") String eventType);
}
