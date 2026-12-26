package com.dayo.careround.wardservice.dto.request;

import jakarta.validation.constraints.Pattern;

/** Null or empty removes the number. A short internal extension is a valid number too. */
public record WardPhoneRequest(
        @Pattern(regexp = CreateWardRequest.PHONE, message = CreateWardRequest.PHONE_MESSAGE) String phone
) {}
