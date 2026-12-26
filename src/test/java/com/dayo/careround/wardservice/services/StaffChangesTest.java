package com.dayo.careround.wardservice.services;

import com.dayo.careround.wardservice.data.models.*;
import com.dayo.careround.wardservice.data.models.enums.*;
import com.dayo.careround.wardservice.data.repositories.*;
import com.dayo.careround.wardservice.dto.request.GrantChargeAssignmentRequest;
import com.dayo.careround.wardservice.exception.NoEligibleNurseException;
import com.dayo.careround.wardservice.grpc.StaffAccountClient;
import com.dayo.careround.wardservice.security.CareRoundPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Who an admin may put in charge, and what happens on the ward when an account is switched off. */
class StaffChangesTest {

    private final ChargeAssignmentRepository charge = mock(ChargeAssignmentRepository.class);
    private final ShiftDefinitionRepository shifts = mock(ShiftDefinitionRepository.class);
    private final WardRepository wards = mock(WardRepository.class);
    private final AttendanceRepository attendance = mock(AttendanceRepository.class);
    private final AuditLogService audit = mock(AuditLogService.class);
    private final ChargeSuccessionService succession = mock(ChargeSuccessionService.class);
    private final StaffAccountClient accounts = mock(StaffAccountClient.class);
    private final ChargeAssignmentService service = new ChargeAssignmentService(charge, shifts, wards, attendance, audit, succession, accounts);
    private final AttendanceService attendanceService = new AttendanceService(attendance, mock(CoverageGateService.class), charge,
            mock(HandoverService.class), audit, mock(ShiftResolutionService.class), succession);
    private final UUID ward = UUID.randomUUID(), nurse = UUID.randomUUID(), shift = UUID.randomUUID();
    private final CareRoundPrincipal admin = new CareRoundPrincipal(UUID.randomUUID(), "ADMIN", null, null);

    @BeforeEach
    void setUp() {
        when(wards.findByPublicId(ward)).thenReturn(Optional.of(new Ward()));
        ShiftDefinition s = new ShiftDefinition();
        s.setName("Morning");
        when(shifts.findById(shift)).thenReturn(Optional.of(s));
    }

    @Test
    void anAdminGivesChargeOnlyToAnActiveNurseOfThatWard() {
        var request = new GrantChargeAssignmentRequest(ward, nurse, shift);
        assertThatThrownBy(() -> service.grant(admin, true, request)).isInstanceOf(NoEligibleNurseException.class);
        verify(charge, never()).save(any());
        when(accounts.isActiveNurseOf(nurse, ward)).thenReturn(true);
        assertThat(service.grant(admin, true, request).nurseId()).isEqualTo(nurse);
        verify(charge, times(2)).lockWard(ward);
        verify(succession).closeWindow(ward, nurse);
    }

    @Test
    void switchingOffClocksOutButNeverTheChargeNurse() {
        Attendance present = new Attendance();
        present.setWardId(ward);
        present.setStatus(AttendanceStatus.CLOCKED_IN);
        when(attendance.findByStaffIdAndStatus(nurse, AttendanceStatus.CLOCKED_IN)).thenReturn(Optional.of(present));
        ChargeAssignment held = new ChargeAssignment();
        held.setWardId(ward);
        when(charge.findByNurseIdAndStatus(nurse, ChargeAssignmentStatus.ACTIVE)).thenReturn(List.of(held));
        assertThat(attendanceService.endDuty(nurse, admin.userId(), false)).containsExactly(ward);
        assertThat(present.getStatus()).isEqualTo(AttendanceStatus.CLOCKED_IN);
        verifyNoInteractions(audit);

        when(charge.findByNurseIdAndStatus(nurse, ChargeAssignmentStatus.ACTIVE)).thenReturn(List.of());
        assertThat(attendanceService.endDuty(nurse, admin.userId(), false)).isEmpty();
        assertThat(present.getStatus()).isEqualTo(AttendanceStatus.CLOCKED_OUT);
        verify(audit).log(eq(admin.userId()), eq("ADMIN"), eq("ACCOUNT_SWITCHED_OFF"), any(), eq(nurse), eq(ward), any());
    }
}
