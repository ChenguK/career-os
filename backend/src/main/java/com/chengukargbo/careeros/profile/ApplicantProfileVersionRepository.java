package com.chengukargbo.careeros.profile;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ApplicantProfileVersionRepository
        extends JpaRepository<ApplicantProfileVersion, Long> {
    long countByApplicantProfileId(Long id);

    java.util.Optional<ApplicantProfileVersion>
            findFirstByApplicantProfileIdAndAuthorityHashOrderByVersionNumberDesc(
                    Long id, String hash);
}
