package vn.edu.fpt.beefcare.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * One-shot deployable runner. Disabled unless DEMO_SEED_ENABLED=true. It runs after every other runner, so the owner
 * account an account seeder creates already exists, and exiting after the run does not close the context under them.
 */
@Component
@Profile("!test")
@ConditionalOnProperty(name = "beefcare.demo-seed.enabled", havingValue = "true")
@Order(Ordered.LOWEST_PRECEDENCE)
public class DemoSeedRunner implements ApplicationRunner {
    private static final Logger LOG = LoggerFactory.getLogger(DemoSeedRunner.class);
    private final ScenarioSeedService seed;
    private final ApplicationContext context;
    private final String command;
    private final boolean reset;
    private final boolean demoEnvironment;
    private final boolean exitAfterRun;

    public DemoSeedRunner(
        ScenarioSeedService seed,
        ApplicationContext context,
        @Value("${beefcare.demo-seed.command:APPLY}") String command,
        @Value("${beefcare.demo-seed.reset:false}") boolean reset,
        @Value("${beefcare.demo-seed.environment:}") String environment,
        @Value("${beefcare.demo-seed.exit-after-run:false}") boolean exitAfterRun
    ) {
        this.seed = seed;
        this.context = context;
        this.command = command;
        this.reset = reset;
        this.demoEnvironment = "demo".equalsIgnoreCase(environment.trim());
        this.exitAfterRun = exitAfterRun;
    }

    @Override
    public void run(ApplicationArguments args) {
        ScenarioSeedService.SeedResult result = seed.run(command, reset, demoEnvironment);
        LOG.info("Demo seed {}: scenario={}, runId={}, asOf={}, message={}", result.status(), ScenarioSeedService.SCENARIO_KEY, result.runId(), result.asOf(), result.message());
        if (exitAfterRun) SpringApplication.exit(context, () -> 0);
    }
}
