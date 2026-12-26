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
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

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
    private final ChargeSuccessionService service = new ChargeSuccessionService(windows, charge, attendance, mock(AuditLogService.class), seniority, transaction());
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

    private static TransactionTemplate transaction() {
        TransactionTemplate t = mock(TransactionTemplate.class);
        doAnswer(i -> { i.<Consumer<TransactionStatus>>getArgument(0).accept(null); return null; }).when(t).executeWithoutResult(any());
        return t;
    }

    private void expired() {
        window.setClaimDeadline(Instant.now().minusSeconds(1));
        when(windows.findByStatusAndClaimDeadlineBefore(any(), any())).thenReturn(List.of(window));
        Attendance a = attendance.findByStaffIdAndStatus(nurse, AttendanceStatus.CLOCKED_IN).orElseThrow();
        when(attendance.findByWardIdAndStaffRoleAndStatus(ward, StaffingRole.NURSE, AttendanceStatus.CLOCKED_IN)).thenReturn(List.of(a));
        when(seniority.getMostSeniorNurseId(any())).thenReturn(nurse);
    }

    private void holds(UUID who) {
        ChargeAssignment a = new ChargeAssignment();
        a.setWardId(ward);
        a.setNurseId(who);
        a.setStatus(ChargeAssignmentStatus.ACTIVE);
        when(charge.findByWardIdAndStatus(ward, ChargeAssignmentStatus.ACTIVE)).thenReturn(Optional.of(a));
    }

    @Test
    void anExpiredWindowThatWasClosedMeanwhileAssignsNobody() {
        expired();
        doAnswer(i -> { service.closeWindow(ward, nurse); return 1; }).when(charge).lockWard(ward); // given to someone while this waited
        service.resolveExpiredWindows();
        verify(charge, never()).save(any());
        assertThat(window.getClaimedByNurseId()).isEqualTo(nurse);
    }

    @Test
    void anExpiredWindowPassesChargeOnAndAsksBeforeItLocks() {
        expired();
        holds(window.getVacatedNurseId());
        service.resolveExpiredWindows();
        verify(charge).save(argThat((ChargeAssignment a) -> a.getStatus() == ChargeAssignmentStatus.ACTIVE && nurse.equals(a.getNurseId())));
        var order = inOrder(seniority, attendance, charge);
        order.verify(seniority).getMostSeniorNurseId(any());
        order.verify(attendance).lockStaff(nurse);
        order.verify(charge).lockWard(ward);
    }

    @Test
    void chargeIsNeverTakenFromAnyoneWhoIsHere() {
        expired();
        UUID holder = UUID.randomUUID();
        present(holder, ward, StaffingRole.NURSE);
        holds(holder);
        service.resolveExpiredWindows();
        verify(charge, never()).save(any());
        assertThat(window.getStatus()).isEqualTo(SuccessionStatus.CLAIMED);

        service.openSuccessionWindow(ward, null, holder);                      // clocked in since it was noticed
        service.openSuccessionWindow(ward, null, UUID.randomUUID());           // no longer the holder
        verify(windows, never()).save(argThat(w -> w != window));
        UUID gone = UUID.randomUUID();
        holds(gone);
        service.openSuccessionWindow(ward, null, gone);
        verify(windows).save(argThat(w -> w != window && gone.equals(w.getVacatedNurseId())));
    }

    @Test
    void oneWardThatFailsDoesNotStopTheOthers() {
        expired();
        UUID bad = UUID.randomUUID();
        ChargeSuccessionWindow broken = new ChargeSuccessionWindow();
        broken.setWardId(bad);
        when(windows.findByStatusAndClaimDeadlineBefore(any(), any())).thenReturn(List.of(broken, window));
        when(attendance.findByWardIdAndStaffRoleAndStatus(bad, StaffingRole.NURSE, AttendanceStatus.CLOCKED_IN)).thenThrow(new IllegalStateException("away"));
        service.resolveExpiredWindows();
        assertThat(window.getStatus()).isEqualTo(SuccessionStatus.AUTO_ASSIGNED);
    }
}
