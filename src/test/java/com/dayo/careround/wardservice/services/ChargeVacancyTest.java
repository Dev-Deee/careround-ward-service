package com.dayo.careround.wardservice.services;

import com.dayo.careround.wardservice.data.models.Attendance;
import com.dayo.careround.wardservice.data.models.ChargeAssignment;
import com.dayo.careround.wardservice.data.models.ChargeSuccessionWindow;
import com.dayo.careround.wardservice.data.models.enums.*;
import com.dayo.careround.wardservice.data.repositories.*;
import com.dayo.careround.wardservice.exception.NoEligibleNurseException;
import com.dayo.careround.wardservice.exception.SuccessionWindowNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

/** Who sees that nobody is in charge, and that charge is claimed once. */
class ChargeVacancyTest {

    private final ChargeSuccessionWindowRepository windows = mock(ChargeSuccessionWindowRepository.class);
    private final ChargeAssignmentRepository charge = mock(ChargeAssignmentRepository.class);
    private final AttendanceRepository attendance = mock(AttendanceRepository.class);
    private final NurseSeniorityClient seniority = mock(NurseSeniorityClient.class);
    private final ChargeSuccessionService service = new ChargeSuccessionService(windows, charge, attendance, mock(AuditLogService.class), seniority);
    private final UUID ward = UUID.randomUUID(), nurse = UUID.randomUUID();
    private final ChargeSuccessionWindow window = new ChargeSuccessionWindow();

    @BeforeEach
    void setUp() {
        window.setWardId(ward);
        window.setVacatedNurseId(UUID.randomUUID());
        window.setOpenedAt(Instant.now());
        window.setClaimDeadline(Instant.now().plusSeconds(600));
        window.setStatus(SuccessionStatus.OPEN);
        when(windows.findByWardIdAndStatus(ward, SuccessionStatus.OPEN))
                .thenAnswer(i -> window.getStatus() == SuccessionStatus.OPEN ? Optional.of(window) : Optional.empty());
        present(nurse, ward, StaffingRole.NURSE);
    }

    private void present(UUID who, UUID where, StaffingRole role) {
        Attendance a = new Attendance();
        a.setStaffId(who);
        a.setWardId(where);
        a.setStaffRole(role);
        when(attendance.findByStaffIdAndStatus(who, AttendanceStatus.CLOCKED_IN)).thenReturn(Optional.of(a));
    }

    @Test
    void aNurseOnTheWardSeesUntilWhenChargeCanBeClaimed() {
        var open = service.vacancy(ward, nurse);
        assertThat(open.open()).isTrue();
        assertThat(open.claimBy()).isEqualTo(window.getClaimDeadline());
        service.claim(ward, nurse);
        assertThat(service.vacancy(ward, nurse).open()).isFalse();
        assertThat(service.vacancy(ward, nurse).claimBy()).isNull();
    }

    @Test
    void nobodyElseSeesIt() {
        UUID absent = UUID.randomUUID(), doctor = UUID.randomUUID(), elsewhere = UUID.randomUUID();
        present(doctor, ward, StaffingRole.DOCTOR);
        present(elsewhere, UUID.randomUUID(), StaffingRole.NURSE);
        for (UUID who : List.of(absent, doctor, elsewhere)) {
            assertThatThrownBy(() -> service.vacancy(ward, who)).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> service.claim(ward, who)).isInstanceOf(NoEligibleNurseException.class);
        }
        verify(charge, never()).save(any());
    }

    @Test
    void theSecondClaimFindsNothingAndTheWardIsLockedFirst() {
        service.claim(ward, nurse);
        UUID second = UUID.randomUUID();
        present(second, ward, StaffingRole.NURSE);
        assertThatThrownBy(() -> service.claim(ward, second)).isInstanceOf(SuccessionWindowNotFoundException.class);
        var order = inOrder(charge, windows);
        order.verify(charge).lockWard(ward);
        order.verify(windows).findByWardIdAndStatus(ward, SuccessionStatus.OPEN);
        verify(charge, times(1)).save(argThat((ChargeAssignment a) -> a.getStatus() == ChargeAssignmentStatus.ACTIVE));
    }

    @Test
    void anExpiredWindowThatWasClosedMeanwhileAssignsNobody() {
        window.setClaimDeadline(Instant.now().minusSeconds(1));
        when(windows.findByStatusAndClaimDeadlineBefore(any(), any())).thenReturn(List.of(window));
        doAnswer(i -> { service.closeWindow(ward, nurse); return 1; }).when(charge).lockWard(ward); // given to someone while this waited
        service.resolveExpiredWindows();
        verifyNoInteractions(seniority);
        verify(charge, never()).save(any());
        assertThat(window.getClaimedByNurseId()).isEqualTo(nurse);
    }
}
