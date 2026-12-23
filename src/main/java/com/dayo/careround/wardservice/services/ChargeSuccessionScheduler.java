package com.dayo.careround.wardservice.services;

import com.dayo.careround.wardservice.exception.NoActiveShiftException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class ChargeSuccessionScheduler {

    private final ChargeSuccessionService chargeSuccessionService;
    private final ChargeVacancyDetectionService vacancyDetectionService;
    private boolean noShift; // only this scheduled method uses it, and its runs never overlap

    @Scheduled(fixedDelay = 60000)
    public void detectVacancies() {
        try {
            vacancyDetectionService.checkForVacancies();
            if (noShift) log.info("A shift covers the current time again: checking for charge vacancies");
            noShift = false;
        } catch (NoActiveShiftException e) { // a gap in the shift definitions, not a fault: said once, not every minute
            if (!noShift) log.warn("Not checking for charge vacancies: {}", e.getMessage());
            noShift = true;
        }
    }

    @Scheduled(fixedDelay = 60000) // check every 60 seconds
    public void sweep() {
        chargeSuccessionService.resolveExpiredWindows();
    }
}