package com.dayo.careround.wardservice.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record CreateWardRequest(
        @NotBlank String name,
        @NotNull Integer capacity,
        @Pattern(regexp = PHONE, message = PHONE_MESSAGE) String phone // optional
) {
    // Digits, spaces and dashes, or empty. An internal extension counts.
    public static final String PHONE = "\\s*|\\s*\\+?[0-9][0-9 ()-]{1,30}\\s*";
    public static final String PHONE_MESSAGE = "must be a phone number";
}
