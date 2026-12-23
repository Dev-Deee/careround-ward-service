package com.dayo.careround.wardservice.data.repositories;

import com.dayo.careround.wardservice.data.models.StaffingRequirement;
import com.dayo.careround.wardservice.data.models.enums.StaffingRole;
import com.dayo.careround.wardservice.data.models.enums.StaffingScope;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface StaffingRequirementRepository extends JpaRepository<StaffingRequirement, UUID> {

    // Lists, not single results: nothing in the database stops duplicates until the unique index exists.
    List<StaffingRequirement> findByScopeAndWardIdAndRoleAndShiftId(
            StaffingScope scope, UUID wardId, StaffingRole role, UUID shiftId);

    List<StaffingRequirement> findByScopeAndRoleAndShiftId(
            StaffingScope scope, StaffingRole role, UUID shiftId);

    // Serialises creates, so two identical requests at once cannot both find no duplicate. Released at commit.
    @Query(value = "select 1 from (select pg_advisory_xact_lock(hashtextextended('staffing-requirements', 0))) l", nativeQuery = true)
    Integer lockForCreate();

    @Query("select r from StaffingRequirement r join fetch r.shift s order by r.scope, r.wardId, s.name, r.role, r.id")
    List<StaffingRequirement> findAllWithShift();
}
