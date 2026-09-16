package com.chengukargbo.careeros.humanreview;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
public interface SupervisedBrowserSessionRepository extends JpaRepository<SupervisedBrowserSession,Long>{
 Optional<SupervisedBrowserSession> findByOpaqueId(String opaqueId);
 Optional<SupervisedBrowserSession> findFirstByApplicationIdAndEndedAtIsNullOrderByIdDesc(Long applicationId);
 Optional<SupervisedBrowserSession> findFirstByApplicationIdOrderByIdDesc(Long applicationId);
 Optional<SupervisedBrowserSession> findFirstByApplicationIdAndPreparationSessionIdOrderByIdDesc(Long applicationId,Long preparationSessionId);
}
