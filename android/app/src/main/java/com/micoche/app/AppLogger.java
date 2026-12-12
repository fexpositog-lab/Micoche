package com.micoche.app;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class AppLogger {

    private static final String LOG_FILE_NAME = "micoche_diagnostic.log";
    private static final long RETENTION_MS = 15L * 24L * 60L * 60L * 1000L; // 15 días
    private static final long MAX_FILE_BYTES = 512L * 1024L; // 512 KB
    private static final Object LOCK = new Object();

    private AppLogger() {}

    public static void log(Context context, String tag, String message) {
        if (context == null || message == null) return;
        synchronized (LOCK) {
            try {
                File file = new File(context.getFilesDir(), LOG_FILE_NAME);
                long now = System.currentTimeMillis();
                SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US);
                String safeMsg = message.replace('\n', ' ').replace('\r', ' ');
                String line = now + "|" + sdf.format(new Date(now)) + "|[" + tag + "] " + safeMsg + "\n";

                try (FileOutputStream fos = new FileOutputStream(file, true)) {
                    fos.write(line.getBytes(StandardCharsets.UTF_8));
                }

                if (file.length() > MAX_FILE_BYTES) {
                    pruneOldEntries(file, now);
                }
            } catch (Exception ignored) {}
        }
    }

    public static String readLogs(Context context) {
        if (context == null) return "";
        synchronized (LOCK) {
            File file = new File(context.getFilesDir(), LOG_FILE_NAME);
            if (!file.exists()) return "(Sin eventos nativos registrados)";
            long now = System.currentTimeMillis();
            List<String> keptDisplayLines = pruneOldEntries(file, now);
            if (keptDisplayLines.isEmpty()) {
                return "(Sin eventos nativos en los últimos 15 días)";
            }
            StringBuilder sb = new StringBuilder();
            for (String l : keptDisplayLines) {
                sb.append(l).append('\n');
            }
            return sb.toString();
        }
    }

    private static List<String> pruneOldEntries(File file, long nowMs) {
        List<String> rawKept = new ArrayList<>();
        List<String> displayKept = new ArrayList<>();
        long cutoff = nowMs - RETENTION_MS;

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) continue;
                int sep1 = line.indexOf('|');
                if (sep1 > 0) {
                    try {
                        long ts = Long.parseLong(line.substring(0, sep1));
                        if (ts >= cutoff) {
                            rawKept.add(line);
                            displayKept.add(line.substring(sep1 + 1));
                        }
                    } catch (NumberFormatException e) {
                        rawKept.add(line);
                        displayKept.add(line);
                    }
                } else {
                    rawKept.add(line);
                    displayKept.add(line);
                }
            }
        } catch (Exception ignored) {}

        // Si aun así supera MAX_FILE_BYTES, conservar solo las últimas líneas más recientes
        int startIdx = 0;
        if (rawKept.size() > 3500) {
            startIdx = rawKept.size() - 3500;
            rawKept = rawKept.subList(startIdx, rawKept.size());
            displayKept = displayKept.subList(startIdx, displayKept.size());
        }

        try (FileOutputStream fos = new FileOutputStream(file, false)) {
            for (String l : rawKept) {
                fos.write((l + "\n").getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {}

        return displayKept;
    }
}
