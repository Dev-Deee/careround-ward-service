package com.dayo.careround.wardservice.services;

import com.dayo.careround.wardservice.data.models.ShiftDefinition;
import com.dayo.careround.wardservice.data.models.StaffingRequirement;
import com.dayo.careround.wardservice.data.models.enums.StaffingRole;
import com.dayo.careround.wardservice.data.models.enums.StaffingScope;
import com.dayo.careround.wardservice.data.repositories.AttendanceRepository;
import com.dayo.careround.wardservice.data.repositories.ShiftDefinitionRepository;
import com.dayo.careround.wardservice.data.repositories.StaffingRequirementRepository;
import com.dayo.careround.wardservice.dto.request.CreateStaffingRequirementRequest;
import com.dayo.careround.wardservice.exception.DuplicateStaffingRequirementException;
import com.dayo.careround.wardservice.exception.NoActiveShiftException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(OutputCaptureExtension.class)
class StaffingRequirementServiceTest {

    private final StaffingRequirementRepository rules = mock(StaffingRequirementRepository.class);
    private final ShiftDefinitionRepository shifts = mock(ShiftDefinitionRepository.class);
    private final AttendanceRepository attendance = mock(AttendanceRepository.class);
    private final PatientCensusClient census = mock(PatientCensusClient.class);
    private final StaffingRequirementService service = new StaffingRequirementService(rules, shifts, attendance, census);
    private final UUID ward = UUID.randomUUID(), shift = UUID.randomUUID();

    private static StaffingRequirement rule(int ratio, int floor) {
        StaffingRequirement r = new StaffingRequirement();
        r.setScope(StaffingScope.WARD_OVERRIDE);
        r.setRatio(ratio);
        r.setFloor(floor);
        return r;
    }

    private void overrides(StaffingRequirement... found) {
        when(rules.findByScopeAndWardIdAndRoleAndShiftId(StaffingScope.WARD_OVERRIDE, ward, StaffingRole.NURSE, shift)).thenReturn(List.of(found));
    }

    private void defaults(StaffingRequirement... found) {
        when(rules.findByScopeAndRoleAndShiftId(StaffingScope.HOSPITAL_DEFAULT, StaffingRole.NURSE, shift)).thenReturn(List.of(found));
    }

    @Test
    void aDuplicateIsRefusedEvenWithAnotherRatioAndTheCheckIsMadeUnderTheLock() {
        overrides(rule(4, 2));
        assertThatThrownBy(() -> service.create(new CreateStaffingRequirementRequest(StaffingScope.WARD_OVERRIDE, ward, StaffingRole.NURSE, shift, 9, 9)))
                .isInstanceOf(DuplicateStaffingRequirementException.class);
        defaults(rule(4, 2));
        assertThatThrownBy(() -> service.create(new CreateStaffingRequirementRequest(StaffingScope.HOSPITAL_DEFAULT, null, StaffingRole.NURSE, shift, 9, 9)))
                .isInstanceOf(DuplicateStaffingRequirementException.class);
        verify(rules, never()).save(any());
        var order = inOrder(rules);
        order.verify(rules).lockForCreate();
        order.verify(rules).findByScopeAndWardIdAndRoleAndShiftId(any(), any(), any(), any());
    }

    @Test
    void aWardOverrideNextToAHospitalDefaultIsNoDuplicate() {
        defaults(rule(4, 2));
        when(shifts.findById(shift)).thenReturn(Optional.of(new ShiftDefinition()));
        service.create(new CreateStaffingRequirementRequest(StaffingScope.WARD_OVERRIDE, ward, StaffingRole.NURSE, shift, 4, 2));
        verify(rules).save(any());
    }

    @Test
    void duplicatesInTheDataUseTheHighestResultAndWarn(CapturedOutput output) {
        overrides(rule(10, 1), rule(2, 1), rule(5, 3));
        when(census.getAdmittedCount(ward)).thenReturn(11);
        assertThat(service.getEffectiveStaffing(ward, StaffingRole.NURSE, shift).effectiveRequired()).isEqualTo(6);
        assertThat(output).contains("3 duplicate WARD_OVERRIDE staffing requirements");
    }

    @Test
    void aSingleRuleAFallbackAndABadRatioStillAnswer(CapturedOutput output) {
        overrides(rule(4, 2));
        assertThat(service.requiredStaff(ward, StaffingRole.NURSE, shift, 9)).isEqualTo(3);
        overrides();
        defaults(rule(0, 2));
        assertThat(service.requiredStaff(ward, StaffingRole.NURSE, shift, 9)).isEqualTo(2);
        assertThat(output).doesNotContain("duplicate");
    }

    @Test
    void noShiftIsLoggedOnceWithoutAStackTrace(CapturedOutput output) {
        ChargeVacancyDetectionService detection = mock(ChargeVacancyDetectionService.class);
        ChargeSuccessionScheduler scheduler = new ChargeSuccessionScheduler(mock(ChargeSuccessionService.class), detection);
        doThrow(new NoActiveShiftException("No shift definition covers the current time: 03:00")).when(detection).checkForVacancies();
        for (int i = 0; i < 3; i++) scheduler.detectVacancies();
        assertThat(output.getAll().split("Not checking for charge vacancies", -1)).hasSize(2);
        assertThat(output).doesNotContain("\tat ");
        doNothing().when(detection).checkForVacancies();
        scheduler.detectVacancies();
        assertThat(output).contains("A shift covers the current time again");
    }
}
