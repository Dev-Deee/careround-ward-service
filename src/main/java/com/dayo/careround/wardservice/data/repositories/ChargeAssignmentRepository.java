package com.dayo.careround.wardservice.data.repositories;

import java.util.List;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import com.dayo.careround.wardservice.data.models.ChargeAssignment;
import com.dayo.careround.wardservice.data.models.enums.ChargeAssignmentStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ChargeAssignmentRepository extends JpaRepository<ChargeAssignment, UUID> {

    Optional<ChargeAssignment> findByWardIdAndStatus(UUID wardId, ChargeAssignmentStatus status);

    List<ChargeAssignment> findByNurseIdAndStatus(UUID nurseId, ChargeAssignmentStatus status);

    // Changes of charge on one ward run one at a time: two at once would both become ACTIVE. Taken before anything is read,
    // released at commit.
    @Query(value = "select 1 from (select pg_advisory_xact_lock(hashtextextended('charge:' || cast(:wardId as text), 0))) l", nativeQuery = true)
    Integer lockWard(@Param("wardId") UUID wardId);
}