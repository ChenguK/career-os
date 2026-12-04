package com.chengukargbo.careeros.companies;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CompanyRepository extends JpaRepository<Company, Long> {

    List<Company> findByNameContainingIgnoreCaseOrderByNameAsc(String name);

    Optional<Company> findFirstByNameIgnoreCase(String name);
}
