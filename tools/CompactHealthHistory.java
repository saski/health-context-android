import com.example.export.HealthHistoryTable;
import com.example.export.HistoryDay;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Offline Android v1/v2 importer. Never alters source files or overwrites an existing output. */
public class CompactHealthHistory {
    private static final Pattern NAME = Pattern.compile("health-context-(\\d{4}-\\d{2}-\\d{2}|latest)(?: \\(\\d+\\))?\\.md");
    private static final Pattern TITLE = Pattern.compile("# Health context — (\\d{4}-\\d{2}-\\d{2})");

    public static void main(String[] args) throws IOException {
        if (args.length != 2) throw new IllegalArgumentException("Expected source directory and new output path");
        Path input = Path.of(args[0]);
        Path output = Path.of(args[1]);
        List<Path> files;
        try (Stream<Path> entries = Files.list(input)) {
            files = entries.filter(p -> NAME.matcher(p.getFileName().toString()).matches())
                .sorted(Comparator.comparingInt(CompactHealthHistory::copyPriority).thenComparing(Path::toString))
                .collect(Collectors.toList());
        }
        if (files.isEmpty()) throw new IllegalArgumentException("No Android snapshots found");
        HealthHistoryTable history = HealthHistoryTable.read(null);
        TreeMap<LocalDate, HistoryDay> days = new TreeMap<>();
        for (Path path : files) {
            String[] sections = Files.readString(path).replace("\r\n", "\n").split("(?m)(?=^## )");
            Matcher title = TITLE.matcher(heading(sections[0]));
            if (!title.matches()) throw new IllegalArgumentException("Unknown snapshot header in " + path.getFileName());
            String date = title.group(1);
            Matcher name = NAME.matcher(path.getFileName().toString());
            Map<String, String> meta = fields(sections[0]);
            if (!name.matches() || !(name.group(1).equals("latest") || name.group(1).equals(date)) ||
                !meta.getOrDefault("snapshot_date", date).equals(date))
                throw new IllegalArgumentException("Snapshot date mismatch in " + path.getFileName());
            if (!List.of("health-context/v1", "health-context/v2").contains(required(meta, "schema")))
                throw new IllegalArgumentException("Unsupported snapshot schema in " + path.getFileName());
            LocalDate dayDate = LocalDate.parse(date);
            HistoryDay day = new HistoryDay(dayDate, Instant.parse(required(meta, "generated_at")),
                ZoneId.of(required(meta, "timezone")), meta.getOrDefault("snapshot_stage", "legacy"), required(meta, "overall_status"));
            if (sections.length < 2) throw new IllegalArgumentException("Incomplete snapshot in " + path.getFileName());
            for (int i = 1; i < sections.length; i++) readSection(day, sections[i]);
            days.merge(dayDate, day, HistoryDay::mergeArchiveCopy);
        }
        days.values().forEach(history::upsert);
        String text = history.render();
        if (!HealthHistoryTable.read(text).render().equals(text)) throw new IllegalStateException("History failed round trip");
        Files.writeString(output, text, StandardOpenOption.CREATE_NEW);
        System.out.printf("%d snapshots, %d dates (%s to %s), %d explicitly final.%n",
            files.size(), days.size(), days.firstKey(), days.lastKey(), history.finalDates().size());
    }

    private static int copyPriority(Path path) {
        String name = path.getFileName().toString();
        if (name.startsWith("health-context-latest")) return 2;
        return name.contains(" (") ? 1 : 0;
    }

    private static void readSection(HistoryDay day, String section) {
        String[] parts = section.split("(?m)(?=^### )");
        String name = heading(parts[0]).substring(3);
        Map<String, String> meta = fields(parts[0]);
        if (name.equals("Morning coach review") || name.equals("Critical daily summary")) {
            day.addCoachText(meta.getOrDefault("conclusion", meta.get("summary")));
            for (int i = 1; i < parts.length; i++) {
                String sub = heading(parts[i]).substring(4);
                if (List.of("Coach interpretation", "Interpretation", "Observed facts", "Recommendation for today",
                    "Suggestions", "Possible next actions").contains(sub))
                    parts[i].lines().skip(1).map(String::trim).filter(line -> !line.isEmpty()).findFirst()
                        .ifPresent(line -> day.addCoachText(line.replaceFirst("^- ", "")));
            }
            return;
        }
        switch (name) {
            case "Actividad (pasos)": name = "Actividad diaria"; break;
            case "Peso": name = "Cuerpo"; break;
            case "Frecuencia cardíaca en reposo": name = "Indicadores"; break;
            default: break;
        }
        if (!HistoryDay.DOMAINS.contains(name)) throw new IllegalArgumentException("Unsupported domain: " + name);
        HistoryDay.Domain domain = day.domain(name, required(meta, "status"), meta.get("observation"), meta.get("source"));
        for (int i = 1; i < parts.length; i++) {
            Map<String, String> metric = fields(parts[i]);
            domain.add(required(metric, "key"), heading(parts[i]).substring(4), required(metric, "status"),
                metric.get("coverage"), metric.get("observation"), metric.get("reason"), metric.get("source"));
        }
    }

    private static String heading(String block) {
        return block.lines().findFirst().orElseThrow().trim();
    }

    private static Map<String, String> fields(String block) {
        Map<String, String> result = new HashMap<>();
        block.lines().filter(line -> line.startsWith("- ") && line.indexOf(": ") > 2).forEach(line -> {
            int split = line.indexOf(": ");
            result.put(line.substring(2, split), line.substring(split + 2).trim());
        });
        return result;
    }

    private static String required(Map<String, String> values, String key) {
        String value = values.get(key);
        if (value == null || value.isEmpty()) throw new IllegalArgumentException("Missing snapshot field: " + key);
        return value;
    }
}
