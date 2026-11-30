package org.example.laserranitaentradas;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Corre las migraciones en un Postgres vacío y controla que den el esquema de las entidades: falla si se
 * cambió una entidad sin su migración. Necesita MIGRACIONES_DB_URL (la pone el CI).
 */
@SpringBootTest(properties = {
        "spring.datasource.url=${MIGRACIONES_DB_URL}",
        "spring.datasource.username=${MIGRACIONES_DB_USERNAME:postgres}",
        "spring.datasource.password=${MIGRACIONES_DB_PASSWORD:}",
        "spring.datasource.driverClassName=org.postgresql.Driver",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false"
})
@EnabledIfEnvironmentVariable(named = "MIGRACIONES_DB_URL", matches = ".+")
class MigracionesPostgresTest {

    @Autowired
    private Flyway flyway;

    @Test
    void lasMigracionesDanElEsquemaDeLasEntidades() {
        // Si el esquema no coincide, el contexto no levanta.
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(flyway.info().applied()).isNotEmpty();
    }
}
