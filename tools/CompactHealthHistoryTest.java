import com.example.export.HealthHistoryTable;
import java.nio.file.Files;
import java.nio.file.Path;

/** Run with the JDK alongside CompactHealthHistory. All observations here are synthetic. */
public class CompactHealthHistoryTest {
    public static void main(String[] args) throws Exception {
        Path input = Files.createTempDirectory("legacy-health-test");
        String old = "# Health context — 2099-01-01\n- schema: health-context/v1\n" +
            "- generated_at: 2099-01-02T08:00:00Z\n- timezone: UTC\n- overall_status: partial\n" +
            "## Actividad (pasos)\n- status: available\n- observation: 1200 pasos\n";
        String newer = "# Health context — 2099-01-02\n- schema: health-context/v2\n" +
            "- snapshot_date: 2099-01-02\n- snapshot_stage: final\n- generated_at: 2099-01-03T08:00:00Z\n" +
            "- timezone: UTC\n- overall_status: partial\n## Critical daily summary\n- summary: Día de paseo.\n" +
            "### Suggestions\n- Mantén el paseo.\n## Indicadores\n- status: partial\n" +
            "### Presión arterial\n- key: blood_pressure\n- status: available\n" +
            "- coverage: 08:05\n- observation: 120/80 mmHg\n";
        Files.writeString(input.resolve("health-context-2099-01-01.md"), old);
        Files.writeString(input.resolve("health-context-2099-01-02.md"), newer);
        Files.writeString(input.resolve("health-context-latest.md"),
            newer.replace("stage: final", "stage: provisional").replace("Día de paseo.", "Stale copy.")
                .replace("08:05", "07:10").replace("120/80", "118/77"));
        Files.writeString(input.resolve("unrelated.md"), "Leave alone");
        Path output = Files.createTempDirectory("compact-health-test").resolve(HealthHistoryTable.FILE_NAME);
        CompactHealthHistory.main(new String[]{input.toString(), output.toString()});
        String history = Files.readString(output);
        if (history.lines().filter(line -> line.startsWith("| 2099-")).count() != 2 ||
            !history.contains("1200 pasos") || !history.contains("08:05 120/80 mmHg") || !history.contains("07:10 118/77 mmHg") ||
            !history.contains("Día de paseo. Mantén el paseo.") || history.contains("Stale copy.") ||
            !history.contains(" | legacy | ") || HealthHistoryTable.read(history).finalDates().size() != 1)
            throw new AssertionError("Unexpected history generated from legacy snapshots");
        Files.writeString(input.resolve("health-context-2099-02-01.md"), old);
        try {
            CompactHealthHistory.main(new String[]{input.toString(), output.resolveSibling("invalid.md").toString()});
            throw new AssertionError("Filename/date mismatch accepted");
        } catch (IllegalArgumentException expected) {
            if (!expected.getMessage().contains("date")) throw expected;
        }
    }
}
