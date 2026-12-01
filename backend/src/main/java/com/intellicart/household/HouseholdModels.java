package com.intellicart.household;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

final class HouseholdModels {
    private HouseholdModels() {}

    record Name(@NotBlank @Size(max = 120) String name) {}

    record InviteRequest(@NotBlank @Email @Size(max = 320) String email) {}

    record AcceptInvite(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String token) {}

    record IssuedInvite(String token, Instant expiresAt, String email) {}

    record MemberView(UUID userId, String displayName, String role) {}
}
