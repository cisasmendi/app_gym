package com.opengym.catalog;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Carga el catalogo openGym exportado a JSON. Idempotente: si catalog_meta.version
 * coincide con el recurso, no reescribe nada.
 */
@Component
public class CatalogSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CatalogSeeder.class);

    public record ExerciseRow(String id, Integer ord, String name, String bodyPart, String target,
            String equipment, String category, String mg, String sm, String mk, String nd, Integer ds,
            String primaries, String secondaries) {
    }

    public record I18nRow(String exerciseId, String lang, String name, String description, String instructions) {
    }

    public record UiStringRow(String lang, String key, String value) {
    }

    public record AliasRow(String drawingId, String exerciseId) {
    }

    public record CatalogMeta(String version, Integer exerciseCount) {
    }

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final boolean enabled;
    public CatalogSeeder(JdbcTemplate jdbc, ObjectMapper objectMapper,
            @Value("${app.catalog.seed-on-start:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.enabled = enabled;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) throws IOException {
        if (!enabled) {
            return;
        }
        CatalogMeta meta = load("catalog/meta.json", new TypeReference<List<CatalogMeta>>() { }).get(0);

        String current = jdbc.query(
                "select version from catalog_meta where id = 1",
                rs -> rs.next() ? rs.getString(1) : null);
        if (meta.version().equals(current)) {
            log.info("Catalogo ya sembrado en version {}", current);
            return;
        }

        List<ExerciseRow> exercises = load("catalog/exercises.json", new TypeReference<List<ExerciseRow>>() { });
        List<I18nRow> i18n = load("catalog/i18n.json", new TypeReference<List<I18nRow>>() { });
        List<UiStringRow> uiStrings = load("catalog/ui-strings.json", new TypeReference<List<UiStringRow>>() { });
        List<AliasRow> aliases = load("catalog/aliases.json", new TypeReference<List<AliasRow>>() { });

        jdbc.update("delete from catalog_exercise_i18n");
        jdbc.update("delete from catalog_aliases");
        jdbc.update("delete from catalog_ui_strings");
        jdbc.update("delete from catalog_exercises");

        jdbc.batchUpdate("""
                insert into catalog_exercises
                  (id, ord, name, body_part, target, equipment, category, mg, sm, mk, nd, ds, primaries, secondaries)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                exercises.stream()
                        .map(row -> new Object[] { row.id(), row.ord(), row.name(), row.bodyPart(), row.target(),
                                row.equipment(), row.category(), row.mg(), row.sm(), row.mk(), row.nd(),
                                row.ds(), row.primaries(), row.secondaries() })
                        .toList());

        jdbc.batchUpdate("""
                insert into catalog_exercise_i18n (exercise_id, lang, name, description, instructions)
                values (?, ?, ?, ?, ?)""",
                i18n.stream()
                        .map(row -> new Object[] { row.exerciseId(), row.lang(), row.name(), row.description(),
                                row.instructions() })
                        .toList());

        jdbc.batchUpdate("insert into catalog_ui_strings (lang, key, value) values (?, ?, ?)",
                uiStrings.stream()
                        .map(row -> new Object[] { row.lang(), row.key(), row.value() })
                        .toList());

        jdbc.batchUpdate("insert into catalog_aliases (drawing_id, exercise_id) values (?, ?)",
                aliases.stream()
                        .map(row -> new Object[] { row.drawingId(), row.exerciseId() })
                        .toList());

        jdbc.update("delete from catalog_meta");
        jdbc.update("insert into catalog_meta (id, version, seeded_at, exercise_count) values (1, ?, ?, ?)",
                meta.version(), java.time.Instant.now().toString(), meta.exerciseCount());

        log.info("Catalogo sembrado: {} ejercicios, {} filas i18n, {} strings, {} alias",
                exercises.size(), i18n.size(), uiStrings.size(), aliases.size());
    }

    private <T> T load(String path, TypeReference<T> type) throws IOException {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return objectMapper.readValue(in, type);
        }
    }
}
