package com.intellicart.approval;

import static com.intellicart.demo.DemoModels.CartState.*;
import static com.intellicart.demo.DemoModels.Unit.G;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.intellicart.demo.DemoModels.Cart;
import com.intellicart.demo.DemoModels.CartItem;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.Test;

class CartWorkflowTest {
    private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");

    @Test
    void onlyAnExplicitApprovalOfTheSameVersionCanConfirm() {
        Cart review = review();
        assertThatIllegalStateException().isThrownBy(() -> CartWorkflow.executeSimulation(review, 1, NOW));
        assertThatIllegalStateException().isThrownBy(() -> CartWorkflow.approve(review, 2, true, NOW));
        assertThatIllegalArgumentException().isThrownBy(() -> CartWorkflow.approve(review, 1, false, NOW));
        Cart approved = CartWorkflow.approve(review, 1, true, NOW);
        assertThat(approved.state()).isEqualTo(APPROVED);
        Cart confirmed = CartWorkflow.executeSimulation(approved, 1, NOW);
        assertThat(confirmed.state()).isEqualTo(CONFIRMED);
        assertThat(confirmed.confirmationId()).startsWith("DEMO-");
        assertThat(confirmed.totalPaise()).isEqualTo(6700);
    }

    @Test
    void approvalExpiresAtBoundary() {
        Cart review = review();
        Instant expires = NOW.plus(10, ChronoUnit.MINUTES);
        assertThat(CartWorkflow.expire(review, expires.minusMillis(1)).state()).isEqualTo(REVIEW_REQUIRED);
        assertThat(CartWorkflow.expire(review, expires).state()).isEqualTo(EXPIRED);
        assertThatIllegalStateException().isThrownBy(() -> CartWorkflow.approve(review, 1, true, expires));
    }

    @Test
    void uncertainOutcomesAllowReconciliationButNeverReexecution() {
        Cart approved = CartWorkflow.approve(review(), 1, true, NOW);
        Cart executing = CartWorkflow.transition(approved, EXECUTING);
        Cart unknown = CartWorkflow.transition(executing, UNKNOWN_OUTCOME);
        assertThat(CartWorkflow.transition(unknown, FAILED).state()).isEqualTo(FAILED);
        assertThatIllegalStateException().isThrownBy(() -> CartWorkflow.transition(unknown, EXECUTING));
    }

    private static Cart review() {
        return CartWorkflow.review(CartWorkflow.draft(1), List.of(new CartItem("rice-500", "Rice", 1, 500, G, 4200, 4200)),
            4200, 2500, NOW);
    }
}
