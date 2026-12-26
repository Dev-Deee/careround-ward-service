package com.dayo.careround.wardservice.dto.response;

import java.time.Instant;
import java.util.UUID;

/** open=false: nothing to claim, the rest is null. After claimBy the most senior nurse clocked in gets charge; claiming works until then. */
public record ChargeVacancyResponse(UUID wardId, boolean open, Instant openedAt, Instant claimBy, UUID absentNurseId) {}
