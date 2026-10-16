package com.chengukargbo.careeros.humanreview;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
public interface SupervisedBrowserSessionRepository extends JpaRepository<SupervisedBrowserSession,Long>{
 Optional<SupervisedBrowserSession> findByOpaqueId(String opaqueId);
 @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
 @org.springframework.data.jpa.repository.Query("select s from SupervisedBrowserSession s where s.opaqueId=:opaqueId")
 Optional<SupervisedBrowserSession> findByOpaqueIdForUpdate(@org.springframework.data.repository.query.Param("opaqueId") String opaqueId);
 Optional<SupervisedBrowserSession> findFirstByApplicationIdAndEndedAtIsNullOrderByIdDesc(Long applicationId);
 Optional<SupervisedBrowserSession> findFirstByApplicationIdOrderByIdDesc(Long applicationId);
 Optional<SupervisedBrowserSession> findFirstByApplicationIdAndPreparationSessionIdOrderByIdDesc(Long applicationId,Long preparationSessionId);
}
