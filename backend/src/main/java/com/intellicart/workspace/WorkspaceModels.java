package com.intellicart.workspace;

import com.intellicart.demo.DemoModels.Plan;
import com.intellicart.demo.DemoModels.PlanRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

final class WorkspaceModels {
    private WorkspaceModels() {}

    record SpendingRequest(
        @NotBlank @Size(max = 100) String label,
        @Min(1) @Max(10_000_000) long amountPaise,
        @NotNull LocalDate spentOn
    ) {}

    record SpendingRecord(UUID id, String label, long amountPaise, LocalDate spentOn) {}

    record AssistantStatus(boolean modelAvailable, String provider) {}

    record AssistantRequest(@NotBlank @Size(max = 400) String message, boolean useModel, boolean saveHistory) {}
    record AssistantReply(String intent, String reply, Plan plan, boolean needsClarification, String mode, PlanRequest planInput) {
        AssistantReply(String intent, String reply, Plan plan, boolean needsClarification, String mode) {
            this(intent, reply, plan, needsClarification, mode, null);
        }
    }
    record AssistantHistory(UUID id, String message, AssistantReply reply, Instant createdAt) {}
}
