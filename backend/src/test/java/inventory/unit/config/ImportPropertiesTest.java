package inventory.unit.config;

import static org.assertj.core.api.Assertions.assertThat;

import inventory.config.ImportProperties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ImportPropertiesTest {

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    @DisplayName("Startup fails when the import row limit is zero or negative")
    void bind__nonPositiveRowLimit__rejectsConfiguration(int maxRows) {
        // GIVEN a zero or negative row limit
        var runner = new ApplicationContextRunner()
                .withUserConfiguration(Config.class)
                .withPropertyValues("inventory.import.max-rows=" + maxRows);

        // WHEN Spring binds the configuration
        runner.run(context -> {
            // THEN startup fails with a validation error
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(BindValidationException.class);
        });
    }

    @EnableConfigurationProperties(ImportProperties.class)
    static class Config {
    }
}
