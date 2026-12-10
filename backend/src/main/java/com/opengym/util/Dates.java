package com.opengym.util;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

/** Fechas ISO: dias de negocio en UTC y meses con clamp al ultimo dia del mes. */
public final class Dates {

    private Dates() {
    }

    public static String now() {
        return Instant.now().toString();
    }

    public static String today() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }

    public static String addDays(String isoDate, long days) {
        return LocalDate.parse(isoDate).plusDays(days).toString();
    }

    public static String addMonths(String isoDate, long months) {
        LocalDate date = LocalDate.parse(isoDate);
        int day = date.getDayOfMonth();
        LocalDate firstOfMonth = date.withDayOfMonth(1).plusMonths(months);
        return firstOfMonth.withDayOfMonth(Math.min(day, firstOfMonth.lengthOfMonth())).toString();
    }

    public static long daysBetween(String fromIsoDate, String toIsoDate) {
        return java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(fromIsoDate), LocalDate.parse(toIsoDate));
    }

    public static String requireIsoDate(String value, String field) {
        if (value == null || !value.matches("^\\d{4}-\\d{2}-\\d{2}$")) {
            throw new IllegalArgumentException(field + " debe ser una fecha ISO (yyyy-MM-dd)");
        }
        return value;
    }
}
