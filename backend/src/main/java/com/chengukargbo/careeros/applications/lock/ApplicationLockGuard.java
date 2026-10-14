package com.chengukargbo.careeros.applications.lock;
import org.springframework.stereotype.Service;import com.chengukargbo.careeros.common.exception.BusinessValidationException;
@Service public class ApplicationLockGuard {private final ApplicationLockRepository locks;public ApplicationLockGuard(ApplicationLockRepository locks){this.locks=locks;}
 private org.springframework.jdbc.core.JdbcTemplate jdbc;
 @org.springframework.beans.factory.annotation.Autowired void jdbc(org.springframework.jdbc.core.JdbcTemplate value){jdbc=value;}
 public ApplicationLockState state(Long applicationId){return locks.findByApplicationId(applicationId).map(ApplicationLock::getState).orElse(ApplicationLockState.NOT_SUBMITTED);}
 public void requireLiveInteraction(Long applicationId){ApplicationLockState state=state(applicationId);if(!state.allowsLiveInteraction())throw new BusinessValidationException("Application lock "+state+" prevents live preparation interaction");}
 public void requireMaterialChange(Long applicationId){ApplicationLockState state=state(applicationId);if(!state.allowsLiveInteraction())throw new BusinessValidationException("Application lock "+state+" prevents changing the selected resume");if(jdbc!=null&&Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from provider_upload_operations where application_id=? and state in ('AUTHORIZED','DISPATCHED','RUNNING','UPLOAD_ATTEMPTED','INDETERMINATE'))",Boolean.class,applicationId)))throw new BusinessValidationException("Wait until the employer upload operation has been reconciled before replacing a selected document.");}
}
