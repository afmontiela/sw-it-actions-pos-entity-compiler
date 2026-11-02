package org.poscompiler.liverflow.realtime.ws;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Verifies that {@link PipelineWsProperties} binds correctly from the {@code monitor.ws.*}
 * prefix and that the default value for {@code enabled} is {@code true} when the property
 * is absent — a key guarantee of the "zero config happy path" design decision. The flag's
 * behavior is also exercised indirectly by {@code LiverFlowApplicationTests} but this unit
 * test pins down the binding contract in isolation so a regression is caught fast.
 */
class PipelineWsPropertiesTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(PipelineWsAutoConfiguration.class));

    @Test
    void defaultIsEnabledTrueWhenPropertyAbsent() {
        contextRunner.run(ctx -> {
            PipelineWsProperties props = ctx.getBean(PipelineWsProperties.class);
            assertTrue(props.isEnabled(),
                    "monitor.ws.enabled must default to true when the env var is unset");
        });
    }

    @Test
    void explicitTrueBinds() {
        contextRunner
                .withPropertyValues("monitor.ws.enabled=true")
                .run(ctx -> {
                    PipelineWsProperties props = ctx.getBean(PipelineWsProperties.class);
                    assertTrue(props.isEnabled());
                });
    }

    @Test
    void explicitFalseBinds() {
        contextRunner
                .withPropertyValues("monitor.ws.enabled=false")
                .run(ctx -> {
                    PipelineWsProperties props = ctx.getBean(PipelineWsProperties.class);
                    assertFalse(props.isEnabled(),
                            "monitor.ws.enabled=false must disable the subsystem");
                });
    }

    @Test
    void setterRoundTripWithoutContext() {
        PipelineWsProperties p = new PipelineWsProperties();
        assertTrue(p.isEnabled(), "field default is true");
        p.setEnabled(false);
        assertFalse(p.isEnabled());
    }
}
