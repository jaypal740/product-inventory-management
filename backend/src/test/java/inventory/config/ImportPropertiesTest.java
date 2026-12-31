package inventory.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ImportPropertiesTest {

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void rejectsNonPositiveRowLimits(int maxRows) {
        new ApplicationContextRunner()
                .withUserConfiguration(Config.class)
                .withPropertyValues("inventory.import.max-rows=" + maxRows)
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseInstanceOf(BindValidationException.class));
    }

    @EnableConfigurationProperties(ImportProperties.class)
    static class Config {
    }
}
