package com.dayo.careround.wardservice;

import com.dayo.careround.wardservice.data.models.Attendance;
import com.dayo.careround.wardservice.data.models.ChargeAssignment;
import com.dayo.careround.wardservice.data.models.Handover;
import com.dayo.careround.wardservice.data.models.ShiftDefinition;
import com.dayo.careround.wardservice.data.models.enums.*;
import com.dayo.careround.wardservice.data.repositories.*;
import com.dayo.careround.wardservice.exception.ClockOutBlockedException;
import com.dayo.careround.wardservice.security.CareRoundPrincipal;
import com.dayo.careround.wardservice.services.AttendanceService;
import com.dayo.careround.wardservice.services.ChargeSuccessionService;
import com.dayo.careround.wardservice.services.ChargeVacancyDetectionService;
import com.dayo.careround.wardservice.services.CoverageGateService;
import com.dayo.careround.wardservice.services.ShiftResolutionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/** The real database: clocking in and out, and what an old handover is worth. */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "CI", matches = "true") // migrates and writes rows: only where the database is thrown away
class WardServiceApplicationTests {

    @Autowired private AttendanceService service;
    @Autowired private AttendanceRepository attendance;
    @Autowired private ChargeAssignmentRepository charge;
    @Autowired private HandoverRepository handovers;
    @Autowired private ChargeSuccessionWindowRepository windows;
    @Autowired private ShiftDefinitionRepository shifts;
    @Autowired private ChargeSuccessionService succession;
    @Autowired private ChargeVacancyDetectionService detection;
    @MockitoBean private CoverageGateService coverage;
    @MockitoBean private ShiftResolutionService currentShift;

    private final UUID ward = UUID.randomUUID(), nurse = UUID.randomUUID();
    private ShiftDefinition morning, night;

    @Test
    void contextLoads() {
    }

    @BeforeEach
    void setUp() {
        morning = shift("Test morning", 7, 19);
        night = shift("Test night", 19, 7);
        when(currentShift.resolveCurrentShift()).thenReturn(morning);
    }

    private ShiftDefinition shift(String name, int from, int to) {
        ShiftDefinition s = new ShiftDefinition();
        s.setName(name + " " + UUID.randomUUID());
        s.setStartTime(LocalTime.of(from, 0));
        s.setEndTime(LocalTime.of(to, 0));
        return shifts.saveAndFlush(s);
    }

    private CareRoundPrincipal who(UUID id) {
        return new CareRoundPrincipal(id, "NURSE", "STAFF_NURSE", ward);
    }

    private void inCharge(UUID who, ShiftDefinition shift, Instant since) {
        ChargeAssignment a = new ChargeAssignment();
        a.setWardId(ward);
        a.setNurseId(who);
        a.setShift(shift);
        a.setStatus(ChargeAssignmentStatus.ACTIVE);
        a.setGrantedBy(who);
        a.setGrantedAt(since);
        charge.saveAndFlush(a);
    }

    private void signedOff(Instant when) {
        Handover h = new Handover();
        h.setWardId(ward);
        h.setOutgoingChargeNurseId(nurse);
        h.setIncomingChargeNurseId(UUID.randomUUID());
        h.setOutgoingShift(morning);
        h.setIncomingShift(night);
        h.setStatus(HandoverStatus.HANDED_OVER);
        h.setInitiatedAt(when);
        h.setSignedOffAt(when);
        handovers.saveAndFlush(h);
    }

    @Test
    void onlyAHandoverOfThisTimeInChargeLetsTheChargeNurseLeave() {
        service.clockIn(who(nurse), null);
        assertThat(service.mine(nurse)).isPresent();
        Instant since = Instant.now().minusSeconds(3600);
        inCharge(nurse, morning, since);
        signedOff(since.minusSeconds(8 * 86_400)); // last week, twice
        signedOff(since.minusSeconds(7 * 86_400));
        assertThatThrownBy(() -> service.clockOut(nurse)).isInstanceOf(ClockOutBlockedException.class);
        signedOff(Instant.now());
        assertThatCode(() -> service.clockOut(nurse)).doesNotThrowAnyException();
        assertThat(service.mine(nurse)).isEmpty();
    }

    @Test
    void aChargeNurseWhoWentHomeIsMissedInTheNextShiftTooAndIsLateButHere() {
        inCharge(nurse, night, Instant.now().minusSeconds(60)); // given in advance: not missing yet
        detection.checkForVacancies();
        assertThat(windows.findByWardIdAndStatus(ward, SuccessionStatus.OPEN)).isEmpty();

        Attendance gone = new Attendance();
        gone.setStaffId(nurse);
        gone.setWardId(ward);
        gone.setStaffRole(StaffingRole.NURSE);
        gone.setShift(night);
        gone.setClockInAt(Instant.now().minusSeconds(50));
        gone.setClockOutAt(Instant.now());
        gone.setStatus(AttendanceStatus.CLOCKED_OUT);
        attendance.saveAndFlush(gone);
        detection.checkForVacancies();
        assertThat(windows.findByWardIdAndStatus(ward, SuccessionStatus.OPEN)).isPresent();

        service.clockIn(who(nurse), null);
        assertThat(windows.findByWardIdAndStatus(ward, SuccessionStatus.OPEN)).isEmpty();
        succession.openSuccessionWindow(ward, morning, nurse); // noticed before, written after
        assertThat(windows.findByWardIdAndStatus(ward, SuccessionStatus.OPEN)).isEmpty();
    }
}
