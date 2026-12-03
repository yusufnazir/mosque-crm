package com.mosque.crm.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.mosque.crm.entity.PersonChangeRequest;

@Repository
public interface PersonChangeRequestRepository extends JpaRepository<PersonChangeRequest, Long> {

    List<PersonChangeRequest> findAllByOrderBySubmittedAtDesc();

    List<PersonChangeRequest> findByStatusOrderBySubmittedAtDesc(String status);

    List<PersonChangeRequest> findByPersonIdOrderBySubmittedAtDesc(Long personId);

    Optional<PersonChangeRequest> findFirstByPersonIdAndStatusOrderBySubmittedAtDesc(Long personId, String status);

    long countByStatus(String status);

    boolean existsByPersonIdAndStatus(Long personId, String status);
}
