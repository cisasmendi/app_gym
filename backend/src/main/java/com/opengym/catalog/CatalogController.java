package com.opengym.catalog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Catalogo global openGym, solo lectura. Se sirve desde SQLite con busqueda por
 * texto y filtros; el cliente movil lo cachea por version.
 */
@RestController
@RequestMapping("/api/v1/catalog")
public class CatalogController {

    private static final int MAX_PAGE_SIZE = 500;

    private final JdbcTemplate jdbc;
    private final tools.jackson.databind.ObjectMapper json;

    public CatalogController(JdbcTemplate jdbc, tools.jackson.databind.ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @GetMapping("/version")
    public Map<String, Object> version() {
        return jdbc.query("select version, seeded_at, exercise_count from catalog_meta where id = 1",
                rs -> rs.next()
                        ? Map.of("version", rs.getString("version"),
                                "seededAt", rs.getString("seeded_at"),
                                "exerciseCount", rs.getInt("exercise_count"))
                        : Map.of("version", "none", "exerciseCount", 0));
    }

    @GetMapping("/exercises")
    public Map<String, Object> exercises(
            @RequestParam(name = "lang", defaultValue = "es") String lang,
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "bodyPart", required = false) String bodyPart,
            @RequestParam(name = "equipment", required = false) String equipment,
            @RequestParam(name = "category", required = false) String category,
            @RequestParam(name = "lite", defaultValue = "false") boolean lite,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "50") int size) {

        StringBuilder where = new StringBuilder(" where 1 = 1");
        List<Object> args = new ArrayList<>(List.of(lang));
        if (q != null && !q.isBlank()) {
            where.append(" and (lower(e.name) like ? or lower(coalesce(i.name, '')) like ?)");
            String like = "%" + q.trim().toLowerCase() + "%";
            args.add(like);
            args.add(like);
        }
        if (bodyPart != null && !bodyPart.isBlank()) {
            where.append(" and e.body_part = ?");
            args.add(bodyPart);
        }
        if (equipment != null && !equipment.isBlank()) {
            where.append(" and e.equipment = ?");
            args.add(equipment);
        }
        if (category != null && !category.isBlank()) {
            where.append(" and e.category = ?");
            args.add(category);
        }

        String from = " from catalog_exercises e"
                + " left join catalog_exercise_i18n i on i.exercise_id = e.id and i.lang = ?"
                + where;

        Long total = jdbc.queryForObject("select count(*)" + from, Long.class, args.toArray());
        List<Map<String, Object>> items;

        if (lite) {
            int limit = total != null ? total.intValue() : 0;
            items = jdbc.query("select e.id, coalesce(i.name, e.name) as name, e.body_part, e.target,"
                    + " e.equipment, e.category" + from + " order by e.ord, e.id limit ? offset 0",
                    this::liteRow, withLimit(args, limit));
        } else {
            int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
            int safePage = Math.max(page, 0);
            items = jdbc.query("select e.id, e.ord, coalesce(i.name, e.name) as name, e.name as base_name,"
                    + " e.body_part, e.target, e.equipment, e.category, e.mg, e.sm, e.mk, e.nd, e.ds,"
                    + " e.primaries, e.secondaries, i.description, i.instructions" + from
                    + " order by e.ord, e.id limit ? offset ?",
                    this::fullRow, withLimit(args, safeSize, safePage * safeSize));
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("total", total == null ? 0 : total);
        body.put("page", page);
        body.put("size", lite ? (total == null ? 0 : total) : size);
        body.put("items", items);
        return body;
    }

    @GetMapping("/exercises/{id}")
    public ResponseEntity<Map<String, Object>> exercise(
            @PathVariable("id") String id,
            @RequestParam(name = "lang", defaultValue = "es") String lang) {

        List<Map<String, Object>> rows = jdbc.query("select e.id, e.ord, coalesce(i.name, e.name) as name,"
                + " e.name as base_name, e.body_part, e.target, e.equipment, e.category, e.mg, e.sm, e.mk,"
                + " e.nd, e.ds, e.primaries, e.secondaries, i.description, i.instructions"
                + " from catalog_exercises e"
                + " left join catalog_exercise_i18n i on i.exercise_id = e.id and i.lang = ?"
                + " where e.id = ?",
                this::fullRow, lang, id);
        return rows.isEmpty() ? ResponseEntity.notFound().build() : ResponseEntity.ok(rows.get(0));
    }

    @GetMapping("/lang/{lang}")
    public Map<String, Object> lang(@PathVariable("lang") String lang) {
        List<Map<String, Object>> rows = jdbc.query(
                "select exercise_id, name, description, instructions from catalog_exercise_i18n where lang = ?",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getString("exercise_id"));
                    row.put("name", rs.getString("name"));
                    row.put("description", rs.getString("description"));
                    row.put("instructions", parseInstructions(rs.getString("instructions")));
                    return row;
                }, lang);
        Map<String, Object> dict = new LinkedHashMap<>();
        jdbc.query("select key, value from catalog_ui_strings where lang = ?", rs -> {
            String raw = rs.getString("value");
            Object parsed;
            try {
                parsed = this.json.readValue(raw, Object.class);
            } catch (Exception ignored) {
                parsed = raw;
            }
            dict.put(rs.getString("key"), parsed);
        }, lang);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("lang", lang);
        body.put("dict", dict);
        body.put("items", rows);
        return body;
    }

    @GetMapping("/aliases")
    public List<Map<String, Object>> aliases() {
        return jdbc.query("select drawing_id, exercise_id from catalog_aliases",
                (rs, i) -> Map.of("drawingId", rs.getString("drawing_id"),
                        "exerciseId", rs.getString("exercise_id")));
    }

    private Map<String, Object> liteRow(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", rs.getString("id"));
        row.put("name", rs.getString("name"));
        row.put("bodyPart", rs.getString("body_part"));
        row.put("target", rs.getString("target"));
        row.put("equipment", rs.getString("equipment"));
        row.put("category", rs.getString("category"));
        return row;
    }

    private Map<String, Object> fullRow(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        Map<String, Object> row = liteRow(rs, rowNum);
        row.put("ord", rs.getObject("ord"));
        row.put("baseName", rs.getString("base_name"));
        row.put("mg", rs.getString("mg"));
        row.put("sm", rs.getString("sm"));
        row.put("mk", rs.getString("mk"));
        row.put("nd", rs.getString("nd"));
        row.put("ds", rs.getObject("ds"));
        row.put("primaries", rs.getString("primaries"));
        row.put("secondaries", rs.getString("secondaries"));
        row.put("description", rs.getString("description"));
        row.put("instructions", parseInstructions(rs.getString("instructions")));
        return row;
    }

    private List<String> parseInstructions(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return this.json.readValue(json, new tools.jackson.core.type.TypeReference<List<String>>() { });
        } catch (Exception ignored) {
            return List.of(json);
        }
    }

    private static Object[] withLimit(List<Object> args, Integer... tail) {
        List<Object> all = new ArrayList<>(args);
        all.addAll(List.of(tail));
        return all.toArray();
    }
}
