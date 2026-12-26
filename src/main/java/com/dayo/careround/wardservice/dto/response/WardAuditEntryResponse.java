package com.dayo.careround.wardservice.dto.response;

import java.time.Instant;
import java.util.UUID;

/** Ids only, also in the reason (what the person wrote comes last in it). No hashes: they are for checking the chain, not for reading. */
public record WardAuditEntryResponse(UUID id, Instant timestamp, UUID actorId, String actorRole, String action, String resourceType,
                                     UUID resourceId, UUID wardContext, String reason) {}
