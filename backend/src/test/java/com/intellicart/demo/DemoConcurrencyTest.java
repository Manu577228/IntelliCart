package com.intellicart.demo;

import static org.assertj.core.api.Assertions.assertThat;

import com.intellicart.demo.DemoModels.ApprovalRequest;
import com.intellicart.demo.DemoModels.OptimizeRequest;
import com.intellicart.demo.DemoModels.Selection;
import com.intellicart.demo.DemoModels.SimulateRequest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class DemoConcurrencyTest {
    @Test
    void eightSimultaneousReplaysProduceOneEffect() throws Exception {
        var session = new DemoSession(Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneOffset.UTC));
        var review = session.review(new OptimizeRequest(20_000, null, List.of(new Selection("rice-500", 1))));
        var approved = session.approve(new ApprovalRequest(review.version(), true));
        var command = new SimulateRequest(approved.version(), "same-request");

        try (var executor = Executors.newFixedThreadPool(8)) {
            var results = executor.invokeAll(IntStream.range(0, 8)
                .mapToObj(i -> (Callable<String>) () -> session.simulate(command).confirmationId()).toList());
            String confirmation = results.getFirst().get();
            for (var result : results) {
                assertThat(result.get()).isEqualTo(confirmation);
            }
        }
        assertThat(session.analytics().confirmedCarts()).isEqualTo(1);
        assertThat(session.analytics().spentPaise()).isEqualTo(95_300);
    }
}
