package com.dayo.careround.wardservice.services;

import org.springframework.security.access.AccessDeniedException;
import com.dayo.careround.wardservice.dto.response.ChargeVacancyResponse;
import com.dayo.careround.wardservice.data.models.enums.StaffingRole;
import com.dayo.careround.wardservice.data.models.Attendance;
import com.dayo.careround.wardservice.data.models.ChargeAssignment;
import com.dayo.careround.wardservice.data.models.ChargeSuccessionWindow;
import com.dayo.careround.wardservice.data.models.ShiftDefinition;
import com.dayo.careround.wardservice.data.models.enums.AttendanceStatus;
import com.dayo.careround.wardservice.data.models.enums.ChargeAssignmentStatus;
import com.dayo.careround.wardservice.data.models.enums.SuccessionStatus;
import com.dayo.careround.wardservice.data.repositories.AttendanceRepository;
import com.dayo.careround.wardservice.data.repositories.ChargeAssignmentRepository;
import com.dayo.careround.wardservice.data.repositories.ChargeSuccessionWindowRepository;
import com.dayo.careround.wardservice.exception.NoEligibleNurseException;
import com.dayo.careround.wardservice.exception.SuccessionWindowNotFoundException;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChargeSuccessionService {

    private static final Duration CLAIM_WINDOW = Duration.ofMinutes(15);

    private final ChargeSuccessionWindowRepository successionWindowRepository;
    private final ChargeAssignmentRepository chargeAssignmentRepository;
    private final AttendanceRepository attendanceRepository;
    private final AuditLogService auditLogService;
    private final NurseSeniorityClient nurseSeniorityClient;

    /**
     * Called when the system detects the active charge nurse never clocked in
     * for their shift (e.g. by a scheduled check at shift start).
     */
    @Transactional
    public void openSuccessionWindow(UUID wardId, ShiftDefinition shift, UUID vacatedNurseId) {
        boolean alreadyOpen = successionWindowRepository
                .findByWardIdAndStatus(wardId, SuccessionStatus.OPEN).isPresent();
        if (alreadyOpen) return;

        ChargeSuccessionWindow window = new ChargeSuccessionWindow();
        window.setWardId(wardId);
        window.setShift(shift);
        window.setVacatedNurseId(vacatedNurseId);
        window.setOpenedAt(Instant.now());
        window.setClaimDeadline(Instant.now().plus(CLAIM_WINDOW));
        window.setStatus(SuccessionStatus.OPEN);

        successionWindowRepository.save(window);
        log.warn("Charge succession window opened for ward {} — nurse {} did not clock in", wardId, vacatedNurseId);
    }

    /**
     * A nurse actively claims charge before the window times out.
     */
    @Transactional
    public void claim(UUID wardId, UUID claimingNurseId) {
        chargeAssignmentRepository.lockWard(wardId); // two nurses tapping at once: the second finds nothing to claim
        ChargeSuccessionWindow window = successionWindowRepository
                .findByWardIdAndStatus(wardId, SuccessionStatus.OPEN)
                .orElseThrow(() -> new SuccessionWindowNotFoundException("No open succession window for this ward"));

        if (!isClockedInNurse(wardId, claimingNurseId)) {
            throw new NoEligibleNurseException("Only a nurse currently clocked in on this ward may claim charge");
        }

        window.setStatus(SuccessionStatus.CLAIMED);
        window.setClaimedByNurseId(claimingNurseId);
        successionWindowRepository.save(window);

        grantCharge(wardId, window.getShift(), claimingNurseId, claimingNurseId);

        auditLogService.log(claimingNurseId, "NURSE", "CHARGE_CLAIMED",
                "ChargeSuccessionWindow", window.getId(), wardId,
                "Nurse claimed vacant charge assignment");
    }

    /**
     * Scheduled sweep — auto-assigns any window whose claim deadline has passed unclaimed.
     */

    @Transactional
    public void resolveExpiredWindows() {
        List<ChargeSuccessionWindow> expired = successionWindowRepository
                .findByStatusAndClaimDeadlineBefore(SuccessionStatus.OPEN, Instant.now());

        for (ChargeSuccessionWindow found : expired) {
            chargeAssignmentRepository.lockWard(found.getWardId());
            ChargeSuccessionWindow window = successionWindowRepository.findByWardIdAndStatus(found.getWardId(), SuccessionStatus.OPEN).orElse(null);
            if (window == null || window.getClaimDeadline().isAfter(Instant.now())) continue; // claimed or closed while this waited
            List<Attendance> eligible = attendanceRepository
                    .findByWardIdAndStaffRoleAndStatus(window.getWardId(),
                            com.dayo.careround.wardservice.data.models.enums.StaffingRole.NURSE,
                            AttendanceStatus.CLOCKED_IN);

            if (eligible.isEmpty()) {
                log.error("Charge succession window for ward {} expired with NO eligible nurses clocked in — " +
                        "ward has no charge coverage, requires immediate admin intervention", window.getWardId());
                continue;
            }

            UUID mostSeniorNurseId = nurseSeniorityClient.getMostSeniorNurseId(eligible);

            window.setStatus(SuccessionStatus.AUTO_ASSIGNED);
            window.setClaimedByNurseId(mostSeniorNurseId);
            successionWindowRepository.save(window);

            grantCharge(window.getWardId(), window.getShift(), mostSeniorNurseId, null);

            auditLogService.log(mostSeniorNurseId, "SYSTEM", "CHARGE_AUTO_ASSIGNED",
                    "ChargeSuccessionWindow", window.getId(), window.getWardId(),
                    "Auto-assigned after claim window expired unclaimed — resolved via grade+clock-in tie-break");
        }
    }

    /** For a nurse clocked in on the ward: is charge open to claim, and until when. */
    @Transactional
    public ChargeVacancyResponse vacancy(UUID wardId, UUID nurseId) {
        if (!isClockedInNurse(wardId, nurseId)) {
            throw new AccessDeniedException("Only a nurse clocked in on this ward can see this");
        }
        return successionWindowRepository.findByWardIdAndStatus(wardId, SuccessionStatus.OPEN)
                .map(w -> new ChargeVacancyResponse(wardId, true, w.getOpenedAt(), w.getClaimDeadline(), w.getVacatedNurseId()))
                .orElseGet(() -> new ChargeVacancyResponse(wardId, false, null, null, null));
    }

    /**
     * The ward has a charge nurse again without a claim: charge was given to someone, or the missing nurse clocked in.
     * Otherwise the window would still pass charge on when it runs out. Call it with the ward locked.
     */
    @Transactional
    public void closeWindow(UUID wardId, UUID chargeNurseId) {
        successionWindowRepository.findByWardIdAndStatus(wardId, SuccessionStatus.OPEN).ifPresent(window -> {
            window.setStatus(SuccessionStatus.CLAIMED);
            window.setClaimedByNurseId(chargeNurseId);
            successionWindowRepository.save(window);
        });
    }

    private boolean isClockedInNurse(UUID wardId, UUID nurseId) {
        return attendanceRepository.findByStaffIdAndStatus(nurseId, AttendanceStatus.CLOCKED_IN)
                .filter(a -> a.getWardId().equals(wardId) && a.getStaffRole() == StaffingRole.NURSE)
                .isPresent();
    }

    private void grantCharge(UUID wardId, ShiftDefinition shift, UUID nurseId, UUID grantedBy) {
        chargeAssignmentRepository.findByWardIdAndStatus(wardId, ChargeAssignmentStatus.ACTIVE)
                .ifPresent(existing -> {
                    existing.setStatus(ChargeAssignmentStatus.TRANSFERRED);
                    existing.setExpiresAt(Instant.now());
                    chargeAssignmentRepository.save(existing);
                });

        ChargeAssignment assignment = new ChargeAssignment();
        assignment.setWardId(wardId);
        assignment.setNurseId(nurseId);
        assignment.setShift(shift);
        assignment.setStatus(ChargeAssignmentStatus.ACTIVE);
        assignment.setGrantedBy(grantedBy != null ? grantedBy : nurseId);
        assignment.setGrantedAt(Instant.now());
        chargeAssignmentRepository.save(assignment);
    }
}