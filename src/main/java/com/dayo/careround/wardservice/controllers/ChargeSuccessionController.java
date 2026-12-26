package com.dayo.careround.wardservice.controllers;

import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.GetMapping;
import java.util.UUID;
import com.dayo.careround.wardservice.dto.response.ChargeVacancyResponse;
import com.dayo.careround.wardservice.dto.request.ClaimChargeRequest;
import com.dayo.careround.wardservice.security.CareRoundPrincipal;
import com.dayo.careround.wardservice.services.ChargeSuccessionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/charge-succession")
@RequiredArgsConstructor
public class ChargeSuccessionController {

    private final ChargeSuccessionService chargeSuccessionService;

    // For a nurse clocked in on the ward (checked in the service): whether charge is open to claim, and until when.
    @GetMapping
    @PreAuthorize("hasRole('NURSE')")
    public ResponseEntity<ChargeVacancyResponse> vacancy(@RequestParam UUID wardId, @AuthenticationPrincipal CareRoundPrincipal principal) {
        return ResponseEntity.ok(chargeSuccessionService.vacancy(wardId, principal.userId()));
    }

    // Only an on-shift nurse of that ward may claim (checked in the service).
    @PostMapping("/claim")
    @PreAuthorize("hasRole('NURSE')")
    public ResponseEntity<Void> claim(
            @Valid @RequestBody ClaimChargeRequest request,
            @AuthenticationPrincipal CareRoundPrincipal principal) {
        chargeSuccessionService.claim(request.wardId(), principal.userId());
        return ResponseEntity.noContent().build();
    }
}