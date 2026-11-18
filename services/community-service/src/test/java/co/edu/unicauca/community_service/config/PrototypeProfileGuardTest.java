package co.edu.unicauca.community_service.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

class PrototypeProfileGuardTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(GuardConfig.class);

    @Test
    void prototypeOnlyStarts() {
        runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("prototype"))
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void prototypeWithProdFails() {
        runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("prototype", "prod"))
                .run(context -> assertThat(context).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    static class GuardConfig {

        @Bean
        PrototypeProfileGuard prototypeProfileGuard(Environment environment) {
            return new PrototypeProfileGuard(environment);
        }
    }
}
