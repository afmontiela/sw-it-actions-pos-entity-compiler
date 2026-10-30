package org.poscompiler.liverflow.probing.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.probing.core.model.ExternalEndpointStatus;

/**
 * Behavior guard for {@link ExternalHealthRegistry}: registration idempotency, bootstrap
 * vs. transition semantics (design D7), timestamp accounting, snapshot ordering, and
 * misuse detection.
 */
class ExternalHealthRegistryTest {

    private ExternalHealthRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new ExternalHealthRegistry();
    }

    @Test
    void registerCreatesInitialUnknownEntry() {
        registry.register("estate-manager");
        Optional<ExternalEndpointStatus> opt = registry.get("estate-manager");
        assertTrue(opt.isPresent());
        ExternalEndpointStatus s = opt.get();
        assertEquals("estate-manager", s.name());
        assertSame(ExternalEndpointStatus.Status.UNKNOWN, s.status());
        assertNull(s.lastCheckedAt());
        assertNull(s.changedAt());
    }

    @Test
    void registerIsIdempotentAndDoesNotResetStatus() {
        registry.register("estate-manager");
        Instant t0 = Instant.parse("2026-10-15T10:00:00Z");
        registry.update("estate-manager", ExternalEndpointStatus.Status.UP, t0);

        registry.register("estate-manager"); // re-register

        ExternalEndpointStatus s = registry.get("estate-manager").orElseThrow();
        assertSame(ExternalEndpointStatus.Status.UP, s.status(), "re-registration must not reset to UNKNOWN");
        assertEquals(t0, s.lastCheckedAt());
    }

    @Test
    void bootstrapProbeUpdatesStatusAndLastCheckedButNotChangedAtAndReturnsFalse() {
        registry.register("x");
        Instant t0 = Instant.parse("2026-10-15T10:00:00Z");
        boolean transitioned = registry.update("x", ExternalEndpointStatus.Status.UP, t0);

        assertFalse(transitioned, "bootstrap UNKNOWN→UP must NOT be reported as transition");
        ExternalEndpointStatus s = registry.get("x").orElseThrow();
        assertSame(ExternalEndpointStatus.Status.UP, s.status());
        assertEquals(t0, s.lastCheckedAt());
        assertNull(s.changedAt(), "changedAt must stay null until the first real transition");
    }

    @Test
    void bootstrapToDownAlsoReturnsFalse() {
        registry.register("x");
        boolean transitioned = registry.update("x", ExternalEndpointStatus.Status.DOWN, Instant.now());
        assertFalse(transitioned);
    }

    @Test
    void sameStatusUpdatesLastCheckedButReturnsFalseAndPreservesChangedAt() {
        registry.register("x");
        Instant t0 = Instant.parse("2026-10-15T10:00:00Z");
        Instant t1 = Instant.parse("2026-10-15T10:00:30Z");
        Instant t2 = Instant.parse("2026-10-15T10:01:00Z");

        registry.update("x", ExternalEndpointStatus.Status.UP, t0);          // bootstrap
        registry.update("x", ExternalEndpointStatus.Status.DOWN, t1);        // real transition
        Instant changedAtAfterTransition = registry.get("x").orElseThrow().changedAt();
        assertEquals(t1, changedAtAfterTransition);

        boolean transitioned = registry.update("x", ExternalEndpointStatus.Status.DOWN, t2);
        assertFalse(transitioned, "same-status probe must NOT be reported as transition");
        ExternalEndpointStatus s = registry.get("x").orElseThrow();
        assertEquals(t2, s.lastCheckedAt(), "lastCheckedAt must still advance on same-status probe");
        assertEquals(t1, s.changedAt(), "changedAt must be preserved on same-status probe");
    }

    @Test
    void realTransitionReturnsTrueAndStampsChangedAt() {
        registry.register("x");
        Instant t0 = Instant.parse("2026-10-15T10:00:00Z");
        Instant t1 = Instant.parse("2026-10-15T10:05:00Z");

        registry.update("x", ExternalEndpointStatus.Status.UP, t0);          // bootstrap
        boolean transitioned = registry.update("x", ExternalEndpointStatus.Status.DOWN, t1);

        assertTrue(transitioned);
        ExternalEndpointStatus s = registry.get("x").orElseThrow();
        assertSame(ExternalEndpointStatus.Status.DOWN, s.status());
        assertEquals(t1, s.lastCheckedAt());
        assertEquals(t1, s.changedAt());
    }

    @Test
    void updateOnUnregisteredEndpointThrows() {
        assertThrows(IllegalStateException.class,
                () -> registry.update("never-registered", ExternalEndpointStatus.Status.UP, Instant.now()));
    }

    @Test
    void updateWithUnknownAsProbedIsRejected() {
        registry.register("x");
        assertThrows(IllegalArgumentException.class,
                () -> registry.update("x", ExternalEndpointStatus.Status.UNKNOWN, Instant.now()));
    }

    @Test
    void snapshotReturnsEntriesSortedByName() {
        registry.register("zeta");
        registry.register("alpha");
        registry.register("mango");

        List<ExternalEndpointStatus> snapshot = registry.snapshot();
        assertEquals(3, snapshot.size());
        assertEquals("alpha", snapshot.get(0).name());
        assertEquals("mango", snapshot.get(1).name());
        assertEquals("zeta", snapshot.get(2).name());
    }

    @Test
    void snapshotEmptyWhenNothingRegistered() {
        assertEquals(0, registry.snapshot().size());
    }

    @Test
    void getOnUnregisteredEndpointReturnsEmpty() {
        assertTrue(registry.get("never-registered").isEmpty());
    }

    @Test
    void snapshotIsADefensiveCopy() {
        registry.register("x");
        List<ExternalEndpointStatus> first = registry.snapshot();
        registry.register("y");
        List<ExternalEndpointStatus> second = registry.snapshot();

        assertEquals(1, first.size(), "first snapshot must not reflect later registrations");
        assertEquals(2, second.size());
    }

    @Test
    void transitionDownToUpAlsoFires() {
        registry.register("x");
        Instant t0 = Instant.parse("2026-10-15T10:00:00Z");
        Instant t1 = Instant.parse("2026-10-15T10:05:00Z");

        registry.update("x", ExternalEndpointStatus.Status.DOWN, t0);        // bootstrap
        boolean transitioned = registry.update("x", ExternalEndpointStatus.Status.UP, t1);

        assertTrue(transitioned);
        assertEquals(t1, registry.get("x").orElseThrow().changedAt());
    }
}
