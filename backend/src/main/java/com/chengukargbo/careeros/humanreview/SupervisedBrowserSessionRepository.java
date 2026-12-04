package com.chengukargbo.careeros.humanreview;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SupervisedBrowserSessionRepository
        extends JpaRepository<SupervisedBrowserSession, Long> {
    Optional<SupervisedBrowserSession> findByOpaqueId(String opaqueId);

    @org.springframework.data.jpa.repository.Lock(
            jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query(
            "select s from SupervisedBrowserSession s where s.opaqueId=:opaqueId")
    Optional<SupervisedBrowserSession> findByOpaqueIdForUpdate(
            @org.springframework.data.repository.query.Param("opaqueId") String opaqueId);

    Optional<SupervisedBrowserSession> findFirstByApplicationIdAndEndedAtIsNullOrderByIdDesc(
            Long applicationId);

    Optional<SupervisedBrowserSession> findFirstByApplicationIdOrderByIdDesc(Long applicationId);

    Optional<SupervisedBrowserSession> findFirstByApplicationIdAndPreparationSessionIdOrderByIdDesc(
            Long applicationId, Long preparationSessionId);

    /** Count browser owners, not task rows. Callers hold advisory lock (202, 1)
     * while checking capacity and creating a retained inspection in the same transaction. */
    @org.springframework.data.jpa.repository.Query(
            value =
                    """
   select count(distinct s.id)
   from supervised_browser_sessions s
   left join application_human_review_tasks t on t.supervised_browser_session_id = s.id
   where s.ended_at is null
     and (s.intake_url is not null
       or t.external_control_id like 'CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_%')
   """,
            nativeQuery = true)
    long countRetainedInspections();
}
