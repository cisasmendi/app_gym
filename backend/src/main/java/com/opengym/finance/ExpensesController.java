package com.opengym.finance;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.opengym.tenancy.TenantContext;
import com.opengym.util.Dates;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Gastos de la sede: categorias, gastos sueltos y recurrentes mensuales. */
@RestController
@RequestMapping("/api/v1/gyms/{gymId}")
public class ExpensesController {

    public record CategoryRequest(String name) {
    }

    public record ExpenseRequest(Long categoryId, String description, Long amountCents, String supplier,
            String method, String expenseDate, Long invoiceAssetId, Long recurringId) {
    }

    public record RecurringRequest(Long categoryId, String description, Long amountCents, String supplier,
            String method, Integer dayOfMonth, Boolean active) {
    }

    private final JdbcTemplate jdbc;

    public ExpensesController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/expense-categories")
    public Map<String, Object> categories() {
        long gymId = TenantContext.requireGymId();
        return Map.of("items", jdbc.query(
                "select id, name, active from expense_categories where gym_id = ? order by name",
                (rs, i) -> Map.of("id", rs.getLong("id"), "name", rs.getString("name"),
                        "active", rs.getInt("active") == 1),
                gymId));
    }

    @PostMapping("/expense-categories")
    public Map<String, Object> createCategory(@RequestBody CategoryRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER");
        long gymId = TenantContext.requireGymId();
        String name = request == null || request.name() == null ? "" : request.name().trim();
        if (name.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El nombre es obligatorio");
        }
        Integer exists = jdbc.queryForObject(
                "select count(*) from expense_categories where gym_id = ? and lower(name) = lower(?)",
                Integer.class, gymId, name);
        if (exists != null && exists > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Esa categoría ya existe");
        }
        var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement(
                    "insert into expense_categories (gym_id, name, active) values (?, ?, 1)",
                    new String[] { "id" });
            ps.setLong(1, gymId);
            ps.setString(2, name);
            return ps;
        }, keys);
        long id = keys.getKey() == null ? -1 : keys.getKey().longValue();
        return Map.of("id", id, "name", name);
    }

    @GetMapping("/expenses")
    public Map<String, Object> expenses(
            @RequestParam(name = "from", required = false) String from,
            @RequestParam(name = "to", required = false) String to,
            @RequestParam(name = "limit", defaultValue = "200") int limit) {

        long gymId = TenantContext.requireGymId();
        StringBuilder sql = new StringBuilder("""
                select e.id, e.category_id, c.name as category_name, e.description, e.amount_cents,
                       e.supplier, e.method, e.expense_date, e.invoice_asset_id, e.recurring_id, e.created_at
                from expenses e left join expense_categories c on c.id = e.category_id
                where e.gym_id = ?""");
        List<Object> args = new ArrayList<>(List.of(gymId));
        if (from != null && !from.isBlank()) {
            sql.append(" and e.expense_date >= ?");
            args.add(from);
        }
        if (to != null && !to.isBlank()) {
            sql.append(" and e.expense_date <= ?");
            args.add(to);
        }
        sql.append(" order by e.expense_date desc, e.id desc limit ?");
        args.add(Math.min(Math.max(limit, 1), 500));

        List<Map<String, Object>> items = jdbc.query(sql.toString(), (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rs.getLong("id"));
            row.put("categoryId", rs.getObject("category_id"));
            row.put("categoryName", rs.getString("category_name"));
            row.put("description", rs.getString("description"));
            row.put("amountCents", rs.getLong("amount_cents"));
            row.put("supplier", rs.getString("supplier"));
            row.put("method", rs.getString("method"));
            row.put("expenseDate", rs.getString("expense_date"));
            row.put("invoiceAssetId", rs.getObject("invoice_asset_id"));
            row.put("recurringId", rs.getObject("recurring_id"));
            row.put("createdAt", rs.getString("created_at"));
            return row;
        }, args.toArray());

        long total = items.stream().mapToLong(row -> ((Number) row.get("amountCents")).longValue()).sum();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("total", items.size());
        body.put("totalCents", total);
        body.put("items", items);
        return body;
    }

    @PostMapping("/expenses")
    public Map<String, Object> createExpense(@RequestBody ExpenseRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER");
        long gymId = TenantContext.requireGymId();
        Long actor = TenantContext.requireUserId();
        if (request == null || request.description() == null || request.description().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La descripción es obligatoria");
        }
        if (request.amountCents() == null || request.amountCents() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El monto debe ser positivo");
        }
        String date = request.expenseDate() == null ? Dates.today() : request.expenseDate();
        try {
            Dates.requireIsoDate(date, "expenseDate");
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
        if (request.categoryId() != null) {
            requireCategory(gymId, request.categoryId());
        }
        if (request.invoiceAssetId() != null) {
            Integer ownsInvoice = jdbc.queryForObject(
                    "select count(*) from media_assets where gym_id = ? and id = ?",
                    Integer.class, gymId, request.invoiceAssetId());
            if (ownsInvoice == null || ownsInvoice == 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La factura no pertenece a esta sede");
            }
        }
        var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement("""
                    insert into expenses (gym_id, category_id, description, amount_cents, supplier, method,
                       expense_date, invoice_asset_id, recurring_id, created_by, created_at)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", new String[] { "id" });
            ps.setLong(1, gymId);
            setNullableLong(ps, 2, request.categoryId());
            ps.setString(3, request.description().trim());
            ps.setLong(4, request.amountCents());
            ps.setString(5, request.supplier());
            ps.setString(6, request.method());
            ps.setString(7, date);
            setNullableLong(ps, 8, request.invoiceAssetId());
            setNullableLong(ps, 9, request.recurringId());
            ps.setLong(10, actor);
            ps.setString(11, Dates.now());
            return ps;
        }, keys);
        return Map.of("id", keys.getKey() == null ? -1 : keys.getKey().longValue());
    }

    @GetMapping("/expenses/recurring")
    public Map<String, Object> recurring() {
        long gymId = TenantContext.requireGymId();
        return Map.of("items", jdbc.query("""
                select r.id, r.category_id, c.name as category_name, r.description, r.amount_cents, r.supplier,
                       r.method, r.day_of_month, r.active
                from recurring_expenses r left join expense_categories c on c.id = r.category_id
                where r.gym_id = ? order by r.description""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("categoryId", rs.getObject("category_id"));
                    row.put("categoryName", rs.getString("category_name"));
                    row.put("description", rs.getString("description"));
                    row.put("amountCents", rs.getLong("amount_cents"));
                    row.put("supplier", rs.getString("supplier"));
                    row.put("method", rs.getString("method"));
                    row.put("dayOfMonth", rs.getInt("day_of_month"));
                    row.put("active", rs.getInt("active") == 1);
                    return row;
                }, gymId));
    }

    @PostMapping("/expenses/recurring")
    public Map<String, Object> createRecurring(@RequestBody RecurringRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER");
        long gymId = TenantContext.requireGymId();
        if (request == null || request.description() == null || request.description().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La descripción es obligatoria");
        }
        if (request.amountCents() == null || request.amountCents() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El monto debe ser positivo");
        }
        int day = request.dayOfMonth() == null ? 1 : request.dayOfMonth();
        if (day < 1 || day > 28) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "dayOfMonth debe estar entre 1 y 28");
        }
        if (request.categoryId() != null) {
            requireCategory(gymId, request.categoryId());
        }
        var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement("""
                    insert into recurring_expenses (gym_id, category_id, description, amount_cents, supplier,
                       method, day_of_month, active, created_by, created_at)
                    values (?, ?, ?, ?, ?, ?, ?, 1, ?, ?)""", new String[] { "id" });
            ps.setLong(1, gymId);
            setNullableLong(ps, 2, request.categoryId());
            ps.setString(3, request.description().trim());
            ps.setLong(4, request.amountCents());
            ps.setString(5, request.supplier());
            ps.setString(6, request.method());
            ps.setInt(7, day);
            ps.setLong(8, TenantContext.requireUserId());
            ps.setString(9, Dates.now());
            return ps;
        }, keys);
        return Map.of("id", keys.getKey() == null ? -1 : keys.getKey().longValue());
    }

    /** HU-25: recurrentes activos que ya vencieron este mes y no tienen gasto cargado. */
    @GetMapping("/expenses/recurring/pending")
    public Map<String, Object> pendingRecurring() {
        long gymId = TenantContext.requireGymId();
        String today = Dates.today();
        String monthStart = today.substring(0, 8) + "01";
        int day = Integer.parseInt(today.substring(8, 10));
        List<Map<String, Object>> items = jdbc.query("""
                select r.id, r.category_id, c.name as category_name, r.description, r.amount_cents,
                       r.supplier, r.day_of_month
                from recurring_expenses r left join expense_categories c on c.id = r.category_id
                where r.gym_id = ? and r.active = 1 and r.day_of_month <= ?
                  and not exists (
                    select 1 from expenses e
                    where e.gym_id = r.gym_id and e.recurring_id = r.id and e.expense_date >= ?)
                order by r.day_of_month, r.description""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("categoryId", rs.getObject("category_id"));
                    row.put("categoryName", rs.getString("category_name"));
                    row.put("description", rs.getString("description"));
                    row.put("amountCents", rs.getLong("amount_cents"));
                    row.put("supplier", rs.getString("supplier"));
                    row.put("dayOfMonth", rs.getInt("day_of_month"));
                    return row;
                }, gymId, day, monthStart);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("month", today.substring(0, 7));
        body.put("dayOfMonth", day);
        body.put("items", items);
        return body;
    }

    @PostMapping("/expenses/recurring/generate")
    @Transactional
    public Map<String, Object> generateRecurring() {
        TenantContext.requireRole("ADMIN", "MANAGER");
        long gymId = TenantContext.requireGymId();
        String today = Dates.today();
        String monthStart = today.substring(0, 8) + "01";
        LocalRecurring[] pending = jdbc.query("""
                select r.id, r.category_id, r.description, r.amount_cents, r.supplier, r.method, r.day_of_month
                from recurring_expenses r
                where r.gym_id = ? and r.active = 1 and r.day_of_month <= ?
                  and not exists (select 1 from expenses e
                                   where e.gym_id = r.gym_id and e.recurring_id = r.id
                                     and e.expense_date >= ?)""",
                (rs, i) -> new LocalRecurring(rs.getLong("id"), nullableLong(rs, "category_id"),
                        rs.getString("description"), rs.getLong("amount_cents"), rs.getString("supplier"),
                        rs.getString("method"), rs.getInt("day_of_month")),
                gymId, Integer.parseInt(today.substring(8, 10)), monthStart).toArray(new LocalRecurring[0]);

        Long actor = TenantContext.requireUserId();
        List<Long> created = new ArrayList<>();
        for (LocalRecurring recurring : pending) {
            String date = monthStart.substring(0, 8) + String.format("%02d", recurring.dayOfMonth());
            var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
            jdbc.update(connection -> {
                var ps = connection.prepareStatement("""
                        insert into expenses (gym_id, category_id, description, amount_cents, supplier, method,
                           expense_date, recurring_id, created_by, created_at)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", new String[] { "id" });
                ps.setLong(1, gymId);
                setNullableLong(ps, 2, recurring.categoryId());
                ps.setString(3, recurring.description());
                ps.setLong(4, recurring.amountCents());
                ps.setString(5, recurring.supplier());
                ps.setString(6, recurring.method());
                ps.setString(7, date);
                ps.setLong(8, recurring.id());
                ps.setLong(9, actor);
                ps.setString(10, Dates.now());
                return ps;
            }, keys);
            created.add(keys.getKey() == null ? -1 : keys.getKey().longValue());
        }
        return Map.of("created", created.size(), "ids", created);
    }

    private record LocalRecurring(long id, Long categoryId, String description, long amountCents,
            String supplier, String method, int dayOfMonth) {
    }

    private static Long nullableLong(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        Object value = rs.getObject(column);
        return value instanceof Number number ? number.longValue() : null;
    }

    private void requireCategory(long gymId, long categoryId) {
        Integer exists = jdbc.queryForObject(
                "select count(*) from expense_categories where gym_id = ? and id = ?",
                Integer.class, gymId, categoryId);
        if (exists == null || exists == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Categoría inexistente en esta sede");
        }
    }

    private static void setNullableLong(java.sql.PreparedStatement ps, int index, Long value) {
        try {
            if (value == null) {
                ps.setNull(index, java.sql.Types.INTEGER);
            } else {
                ps.setLong(index, value);
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
    }
}
