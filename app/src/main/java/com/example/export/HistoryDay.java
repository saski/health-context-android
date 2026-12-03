package com.example.export;

import com.example.data.model.HealthSourceLabels;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Daily evidence shared by the Android exporter and the offline legacy importer. */
public final class HistoryDay {
    public static final List<String> DOMAINS = java.util.Collections.unmodifiableList(Arrays.asList(
        "Actividad diaria", "Entrenamientos", "Sueño", "Cuerpo", "Nutrición", "Indicadores"
    ));

    final LocalDate date;
    final Instant generated;
    final ZoneId zone;
    final String stage;
    final String status;
    private final Map<String, Domain> domains = new LinkedHashMap<>();
    private final Set<String> coaching = new LinkedHashSet<>();

    public HistoryDay(LocalDate date, Instant generated, ZoneId zone, String stage, String status) {
        this.date = date;
        this.generated = generated;
        this.zone = zone;
        this.stage = stage;
        this.status = status;
    }

    public Domain domain(String name, String status, String observation, String sources) {
        Domain domain = new Domain(status, observation, sources);
        domains.put(name, domain);
        return domain;
    }

    public void addCoachText(String text) {
        if (text == null) return;
        // Early reviews appended the complete raw session list after their interpretation.
        String message = text.split(" Detalle:", 2)[0].trim();
        if (!message.isEmpty()) coaching.add(message);
    }

    /** Old snapshots kept only their last pressure reading. Different copies can contain different takes. */
    public HistoryDay mergeArchiveCopy(HistoryDay other) {
        if (!date.equals(other.date)) throw new IllegalArgumentException("Different dates in archive merge");
        boolean takeOther = newer(other.stage, other.generated, stage, generated);
        HistoryDay winner = takeOther ? other : this;
        Domain previous = (takeOther ? this : other).domains.get("Indicadores");
        if (previous != null && previous.measuredPressure) {
            Domain target = winner.domains.computeIfAbsent("Indicadores", key -> new Domain("unavailable", null, null));
            target.includeArchivedPressure(previous);
        }
        return winner;
    }

    static boolean newer(String stage, Instant generated, String priorStage, Instant priorGenerated) {
        int priority = Boolean.compare("final".equals(stage), "final".equals(priorStage));
        return priority != 0 ? priority > 0 : generated.isAfter(priorGenerated);
    }

    List<String> cells() {
        List<String> result = new ArrayList<>();
        result.add(date.toString());
        for (String name : DOMAINS) {
            Domain domain = domains.get(name);
            result.add(domain == null ? "Sin información" : domain.summary());
        }
        Domain vitals = domains.get("Indicadores");
        result.add(vitals == null ? "Sin información" : vitals.pressure());
        result.add(coaching.isEmpty() ? "Sin revisión" : String.join(" ", coaching));
        result.add(status);
        result.add(stage);
        result.add(generated.toString());
        result.add(zone.getId());
        return result;
    }

    public static final class Domain {
        private final String status;
        private final String fallback;
        private final List<String> observations = new ArrayList<>();
        private final List<String> pressureReadings = new ArrayList<>();
        private final Map<String, Integer> foods = new LinkedHashMap<>();
        private final List<String> mealDetails = new ArrayList<>();
        private boolean hasNutritionTotals;
        private final Set<String> sources = new LinkedHashSet<>();
        private final Set<String> pressureSources = new LinkedHashSet<>();
        private boolean includesEarlierTakes;
        private String pressureGap = "Sin información";
        private boolean measuredPressure;

        private Domain(String status, String fallback, String origin) {
            this.status = status;
            this.fallback = fallback;
            addSources(sources, origin);
        }

        public void add(String key, String label, String status, String time, String observation, String reason, String source) {
            boolean present = ("available".equals(status) || "partial".equals(status))
                && observation != null && !observation.trim().isEmpty();
            if (key.equals("blood_pressure") || key.matches("blood_pressure_[0-9]+")) {
                if (present) {
                    pressureReadings.add(timed(time, observation));
                    addSources(pressureSources, source);
                    measuredPressure = true;
                } else {
                    if ("No se pudo consultar esta métrica".equals(reason)) pressureGap = "Error de lectura";
                    else if ("Sin mediciones válidas para este día".equals(reason)) pressureGap = "Sin tomas válidas";
                    else pressureGap = gap(status);
                }
                return;
            }
            if (!present) return;
            if (key.startsWith("nutrition_entry_")) {
                foods.merge(label, 1, Integer::sum);
                mealDetails.add(label + " " + observation);
            } else if (key.startsWith("exercise_session_") || key.startsWith("sleep_session_")) {
                observations.add(timed(time, label + " " + observation.split(";", 2)[0]));
            } else {
                observations.add(label + " " + observation);
                if (key.startsWith("nutrition_") && key.endsWith("_total")) hasNutritionTotals = true;
            }
        }

        private String summary() {
            List<String> parts = new ArrayList<>(observations);
            if (!foods.isEmpty() && hasNutritionTotals) {
                List<String> names = new ArrayList<>();
                foods.forEach((name, count) -> names.add(count == 1 ? name : name + " ×" + count));
                parts.add(0, String.join(", ", names));
            } else if (!mealDetails.isEmpty()) {
                parts.addAll(0, mealDetails);
            }
            if (!parts.isEmpty()) return withSources(String.join(" · ", parts), sources);
            if (measuredPressure) return "Ver tensión arterial";
            if (fallback != null && !fallback.isEmpty() && !fallback.contains("métricas con datos"))
                return withSources(fallback, sources);
            return gap(status);
        }

        private String pressure() {
            if (pressureReadings.isEmpty()) return pressureGap;
            return withSources(String.join(" · ", pressureReadings), pressureSources) +
                (includesEarlierTakes ? " · incluye tomas de copias anteriores" : "");
        }

        private void includeArchivedPressure(Domain other) {
            List<String> matched = new ArrayList<>(pressureReadings);
            for (String reading : other.pressureReadings) {
                if (!matched.remove(reading)) {
                    pressureReadings.add(reading);
                    includesEarlierTakes = true;
                }
            }
            // HH:mm prefixes sort in local clock order; identical readings within one copy retain their multiplicity.
            if (includesEarlierTakes) java.util.Collections.sort(pressureReadings);
            pressureSources.addAll(other.pressureSources);
            measuredPressure = true;
        }

        private static void addSources(Set<String> names, String raw) {
            if (raw == null) return;
            for (String part : raw.split(",")) {
                String name = part.trim();
                if (!name.isEmpty() && !name.startsWith("Fuente no disponible")) names.add(HealthSourceLabels.displaySingle(name));
            }
        }

        private static String withSources(String value, Set<String> names) {
            return names.isEmpty() ? value : value + " (" + String.join(", ", names) + ")";
        }

        private static String timed(String time, String observation) {
            return time != null && time.matches("[0-9]{2}:[0-9]{2}(:[0-9]{2})?( *[-–] *[0-9]{2}:[0-9]{2})?")
                ? time + " " + observation : observation;
        }

        private static String gap(String status) {
            if ("permission_needed".equals(status)) return "Sin permiso";
            if ("unavailable".equals(status)) return "Sin registro";
            return "Sin información";
        }
    }
}
