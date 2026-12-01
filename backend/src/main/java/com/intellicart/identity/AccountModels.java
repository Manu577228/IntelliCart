package com.intellicart.identity;

import com.intellicart.household.HouseholdAccess.HouseholdSummary;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class AccountModels {
    private AccountModels() {}

    public record User(UUID id, String email, String displayName, boolean emailVerified) {}

    public record SessionView(boolean enabled, User user, List<HouseholdSummary> households, UUID activeHouseholdId,
                              boolean emailVerificationRequired, boolean emailDeliveryEnabled) {
        static SessionView unsigned(boolean enabled, boolean emailVerificationRequired, boolean emailDeliveryEnabled) {
            return new SessionView(enabled, null, List.of(), null, emailVerificationRequired, emailDeliveryEnabled);
        }
    }

    record SignedAccount(User user, long version) {}

    public record Preferences(
        boolean vegetarian,
        @NotNull @Size(max = 16) List<@NotBlank @Size(max = 32) String> excludedAllergens,
        @Min(5) @Max(120) Integer maxPrepMinutes
    ) {
        public Preferences normalized() {
            return new Preferences(vegetarian, excludedAllergens.stream()
                .map(value -> value.strip().toLowerCase(Locale.ROOT)).distinct().toList(), maxPrepMinutes);
        }

        static Preferences defaults() {
            return new Preferences(false, List.of(), null);
        }
    }

    public record PersonalExport(User user, Preferences preferences, List<HouseholdSummary> households) {}

    record Registration(
        @NotBlank @Email @Size(max = 320) String email,
        @NotBlank @Size(min = 12, max = 160) String password,
        @NotBlank @Size(max = 120) String displayName
    ) {}

    record EmailActionRequest(@NotBlank @Email @Size(max = 320) String email) {}

    record EmailToken(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String token) {}

    record ResetPassword(
        @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String token,
        @NotBlank @Size(min = 12, max = 160) String password
    ) {}

    record Accepted(boolean accepted) {}

    record Login(
        @NotBlank @Email @Size(max = 320) String email,
        @NotBlank @Size(max = 160) String password
    ) {}
}
