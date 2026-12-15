package com.opengym.finance;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.opengym.tenancy.TenantContext;
import com.opengym.util.Dates;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Reportes basicos de la sede: ingresos por metodo, gastos y panel del dia. */
@RestController
@RequestMapping("/api/v1/gyms/{gymId}/reports")
public class ReportsController {

    private final JdbcTemplate jdbc;

    public ReportsController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/income")
    public Map<String, Object> income(
            @RequestParam(name = "from", required = false) String from,
            @RequestParam(name = "to", required = false) String to) {

        long gymId = TenantContext.requireGymId();
        String[] range = resolveRange(from, to);
        List<Map<String, Object>> byMethod = jdbc.query("""
                select method, count(*) as qty, coalesce(sum(amount_cents), 0) as cents
                from payments where gym_id = ? and status = 'approved'
                  and created_at >= ? and created_at <= ?
                group by method order by cents desc""",
                (rs, i) -> Map.of("method", rs.getString("method"), "count", rs.getLong("qty"),
                        "cents", rs.getLong("cents")),
                gymId, range[0], range[1]);

        Long total = jdbc.queryForObject("""
                select coalesce(sum(amount_cents), 0) from payments
                where gym_id = ? and status = 'approved' and created_at >= ? and created_at <= ?""",
                Long.class, gymId, range[0], range[1]);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("from", range[0]);
        body.put("to", range[1]);
        body.put("totalCents", total == null ? 0 : total);
        body.put("byMethod", byMethod);
        return body;
    }

    @GetMapping("/expenses")
    public Map<String, Object> expenses(
            @RequestParam(name = "from", required = false) String from,
            @RequestParam(name = "to", required = false) String to) {

        long gymId = TenantContext.requireGymId();
        String[] range = resolveRange(from, to);
        List<Map<String, Object>> byCategory = jdbc.query("""
                select coalesce(c.name, 'Sin categoría') as category, count(*) as qty,
                       coalesce(sum(e.amount_cents), 0) as cents
                from expenses e left join expense_categories c on c.id = e.category_id
                where e.gym_id = ? and e.expense_date >= ? and e.expense_date <= ?
                group by c.name order by cents desc""",
                (rs, i) -> Map.of("category", rs.getString("category"), "count", rs.getLong("qty"),
                        "cents", rs.getLong("cents")),
                gymId, range[0].substring(0, 10), range[1].substring(0, 10));

        Long total = jdbc.queryForObject("""
                select coalesce(sum(amount_cents), 0) from expenses
                where gym_id = ? and expense_date >= ? and expense_date <= ?""",
                Long.class, gymId, range[0].substring(0, 10), range[1].substring(0, 10));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("from", range[0]);
        body.put("to", range[1]);
        body.put("totalCents", total == null ? 0 : total);
        body.put("byCategory", byCategory);
        return body;
    }

    @GetMapping("/dashboard")
    public Map<String, Object> dashboard() {
        long gymId = TenantContext.requireGymId();
        String today = Dates.today();
        String monthStart = today.substring(0, 8) + "01";
        String dayStart = today + "T00:00:00Z";
        String monthStartIso = monthStart + "T00:00:00Z";

        int socios = count("select count(*) from gym_users where gym_id = ? and role = 'SOCIO' and active = 1", gymId);
        int activeMemberships = count("""
                select count(distinct user_id) from memberships
                where gym_id = ? and status = 'active' and ends_on >= ?""", gymId, today);
        int expiring = count("""
                select count(distinct user_id) from memberships
                where gym_id = ? and status = 'active' and ends_on >= ? and ends_on <= ?""",
                gymId, today, Dates.addDays(today, 7));
        int expired = count("""
                select count(distinct user_id) from memberships
                where gym_id = ? and status = 'active' and ends_on < ?""", gymId, today);
        int inside = count(
                "select count(*) from attendance where gym_id = ? and check_out_at is null", gymId);
        long todayIncome = money("""
                select coalesce(sum(amount_cents), 0) from payments
                where gym_id = ? and status = 'approved' and created_at >= ?""", gymId, dayStart);
        long monthIncome = money("""
                select coalesce(sum(amount_cents), 0) from payments
                where gym_id = ? and status = 'approved' and created_at >= ?""", gymId, monthStartIso);
        long monthExpenses = money("""
                select coalesce(sum(amount_cents), 0) from expenses
                where gym_id = ? and expense_date >= ?""", gymId, monthStart);
        Integer openShift = jdbc.queryForObject("""
                select count(*) from cash_shifts where gym_id = ? and status = 'open'""",
                Integer.class, gymId);

        int newThisMonth = count("""
                select count(*) from gym_users
                where gym_id = ? and role = 'SOCIO' and active = 1 and created_at >= ?""", gymId, monthStart);
        int todayVisitsCount = count(
                "select count(*) from attendance where gym_id = ? and check_in_at >= ?", gymId, dayStart);
        String yesterdayStart = Dates.addDays(today, -1) + "T00:00:00Z";
        int yesterdayVisits = count("""
                select count(*) from attendance
                where gym_id = ? and check_in_at >= ? and check_in_at < ?""", gymId, yesterdayStart, dayStart);
        List<Map<String, Object>> last7 = jdbc.query("""
                select substr(check_in_at, 1, 10) as day, count(*) as n
                from attendance where gym_id = ? and check_in_at >= ?
                group by day order by day""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("day", rs.getString("day"));
                    row.put("n", rs.getLong("n"));
                    return row;
                }, gymId, Dates.addDays(today, -6) + "T00:00:00Z");
        List<Map<String, Object>> byPlan = jdbc.query("""
                select p.name, count(*) as n
                from memberships m join plans p on p.id = m.plan_id
                where m.gym_id = ? and m.status = 'active' and m.ends_on >= ?
                group by p.id, p.name order by n desc""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("name", rs.getString("name"));
                    row.put("n", rs.getLong("n"));
                    return row;
                }, gymId, today);
        Integer peakHour = null;
        List<Integer> peak = jdbc.query("""
                select cast(substr(check_in_at, 12, 2) as integer) as hour, count(*) as n
                from attendance where gym_id = ? and check_in_at >= ?
                group by hour order by n desc limit 1""",
                (rs, i) -> rs.getInt("hour"), gymId, Dates.addDays(today, -30) + "T00:00:00Z");
        if (!peak.isEmpty()) {
            peakHour = peak.get(0);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("date", today);
        body.put("socios", socios);
        body.put("activeMemberships", activeMemberships);
        body.put("expiringSoon", expiring);
        body.put("expired", expired);
        body.put("inside", inside);
        body.put("todayIncomeCents", todayIncome);
        body.put("monthIncomeCents", monthIncome);
        body.put("monthExpensesCents", monthExpenses);
        body.put("cashShiftOpen", openShift != null && openShift > 0);
        body.put("newThisMonth", newThisMonth);
        body.put("todayVisitsCount", todayVisitsCount);
        body.put("yesterdayVisits", yesterdayVisits);
        body.put("last7", last7);
        body.put("byPlan", byPlan);
        body.put("peakHour", peakHour);

        body.put("recentPayments", jdbc.query("""
                select p.id, p.amount_cents, p.method, p.created_at, u.first_name, u.last_name
                from payments p join users u on u.id = p.user_id
                where p.gym_id = ? and p.status = 'approved'
                order by p.created_at desc limit 10""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("amountCents", rs.getLong("amount_cents"));
                    row.put("method", rs.getString("method"));
                    row.put("createdAt", rs.getString("created_at"));
                    row.put("firstName", rs.getString("first_name"));
                    row.put("lastName", rs.getString("last_name"));
                    return row;
                }, gymId));
        return body;
    }

    @GetMapping("/attendance")
    public Map<String, Object> attendance(
            @RequestParam(name = "from", required = false) String from,
            @RequestParam(name = "to", required = false) String to) {

        long gymId = TenantContext.requireGymId();
        String[] range = resolveRange(from, to);

        List<Map<String, Object>> byDay = jdbc.query("""
                select substr(check_in_at, 1, 10) as day, count(*) as qty
                from attendance where gym_id = ? and check_in_at >= ? and check_in_at <= ?
                group by day order by day""",
                (rs, i) -> Map.of("day", rs.getString("day"), "count", rs.getLong("qty")),
                gymId, range[0], range[1]);

        List<Map<String, Object>> byMethod = jdbc.query("""
                select method_in as method, count(*) as qty
                from attendance where gym_id = ? and check_in_at >= ? and check_in_at <= ?
                group by method_in order by qty desc""",
                (rs, i) -> Map.of("method", rs.getString("method"), "count", rs.getLong("qty")),
                gymId, range[0], range[1]);

        int total = count(
                "select count(*) from attendance where gym_id = ? and check_in_at >= ? and check_in_at <= ?",
                gymId, range[0], range[1]);
        int inside = count("select count(*) from attendance where gym_id = ? and check_out_at is null", gymId);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("from", range[0]);
        body.put("to", range[1]);
        body.put("total", total);
        body.put("inside", inside);
        body.put("byDay", byDay);
        body.put("byMethod", byMethod);
        return body;
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private long money(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    private static String[] resolveRange(String from, String to) {
        String[] range = new String[2];
        range[0] = from == null || from.isBlank() ? Dates.today().substring(0, 8) + "01T00:00:00Z" : from;
        range[1] = to == null || to.isBlank() ? Dates.now() : (to.length() == 10 ? to + "T23:59:59.999Z" : to);
        return range;
    }
}
