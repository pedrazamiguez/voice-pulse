package com.voicepulse.routing.infrastructure.persistence.repository;

import com.voicepulse.routing.infrastructure.persistence.model.DisruptionTicketEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jdbc.repository.query.Query;
import org.springframework.data.repository.ListCrudRepository;
import org.springframework.data.repository.query.Param;

/** Spring Data JDBC repository for {@code disruption_tickets}. */
public interface DisruptionTicketRepository
        extends ListCrudRepository<DisruptionTicketEntity, String> {

    /**
     * Finds the most recently created disruption ticket associated with a given call identifier.
     */
    Optional<DisruptionTicketEntity> findFirstByCallIdOrderByCreatedAtDesc(UUID callId);

    /**
     * Queries the most recently updated disruption tickets matching the given status, ordered most
     * recent first.
     */
    @Query(
            "SELECT * FROM disruption_tickets WHERE status = :status"
                    + " ORDER BY updated_at DESC, created_at DESC LIMIT :limit")
    List<DisruptionTicketEntity> findRecentByStatusOrderByUpdatedAtDesc(
            @Param("status") String status, @Param("limit") int limit);
}
