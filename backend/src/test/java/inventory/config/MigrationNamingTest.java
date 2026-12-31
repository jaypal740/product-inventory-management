package inventory.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

class MigrationNamingTest {

    @Test
    void allMigrationsUseTimestampVersions() throws IOException {
        var timestamp = DateTimeFormatter.ofPattern("uuuuMMddHHmmss").withResolverStyle(ResolverStyle.STRICT);
        var migrations = new PathMatchingResourcePatternResolver().getResources("classpath:db/migration/*.sql");

        assertThat(migrations).isNotEmpty();
        for (var migration : migrations) {
            String filename = migration.getFilename();
            assertThat(filename).matches("V[0-9]{14}__[a-z0-9_]+[.]sql");
            LocalDateTime.parse(filename.substring(1, 15), timestamp);
        }
    }
}
