package com.dayo.careround.wardservice.services;

import com.dayo.careround.wardservice.data.models.ShiftDefinition;
import com.dayo.careround.wardservice.data.repositories.ShiftDefinitionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Shifts follow the clock on the hospital's wall (Lagos, UTC+1), also on a server that runs in UTC. */
class ShiftResolutionServiceTest {

    private static ShiftDefinition shift(String name, int from, int to) {
        ShiftDefinition s = new ShiftDefinition();
        s.setName(name);
        s.setStartTime(LocalTime.of(from, 0));
        s.setEndTime(LocalTime.of(to, 0));
        return s;
    }

    @ParameterizedTest
    @CsvSource({"05:59,Night", "06:00,Morning", "17:59,Morning", "18:00,Night", "23:30,Night", "00:30,Night"})
    void theShiftChangesAtSevenInLagos(String utc, String expected) {
        ShiftDefinitionRepository shifts = mock(ShiftDefinitionRepository.class);
        when(shifts.findAll()).thenReturn(List.of(shift("Morning", 7, 19), shift("Night", 19, 7)));
        ShiftResolutionService service = new ShiftResolutionService(shifts);
        service.clock = Clock.fixed(Instant.parse("2026-12-26T" + utc + ":00Z"), ZoneOffset.UTC);
        assertThat(service.resolveCurrentShift().getName()).isEqualTo(expected);
    }
}
