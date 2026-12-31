package inventory.unit.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

class MigrationNamingTest {

    @Test
    @DisplayName("Every migration has a valid timestamp and a descriptive SQL filename")
    void migrationNames__allScripts__useTimestampVersions() throws IOException {
        // GIVEN the required UTC timestamp format
        var timestamp = DateTimeFormatter.ofPattern("uuuuMMddHHmmss").withResolverStyle(ResolverStyle.STRICT);

        // WHEN all migration scripts are discovered
        var migrations = new PathMatchingResourcePatternResolver().getResources("classpath:db/migration/*.sql");

        // THEN each filename contains a valid timestamp
        assertThat(migrations).isNotEmpty();
        for (var migration : migrations) {
            String filename = migration.getFilename();
            assertThat(filename).matches("V[0-9]{14}__[a-z0-9_]+[.]sql");
            LocalDateTime.parse(filename.substring(1, 15), timestamp);
        }
    }
}
