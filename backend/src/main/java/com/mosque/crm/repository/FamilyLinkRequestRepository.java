package com.mosque.crm.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.mosque.crm.entity.FamilyLinkRequest;

@Repository
public interface FamilyLinkRequestRepository extends JpaRepository<FamilyLinkRequest, Long> {

    List<FamilyLinkRequest> findAllByOrderBySubmittedAtDesc();

    List<FamilyLinkRequest> findByStatusOrderBySubmittedAtDesc(String status);

    List<FamilyLinkRequest> findByRequesterPersonIdOrderBySubmittedAtDesc(Long requesterPersonId);

    long countByStatus(String status);

    boolean existsByRequesterPersonIdAndStatus(Long requesterPersonId, String status);
}
