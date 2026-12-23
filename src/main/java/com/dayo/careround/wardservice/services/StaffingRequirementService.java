package com.dayo.careround.wardservice.services;

import com.dayo.careround.wardservice.data.models.StaffingRequirement;
import com.dayo.careround.wardservice.data.models.enums.AttendanceStatus;
import com.dayo.careround.wardservice.data.models.enums.StaffingRole;
import com.dayo.careround.wardservice.data.models.enums.StaffingScope;
import com.dayo.careround.wardservice.data.repositories.AttendanceRepository;
import com.dayo.careround.wardservice.data.repositories.ShiftDefinitionRepository;
import com.dayo.careround.wardservice.data.repositories.StaffingRequirementRepository;
import com.dayo.careround.wardservice.dto.request.CreateStaffingRequirementRequest;
import com.dayo.careround.wardservice.dto.response.EffectiveStaffingResponse;
import com.dayo.careround.wardservice.dto.response.StaffingRequirementResponse;
import com.dayo.careround.wardservice.exception.DuplicateStaffingRequirementException;
import com.dayo.careround.wardservice.exception.InvalidStaffingRequirementException;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class StaffingRequirementService {

    private final StaffingRequirementRepository staffingRequirementRepository;
    private final ShiftDefinitionRepository shiftDefinitionRepository;
    private final AttendanceRepository attendanceRepository;
    private final PatientCensusClient patientCensusClient;

    @Transactional
    public StaffingRequirementResponse create(CreateStaffingRequirementRequest request) {
        if (request.scope() == StaffingScope.WARD_OVERRIDE && request.wardId() == null) {
            throw new InvalidStaffingRequirementException("wardId is required for a WARD_OVERRIDE requirement");
        }
        if (request.scope() == StaffingScope.HOSPITAL_DEFAULT && request.wardId() != null) {
            throw new InvalidStaffingRequirementException("wardId must be null for a HOSPITAL_DEFAULT requirement");
        }

        // Same scope, ward, role and shift is the same rule, also when the ratio or floor differs.
        staffingRequirementRepository.lockForCreate();
        if (!find(request.scope(), request.wardId(), request.role(), request.shiftId()).isEmpty()) {
            throw new DuplicateStaffingRequirementException("A staffing requirement for this scope, ward, role and shift already exists");
        }

        StaffingRequirement requirement = new StaffingRequirement();
        requirement.setScope(request.scope());
        requirement.setWardId(request.wardId());
        requirement.setRole(request.role());
        requirement.setShift(shiftDefinitionRepository.findById(request.shiftId())
                .orElseThrow(() -> new InvalidStaffingRequirementException("No shift with that id")));
        requirement.setRatio(request.ratio());
        requirement.setFloor(request.floor());

        staffingRequirementRepository.save(requirement);
        return toResponse(requirement);
    }

    public List<StaffingRequirementResponse> list() {
        return staffingRequirementRepository.findAllWithShift().stream().map(this::toResponse).toList();
    }

    // The ward's own rule, or else the hospital default. If duplicates exist anyway, the safest one counts: the most staff.
    public int requiredStaff(UUID wardId, StaffingRole role, UUID shiftId, int census) {
        List<StaffingRequirement> rules = find(StaffingScope.WARD_OVERRIDE, wardId, role, shiftId);
        if (rules.isEmpty()) rules = find(StaffingScope.HOSPITAL_DEFAULT, null, role, shiftId);
        if (rules.isEmpty()) {
            throw new InvalidStaffingRequirementException("No staffing requirement configured for role=" + role + ", shift=" + shiftId);
        }
        if (rules.size() > 1) {
            log.warn("{} duplicate {} staffing requirements for ward {}, role {}, shift {}: using the highest result",
                    rules.size(), rules.get(0).getScope(), wardId, role, shiftId);
        }
        return rules.stream().mapToInt(rule -> required(rule, census)).max().getAsInt();
    }

    // A ratio below 1 cannot be created through the API; if a row has one, only its floor counts.
    private static int required(StaffingRequirement rule, int census) {
        int byRatio = rule.getRatio() < 1 ? 0 : (int) Math.ceil((double) census / rule.getRatio());
        return Math.max(rule.getFloor(), byRatio);
    }

    private List<StaffingRequirement> find(StaffingScope scope, UUID wardId, StaffingRole role, UUID shiftId) {
        return scope == StaffingScope.WARD_OVERRIDE
                ? staffingRequirementRepository.findByScopeAndWardIdAndRoleAndShiftId(scope, wardId, role, shiftId)
                : staffingRequirementRepository.findByScopeAndRoleAndShiftId(scope, role, shiftId);
    }

    public EffectiveStaffingResponse getEffectiveStaffing(UUID wardId, StaffingRole role, UUID shiftId) {
        int census = patientCensusClient.getAdmittedCount(wardId);
        int effectiveRequired = requiredStaff(wardId, role, shiftId, census);

        int currentlyPresent = attendanceRepository
                .findByWardIdAndStaffRoleAndStatus(wardId, role, AttendanceStatus.CLOCKED_IN)
                .size();

        return new EffectiveStaffingResponse(census, effectiveRequired, currentlyPresent,
                currentlyPresent >= effectiveRequired);
    }

    private StaffingRequirementResponse toResponse(StaffingRequirement requirement) {
        return new StaffingRequirementResponse(
                requirement.getId(), requirement.getScope(), requirement.getWardId(),
                requirement.getRole(), requirement.getShift().getName(),
                requirement.getRatio(), requirement.getFloor(), requirement.getShift().getId()
        );
    }
}