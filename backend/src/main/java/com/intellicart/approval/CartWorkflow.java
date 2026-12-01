package com.intellicart.approval;

import static com.intellicart.demo.DemoModels.CartState.APPROVED;
import static com.intellicart.demo.DemoModels.CartState.CANCELLED;
import static com.intellicart.demo.DemoModels.CartState.CONFIRMED;
import static com.intellicart.demo.DemoModels.CartState.DRAFT;
import static com.intellicart.demo.DemoModels.CartState.EXECUTING;
import static com.intellicart.demo.DemoModels.CartState.EXPIRED;
import static com.intellicart.demo.DemoModels.CartState.FAILED;
import static com.intellicart.demo.DemoModels.CartState.PLANNED;
import static com.intellicart.demo.DemoModels.CartState.REVIEW_REQUIRED;
import static com.intellicart.demo.DemoModels.CartState.UNKNOWN_OUTCOME;

import com.intellicart.demo.DemoModels.Cart;
import com.intellicart.demo.DemoModels.CartItem;
import com.intellicart.demo.DemoModels.CartState;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class CartWorkflow {
    private static final String DELIVERY_LABEL = "Demo delivery · household address";
    private static final Duration APPROVAL_WINDOW = Duration.ofMinutes(10);
    private static final Map<CartState, Set<CartState>> TRANSITIONS = Map.of(
        DRAFT, Set.of(PLANNED, CANCELLED),
        PLANNED, Set.of(REVIEW_REQUIRED, CANCELLED),
        REVIEW_REQUIRED, Set.of(APPROVED, EXPIRED, CANCELLED),
        APPROVED, Set.of(EXECUTING, EXPIRED, CANCELLED),
        EXECUTING, Set.of(CONFIRMED, FAILED, UNKNOWN_OUTCOME),
        UNKNOWN_OUTCOME, Set.of(CONFIRMED, FAILED)
    );

    private CartWorkflow() {}

    public static Cart draft(int version) {
        return new Cart(UUID.randomUUID().toString(), DRAFT, version, List.of(), 0, 0, 0,
            DELIVERY_LABEL, null, null);
    }

    public static Cart review(Cart draft, List<CartItem> items, long subtotal, long delivery, Instant now) {
        Cart planned = transition(draft, PLANNED);
        Cart populated = new Cart(planned.id(), planned.state(), planned.version(), List.copyOf(items), subtotal,
            delivery, Math.addExact(subtotal, delivery), planned.deliveryLabel(), now.plus(APPROVAL_WINDOW), null);
        return transition(populated, REVIEW_REQUIRED);
    }

    public static Cart approve(Cart current, int version, boolean accepted, Instant now) {
        checkVersionAndState(current, version, REVIEW_REQUIRED, now);
        if (!accepted) {
            throw new IllegalArgumentException("Confirm that you reviewed the simulated items, fees and delivery.");
        }
        return transition(current, APPROVED);
    }

    public static Cart executeSimulation(Cart current, int version, Instant now) {
        checkVersionAndState(current, version, APPROVED, now);
        Cart executing = transition(current, EXECUTING);
        return new Cart(executing.id(), CONFIRMED, version, executing.items(), executing.subtotalPaise(),
            executing.deliveryFeePaise(), executing.totalPaise(), executing.deliveryLabel(), executing.expiresAt(),
            "DEMO-" + executing.id().substring(0, 8).toUpperCase(java.util.Locale.ROOT));
    }

    public static Cart expire(Cart cart, Instant now) {
        if (cart.expiresAt() != null && !now.isBefore(cart.expiresAt())
            && (cart.state() == REVIEW_REQUIRED || cart.state() == APPROVED)) {
            return transition(cart, EXPIRED);
        }
        return cart;
    }

    public static Cart cancel(Cart cart) {
        return transition(cart, CANCELLED);
    }

    public static Cart transition(Cart cart, CartState target) {
        if (!TRANSITIONS.getOrDefault(cart.state(), Set.of()).contains(target)) {
            throw new IllegalStateException("This action is unavailable for cart state " + cart.state() + ".");
        }
        return new Cart(cart.id(), target, cart.version(), cart.items(), cart.subtotalPaise(), cart.deliveryFeePaise(),
            cart.totalPaise(), cart.deliveryLabel(), cart.expiresAt(), cart.confirmationId());
    }

    private static void checkVersionAndState(Cart current, int version, CartState expected, Instant now) {
        Cart valid = expire(current, now);
        if (current.version() != version) {
            throw new IllegalStateException("The cart changed. Review its latest version before continuing.");
        }
        if (valid.state() != expected) {
            throw new IllegalStateException("This action is unavailable for cart state " + valid.state() + ".");
        }
    }
}
