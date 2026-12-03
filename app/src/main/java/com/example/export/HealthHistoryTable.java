package com.example.export;

import com.example.data.model.HealthSourceLabels;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Strict parsing also prevents treating a truncated provider response as a fresh history. */
public final class HealthHistoryTable {
    public static final String FILE_NAME = "health-context-history.md";
    private static final String TITLE = "# Historial de salud";
    private static final String SCHEMA = "<!-- health-context-history/v1 -->";
    private static final String END = "<!-- end:health-context-history/v1 -->";
    private static final String HEADER = "| Fecha | Actividad | Entrenamientos | Sueño | Cuerpo | Nutrición | Indicadores | Tensión arterial (mmHg) | Revisión | Estado | Etapa | Generado (UTC) | Zona |";
    private static final String DIVIDER = "| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |";
    private static final String PREFIX = TITLE + "\n" + SCHEMA + "\n\n" + HEADER + "\n" + DIVIDER + "\n";
    private static final String SUFFIX = "\n" + END + "\n";
    private static final int STAGE = 10;
    private static final int GENERATED = 11;
    private final Map<LocalDate, String[]> rows = new TreeMap<>(Collections.reverseOrder());

    public static HealthHistoryTable read(String text) {
        HealthHistoryTable table = new HealthHistoryTable();
        if (text == null) return table;
        String normalized = text.replace("\r\n", "\n");
        require(normalized.startsWith(PREFIX) && normalized.endsWith(SUFFIX) && normalized.length() > PREFIX.length() + SUFFIX.length(),
            "Incomplete or unknown health history format");
        String body = normalized.substring(PREFIX.length(), normalized.length() - SUFFIX.length());
        for (String line : body.split("\n", -1)) {
            require(line.startsWith("| ") && line.endsWith(" |"), "Invalid health history row");
            String[] cells = line.substring(2, line.length() - 2).split(" \\| ", -1);
            validate(cells);
            LocalDate day = LocalDate.parse(cells[0]);
            require(table.rows.put(day, cells) == null, "Duplicate date in health history");
        }
        return table;
    }

    public void upsert(HistoryDay day) {
        String[] candidate = day.cells().stream().map(HealthHistoryTable::escape).toArray(String[]::new);
        validate(candidate);
        String[] old = rows.get(day.date);
        if (old == null || HistoryDay.newer(day.stage, day.generated, old[STAGE], Instant.parse(old[GENERATED])))
            rows.put(day.date, candidate);
    }

    public Set<LocalDate> finalDates() {
        Set<LocalDate> result = new LinkedHashSet<>();
        rows.forEach((date, cells) -> { if ("final".equals(cells[STAGE])) result.add(date); });
        return result;
    }

    public String render() {
        require(!rows.isEmpty(), "Cannot write an empty health history");
        StringBuilder text = new StringBuilder(PREFIX);
        for (String[] row : rows.values()) text.append("| ").append(String.join(" | ", row)).append(" |\n");
        return text.append(END).append('\n').toString();
    }

    private static String escape(String text) {
        return HealthSourceLabels.replacePackages(text).trim().replaceAll("\\s+", " ").replace("&", "&amp;").replace("|", "&#124;")
            .replace("<", "&lt;").replace(">", "&gt;");
    }

    private static void validate(String[] row) {
        require(row.length == 13 && Arrays.stream(row).noneMatch(String::isEmpty), "Incomplete health history row");
        require(Arrays.asList("legacy", "provisional", "final").contains(row[STAGE]), "Unknown snapshot stage");
        require(Arrays.asList("available", "partial", "unavailable", "permission_needed").contains(row[9]), "Unknown snapshot status");
        LocalDate.parse(row[0]);
        Instant.parse(row[GENERATED]);
        ZoneId.of(row[12]);
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }
}
