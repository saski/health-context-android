package com.example.data.model;

import java.util.LinkedHashMap;
import java.util.Map;

/** Source names shared by Android and the offline history importer. */
public final class HealthSourceLabels {
    private static final Map<String, String> LABELS = new LinkedHashMap<>();
    static {
        LABELS.put("com.huami.watch.hmwatchmanager", "Zepp / Amazfit");
        LABELS.put("com.google.android.apps.fitness", "Google Fit");
        LABELS.put("com.fiton.android", "FitOn");
        LABELS.put("com.nothing.smartcenter", "Nothing X");
    }

    private HealthSourceLabels() {}

    public static String displaySingle(String source) {
        if (source.startsWith("com.android.healthconnect")) return "Health Connect";
        return LABELS.getOrDefault(source, source);
    }

    public static String replacePackages(String text) {
        for (Map.Entry<String, String> label : LABELS.entrySet()) text = text.replace(label.getKey(), label.getValue());
        return text;
    }
}
