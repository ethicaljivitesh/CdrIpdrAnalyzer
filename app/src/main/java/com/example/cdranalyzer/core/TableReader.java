package com.example.cdranalyzer.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads delimited text (CSV/TSV/pipe). Telecom files often have a few preamble lines
 * (company name, request number...), so the header row is detected as the line in the
 * first 30 lines that matches the most known column names.
 */
public final class TableReader {
    private TableReader() {}

    public static final class Table {
        public final Map<String, Integer> index = new HashMap<>();
        public final List<String[]> rows = new ArrayList<>();
        public String headerText = "";
    }

    public static Table read(InputStream in, Set<String> knownKeys) throws IOException {
        BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 1 << 16);
        List<String> head = new ArrayList<>();
        String line;
        while (head.size() < 30 && (line = br.readLine()) != null) head.add(line);

        int bestLine = 0, bestScore = -1;
        char delim = ',';
        for (int i = 0; i < head.size(); i++) {
            String l = head.get(i);
            if (l.trim().isEmpty()) continue;
            char d = Util.detectDelimiter(l);
            List<String> cells = Util.splitCsv(l, d);
            int score = 0;
            for (String c : cells) if (knownKeys.contains(Util.key(c))) score++;
            if (score > bestScore) {
                bestScore = score;
                bestLine = i;
                delim = d;
            }
        }

        Table t = new Table();
        if (head.isEmpty() || bestScore <= 0) return t; // caller reports "no recognisable header"

        List<String> headers = Util.splitCsv(head.get(bestLine), delim);
        t.headerText = head.get(bestLine);
        for (int i = 0; i < headers.size(); i++) {
            String k = Util.key(headers.get(i));
            if (!k.isEmpty() && !t.index.containsKey(k)) t.index.put(k, i);
        }
        for (int i = bestLine + 1; i < head.size(); i++) addRow(t, head.get(i), delim);
        while ((line = br.readLine()) != null) addRow(t, line, delim);
        return t;
    }

    private static void addRow(Table t, String line, char delim) {
        if (line.trim().isEmpty()) return;
        List<String> c = Util.splitCsv(line, delim);
        t.rows.add(c.toArray(new String[0]));
    }

    /** Index of the first alias present in the header, or -1. */
    public static int find(Table t, String... aliases) {
        for (String a : aliases) {
            Integer i = t.index.get(a);
            if (i != null) return i;
        }
        return -1;
    }

    public static String get(String[] row, int i) {
        if (i < 0 || i >= row.length) return "";
        return row[i] == null ? "" : row[i].trim();
    }
}
