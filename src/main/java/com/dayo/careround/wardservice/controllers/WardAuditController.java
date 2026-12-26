package com.dayo.careround.wardservice.controllers;

import com.dayo.careround.wardservice.data.models.AuditLogEntry;
import com.dayo.careround.wardservice.data.repositories.AuditLogEntryRepository;
import com.dayo.careround.wardservice.dto.response.PageResponse;
import com.dayo.careround.wardservice.dto.response.WardAuditEntryResponse;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** For admins: changes of charge and staffing overrides, newest first. Read only. */
@RestController
@RequestMapping("/api/v1/wards/audit")
@RequiredArgsConstructor
public class WardAuditController {

    private final AuditLogEntryRepository entries;

    @GetMapping
    @PreAuthorize("hasRole('ADMIN') and hasAuthority('PERM_VIEW_AUDIT_LOGS')")
    public ResponseEntity<PageResponse<WardAuditEntryResponse>> list(@RequestParam(required = false) UUID wardId,
                                                                     @RequestParam(required = false) UUID actorId,
                                                                     @RequestParam(required = false) String action,
                                                                     @RequestParam(required = false) Instant from,
                                                                     @RequestParam(required = false) Instant to,
                                                                     @RequestParam(defaultValue = "0") int page,
                                                                     @RequestParam(defaultValue = "20") int size) {
        var found = entries.findAll((root, query, cb) -> {
            List<Predicate> all = new ArrayList<>();
            if (wardId != null) all.add(cb.equal(root.get("wardContext"), wardId));
            if (actorId != null) all.add(cb.equal(root.get("actorId"), actorId));
            if (action != null) all.add(cb.equal(root.get("action"), action));
            if (from != null) all.add(cb.greaterThanOrEqualTo(root.get("timestamp"), from));
            if (to != null) all.add(cb.lessThan(root.get("timestamp"), to));
            return cb.and(all.toArray(Predicate[]::new));
        }, PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, 100), Sort.by(Sort.Order.desc("timestamp"), Sort.Order.asc("id"))));
        return ResponseEntity.ok(PageResponse.of(found, WardAuditController::toResponse));
    }

    private static WardAuditEntryResponse toResponse(AuditLogEntry e) {
        return new WardAuditEntryResponse(e.getId(), e.getTimestamp(), e.getActorId(), e.getActorRole(), e.getAction(), e.getResourceType(),
                e.getResourceId(), e.getWardContext(), e.getReason());
    }
}
