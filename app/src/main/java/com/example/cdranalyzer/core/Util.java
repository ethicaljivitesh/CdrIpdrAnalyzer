package com.example.cdranalyzer.core;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Small helpers shared by parsers and analyzers. Pure Java (no Android classes). */
public final class Util {
    private Util() {}

    private static final String[] DATE_PATTERNS = {
            "dd-MM-yyyy HH:mm:ss", "dd/MM/yyyy HH:mm:ss", "yyyy-MM-dd HH:mm:ss",
            "yyyy/MM/dd HH:mm:ss", "dd-MMM-yyyy HH:mm:ss", "dd-MMM-yy HH:mm:ss",
            "dd-MM-yyyy hh:mm:ss a", "dd/MM/yyyy hh:mm:ss a", "yyyy-MM-dd'T'HH:mm:ss",
            "dd-MM-yyyy HH:mm", "dd/MM/yyyy HH:mm", "yyyy-MM-dd HH:mm",
            "MM/dd/yyyy HH:mm:ss", "dd.MM.yyyy HH:mm:ss", "dd-MM-yyyy", "dd/MM/yyyy", "yyyy-MM-dd"
    };

    /** Parses many date formats. One instance per thread (SimpleDateFormat is not thread-safe). */
    public static final class DateParser {
        private final SimpleDateFormat[] fmts = new SimpleDateFormat[DATE_PATTERNS.length];
        private int last = 0;

        public DateParser() {
            for (int i = 0; i < DATE_PATTERNS.length; i++) {
                fmts[i] = new SimpleDateFormat(DATE_PATTERNS[i], Locale.ENGLISH);
                fmts[i].setLenient(false);
            }
        }

        /** @return epoch millis or -1 if it cannot be parsed. */
        public long parse(String s) {
            if (s == null) return -1;
            s = s.trim();
            if (s.isEmpty()) return -1;
            if (s.matches("\\d{13}")) return Long.parseLong(s);
            if (s.matches("\\d{10}")) return Long.parseLong(s) * 1000L;
            // try the last successful format first (fast path)
            Long r = tryFmt(last, s);
            if (r != null) return r;
            for (int i = 0; i < fmts.length; i++) {
                if (i == last) continue;
                r = tryFmt(i, s);
                if (r != null) {
                    last = i;
                    return r;
                }
            }
            return -1;
        }

        private Long tryFmt(int i, String s) {
            try {
                java.text.ParsePosition pp = new java.text.ParsePosition(0);
                Date d = fmts[i].parse(s, pp);
                if (d != null && pp.getIndex() == s.length()) return d.getTime();
            } catch (Exception ignored) {
            }
            return null;
        }
    }

    public static String fmt(long ms) {
        if (ms <= 0) return "-";
        return new SimpleDateFormat("dd-MM-yyyy HH:mm:ss", Locale.ENGLISH).format(new Date(ms));
    }

    /** Header normaliser: "Calling Number" -> "callingnumber". */
    public static String key(String h) {
        if (h == null) return "";
        return h.replace("﻿", "").toLowerCase(Locale.ENGLISH).replaceAll("[^a-z0-9]", "");
    }

    /** Keeps digits; drops +91 / 91 / leading 0 so the same subscriber always matches. */
    public static String normNumber(String s) {
        if (s == null) return "";
        String d = s.replaceAll("[^0-9]", "");
        if (d.length() == 12 && d.startsWith("91")) d = d.substring(2);
        else if (d.length() == 11 && d.startsWith("0")) d = d.substring(1);
        return d;
    }

    public static char detectDelimiter(String line) {
        char[] cands = {',', '\t', ';', '|'};
        char best = ',';
        int bestCount = -1;
        for (char c : cands) {
            int n = 0;
            for (int i = 0; i < line.length(); i++) if (line.charAt(i) == c) n++;
            if (n > bestCount) {
                bestCount = n;
                best = c;
            }
        }
        return best;
    }

    /** CSV line splitter that understands "quoted, values". */
    public static List<String> splitCsv(String line, char delim) {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean inQ = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (inQ) {
                if (c == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        sb.append('"');
                        i++;
                    } else inQ = false;
                } else sb.append(c);
            } else if (c == '"') inQ = true;
            else if (c == delim) {
                out.add(sb.toString().trim());
                sb.setLength(0);
            } else sb.append(c);
        }
        out.add(sb.toString().trim());
        return out;
    }

    public static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double R = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    public static String pad(String s, int n) {
        if (s == null) s = "";
        if (s.length() >= n) return s.substring(0, n);
        StringBuilder sb = new StringBuilder(s);
        while (sb.length() < n) sb.append(' ');
        return sb.toString();
    }

    public static String lpad(String s, int n) {
        if (s == null) s = "";
        StringBuilder sb = new StringBuilder();
        for (int i = s.length(); i < n; i++) sb.append(' ');
        return sb.append(s).toString();
    }

    public static String duration(long sec) {
        long h = sec / 3600, m = (sec % 3600) / 60, s = sec % 60;
        return String.format(Locale.ENGLISH, "%02d:%02d:%02d", h, m, s);
    }

    public static String bytes(long b) {
        if (b < 1024) return b + " B";
        double v = b;
        String[] u = {"KB", "MB", "GB", "TB"};
        int i = -1;
        while (v >= 1024 && i < u.length - 1) {
            v /= 1024;
            i++;
        }
        return String.format(Locale.ENGLISH, "%.2f %s", v, u[i]);
    }

    public static String bar(int value, int max, int width) {
        if (max <= 0) return "";
        int n = (int) Math.round((double) value / max * width);
        if (value > 0 && n == 0) n = 1;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append('#');
        return sb.toString();
    }
}
