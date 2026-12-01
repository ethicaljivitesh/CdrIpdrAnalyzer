package com.example.cdranalyzer.core;

import com.example.cdranalyzer.core.Models.CdrRecord;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** CDR (call detail record) analyses for one target number. All methods return printable text. */
public final class CdrAnalyzer {
    private CdrAnalyzer() {}

    /** Most frequent A-party in the file; used when the investigator leaves the target blank. */
    public static String detectTarget(List<CdrRecord> recs) {
        Map<String, Integer> c = new HashMap<>();
        for (CdrRecord r : recs) if (!r.aParty.isEmpty()) inc(c, r.aParty);
        String best = "";
        int n = 0;
        for (Map.Entry<String, Integer> e : c.entrySet()) {
            if (e.getValue() > n) {
                n = e.getValue();
                best = e.getKey();
            }
        }
        return best;
    }

    /** Records that involve the target as either party, sorted by time. */
    public static List<CdrRecord> forTarget(List<CdrRecord> recs, String target) {
        List<CdrRecord> out = new ArrayList<>();
        for (CdrRecord r : recs) {
            if (target.isEmpty() || r.aParty.equals(target) || r.bParty.equals(target)) out.add(r);
        }
        sortByTime(out);
        return out;
    }

    public static void sortByTime(List<CdrRecord> l) {
        Collections.sort(l, new Comparator<CdrRecord>() {
            @Override
            public int compare(CdrRecord x, CdrRecord y) {
                return Long.compare(x.time, y.time);
            }
        });
    }

    private static String other(CdrRecord r, String target) {
        return r.aParty.equals(target) ? r.bParty : r.aParty;
    }

    // ------------------------------------------------------------------ 1. summary
    public static String summary(List<CdrRecord> all, String target) {
        List<CdrRecord> r = forTarget(all, target);
        StringBuilder sb = new StringBuilder();
        sb.append("CDR SUMMARY  (target: ").append(target.isEmpty() ? "ALL" : target).append(")\n");
        sb.append("--------------------------------------------\n");
        if (r.isEmpty()) return sb.append("No records for this number.\n").toString();
        int calls = 0, sms = 0, in = 0, out = 0;
        long totalDur = 0, maxDur = 0;
        Set<String> contacts = new HashSet<>(), imeis = new HashSet<>(), imsis = new HashSet<>(), cells = new HashSet<>();
        for (CdrRecord x : r) {
            if (x.isSms()) sms++;
            else {
                calls++;
                totalDur += x.durationSec;
                maxDur = Math.max(maxDur, x.durationSec);
            }
            if (x.type.endsWith("IN")) in++;
            if (x.type.endsWith("OUT")) out++;
            String o = other(x, target);
            if (!o.isEmpty()) contacts.add(o);
            if (!x.imei.isEmpty()) imeis.add(x.imei);
            if (!x.imsi.isEmpty()) imsis.add(x.imsi);
            if (!x.towerKey().isEmpty()) cells.add(x.towerKey());
        }
        long first = firstValidTime(r), last = lastValidTime(r);
        sb.append("Records         : ").append(r.size()).append('\n');
        sb.append("Period          : ").append(Util.fmt(first)).append("  ->  ").append(Util.fmt(last)).append('\n');
        sb.append("Calls / SMS     : ").append(calls).append(" / ").append(sms).append('\n');
        sb.append("Incoming / Out  : ").append(in).append(" / ").append(out).append('\n');
        sb.append("Total talk time : ").append(Util.duration(totalDur)).append('\n');
        sb.append("Longest call    : ").append(Util.duration(maxDur)).append('\n');
        sb.append("Avg call length : ").append(Util.duration(calls == 0 ? 0 : totalDur / calls)).append('\n');
        sb.append("Unique contacts : ").append(contacts.size()).append('\n');
        sb.append("Unique IMEI     : ").append(imeis.size()).append('\n');
        sb.append("Unique IMSI     : ").append(imsis.size()).append('\n');
        sb.append("Unique towers   : ").append(cells.size()).append('\n');
        return sb.toString();
    }

    // ------------------------------------------------------------------ 2. top contacts
    public static String topContacts(List<CdrRecord> all, String target, int top) {
        List<CdrRecord> r = forTarget(all, target);
        class Stat {
            int calls, sms;
            long dur;
            long first = Long.MAX_VALUE, last = 0;
        }
        Map<String, Stat> m = new HashMap<>();
        for (CdrRecord x : r) {
            String o = other(x, target);
            if (o.isEmpty()) continue;
            Stat s = m.get(o);
            if (s == null) {
                s = new Stat();
                m.put(o, s);
            }
            if (x.isSms()) s.sms++;
            else {
                s.calls++;
                s.dur += x.durationSec;
            }
            if (x.time > 0) {
                s.first = Math.min(s.first, x.time);
                s.last = Math.max(s.last, x.time);
            }
        }
        List<Map.Entry<String, Stat>> list = new ArrayList<>(m.entrySet());
        Collections.sort(list, new Comparator<Map.Entry<String, Stat>>() {
            @Override
            public int compare(Map.Entry<String, Stat> a, Map.Entry<String, Stat> b) {
                return (b.getValue().calls + b.getValue().sms) - (a.getValue().calls + a.getValue().sms);
            }
        });
        StringBuilder sb = new StringBuilder("TOP CONTACTS  (target: " + (target.isEmpty() ? "ALL" : target) + ")\n");
        sb.append(Util.pad("Number", 14)).append(Util.lpad("Calls", 6)).append(Util.lpad("SMS", 6))
                .append(Util.lpad("Talk time", 11)).append("  First seen          Last seen\n");
        sb.append("---------------------------------------------------------------------------\n");
        int n = 0;
        for (Map.Entry<String, Stat> e : list) {
            if (n++ >= top) break;
            Stat s = e.getValue();
            sb.append(Util.pad(e.getKey(), 14)).append(Util.lpad("" + s.calls, 6)).append(Util.lpad("" + s.sms, 6))
                    .append(Util.lpad(Util.duration(s.dur), 11)).append("  ")
                    .append(Util.pad(Util.fmt(s.first == Long.MAX_VALUE ? -1 : s.first), 20))
                    .append(Util.fmt(s.last)).append('\n');
        }
        sb.append("\nShowing ").append(Math.min(top, list.size())).append(" of ").append(list.size()).append(" contacts.\n");
        return sb.toString();
    }

    // ------------------------------------------------------------------ 3. hourly pattern
    public static String hourly(List<CdrRecord> all, String target) {
        List<CdrRecord> r = forTarget(all, target);
        int[] h = new int[24];
        Calendar cal = Calendar.getInstance();
        for (CdrRecord x : r) {
            if (x.time <= 0) continue;
            cal.setTimeInMillis(x.time);
            h[cal.get(Calendar.HOUR_OF_DAY)]++;
        }
        int max = 0;
        for (int v : h) max = Math.max(max, v);
        StringBuilder sb = new StringBuilder("HOURLY ACTIVITY  (target: " + (target.isEmpty() ? "ALL" : target) + ")\n");
        sb.append("---------------------------------------------\n");
        for (int i = 0; i < 24; i++) {
            sb.append(String.format("%02d:00 %5d  %s\n", i, h[i], Util.bar(h[i], max, 30)));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ 4. IMEI / IMSI
    public static String imeiAnalysis(List<CdrRecord> all, String target) {
        List<CdrRecord> r = forTarget(all, target);
        // handset (IMEI) -> SIMs (IMSI) used, and first/last time
        Map<String, Set<String>> imeiToImsi = new LinkedHashMap<>();
        Map<String, long[]> imeiSpan = new HashMap<>();
        Map<String, Integer> imeiCount = new HashMap<>();
        Map<String, Set<String>> imsiToImei = new LinkedHashMap<>();
        for (CdrRecord x : r) {
            if (!x.imei.isEmpty()) {
                getSet(imeiToImsi, x.imei);
                if (!x.imsi.isEmpty()) getSet(imeiToImsi, x.imei).add(x.imsi);
                inc(imeiCount, x.imei);
                long[] sp = imeiSpan.get(x.imei);
                if (sp == null) {
                    sp = new long[]{Long.MAX_VALUE, 0};
                    imeiSpan.put(x.imei, sp);
                }
                if (x.time > 0) {
                    sp[0] = Math.min(sp[0], x.time);
                    sp[1] = Math.max(sp[1], x.time);
                }
            }
            if (!x.imsi.isEmpty() && !x.imei.isEmpty()) getSet(imsiToImei, x.imsi).add(x.imei);
        }
        StringBuilder sb = new StringBuilder("IMEI / IMSI ANALYSIS  (target: " + (target.isEmpty() ? "ALL" : target) + ")\n");
        sb.append("---------------------------------------------------------\n");
        if (imeiToImsi.isEmpty()) return sb.append("No IMEI data in this file.\n").toString();
        sb.append("Handsets (IMEI) used: ").append(imeiToImsi.size()).append('\n');
        for (Map.Entry<String, Set<String>> e : imeiToImsi.entrySet()) {
            long[] sp = imeiSpan.get(e.getKey());
            sb.append("\nIMEI ").append(e.getKey()).append("  records=").append(imeiCount.get(e.getKey())).append('\n');
            sb.append("   first: ").append(Util.fmt(sp[0] == Long.MAX_VALUE ? -1 : sp[0]))
                    .append("   last: ").append(Util.fmt(sp[1])).append('\n');
            sb.append("   SIMs (IMSI): ").append(e.getValue().isEmpty() ? "-" : e.getValue().toString()).append('\n');
        }
        sb.append("\nIMEI CHANGE TIMELINE (handset swaps)\n");
        String prev = "";
        int swaps = 0;
        for (CdrRecord x : r) {
            if (x.imei.isEmpty()) continue;
            if (!prev.isEmpty() && !x.imei.equals(prev)) {
                sb.append("  ").append(Util.fmt(x.time)).append("  ").append(prev).append(" -> ").append(x.imei).append('\n');
                swaps++;
            }
            prev = x.imei;
        }
        if (swaps == 0) sb.append("  none\n");
        sb.append("\nSIM CHANGE (one handset, many SIMs) \n");
        boolean any = false;
        for (Map.Entry<String, Set<String>> e : imeiToImsi.entrySet()) {
            if (e.getValue().size() > 1) {
                any = true;
                sb.append("  IMEI ").append(e.getKey()).append(" used with ").append(e.getValue().size()).append(" SIMs\n");
            }
        }
        if (!any) sb.append("  none\n");
        return sb.toString();
    }

    // ------------------------------------------------------------------ 5. tower usage
    public static String towerUsage(List<CdrRecord> all, String target, int top) {
        List<CdrRecord> r = forTarget(all, target);
        Map<String, Integer> cnt = new HashMap<>();
        Map<String, String> label = new HashMap<>();
        for (CdrRecord x : r) {
            String k = x.towerKey();
            if (k.isEmpty()) continue;
            inc(cnt, k);
            if (!label.containsKey(k)) {
                String l = x.address;
                if (x.hasGeo()) l += (l.isEmpty() ? "" : "  ") + "(" + x.lat + "," + x.lon + ")";
                label.put(k, l);
            }
        }
        List<Map.Entry<String, Integer>> list = sortDesc(cnt);
        StringBuilder sb = new StringBuilder("TOWER / LOCATION USAGE  (target: " + (target.isEmpty() ? "ALL" : target) + ")\n");
        sb.append("---------------------------------------------------------------\n");
        if (list.isEmpty()) return sb.append("No cell / tower data in this file.\n").toString();
        int total = 0;
        for (Map.Entry<String, Integer> e : list) total += e.getValue();
        int n = 0;
        for (Map.Entry<String, Integer> e : list) {
            if (n++ >= top) break;
            sb.append(Util.pad(e.getKey(), 18)).append(Util.lpad("" + e.getValue(), 6)).append(" (")
                    .append(String.format("%.1f", 100.0 * e.getValue() / total)).append("%)  ")
                    .append(label.get(e.getKey())).append('\n');
        }
        sb.append("\nMost used tower is a strong candidate for HOME / WORK location.\n");
        return sb.toString();
    }

    // ------------------------------------------------------------------ 6. impossible travel
    public static String impossibleTravel(List<CdrRecord> all, String target, double maxKmh) {
        List<CdrRecord> r = forTarget(all, target);
        StringBuilder sb = new StringBuilder("IMPOSSIBLE-TRAVEL CHECK  (limit " + (int) maxKmh + " km/h)\n");
        sb.append("Flags consecutive records whose tower distance cannot be covered in the time gap.\n");
        sb.append("(Can also mean a second SIM/handset, a wrong tower coordinate, or call-forwarding.)\n");
        sb.append("---------------------------------------------------------------------\n");
        CdrRecord prev = null;
        int flagged = 0, withGeo = 0;
        for (CdrRecord x : r) {
            if (!x.hasGeo() || x.time <= 0) continue;
            withGeo++;
            if (prev != null) {
                double km = Util.haversineKm(prev.lat, prev.lon, x.lat, x.lon);
                double hrs = (x.time - prev.time) / 3600000.0;
                boolean flag = km > 5 && (hrs <= 0 || km / hrs > maxKmh);
                if (flag) {
                    flagged++;
                    sb.append(Util.fmt(prev.time)).append(" @ ").append(prev.towerKey()).append('\n');
                    sb.append(Util.fmt(x.time)).append(" @ ").append(x.towerKey()).append('\n');
                    sb.append(String.format("   distance %.1f km in %.1f min  => %s\n\n", km, hrs * 60,
                            hrs <= 0 ? "simultaneous" : String.format("%.0f km/h", km / hrs)));
                }
            }
            prev = x;
        }
        if (withGeo == 0) return sb.append("No latitude/longitude columns found.\n").toString();
        sb.append("Records with coordinates: ").append(withGeo).append("   Flags: ").append(flagged).append('\n');
        return sb.toString();
    }

    // ------------------------------------------------------------------ 7. night / intl / short codes
    public static String special(List<CdrRecord> all, String target) {
        List<CdrRecord> r = forTarget(all, target);
        StringBuilder night = new StringBuilder(), intl = new StringBuilder(), shortc = new StringBuilder();
        Calendar cal = Calendar.getInstance();
        int n1 = 0, n2 = 0, n3 = 0;
        for (CdrRecord x : r) {
            String o = other(x, target);
            if (x.time > 0 && !x.isSms()) {
                cal.setTimeInMillis(x.time);
                int h = cal.get(Calendar.HOUR_OF_DAY);
                if (h >= 0 && h < 5 && x.durationSec > 0 && n1++ < 100)
                    night.append("  ").append(Util.fmt(x.time)).append("  ").append(Util.pad(o, 17))
                            .append(Util.duration(x.durationSec)).append('\n');
            }
            if (!o.isEmpty() && o.length() > 10 && n2++ < 100)
                intl.append("  ").append(Util.fmt(x.time)).append("  ").append(o).append("  ").append(x.type).append('\n');
            if (!o.isEmpty() && o.length() <= 6 && n3++ < 100)
                shortc.append("  ").append(Util.fmt(x.time)).append("  ").append(o).append("  ").append(x.type).append('\n');
        }
        StringBuilder sb = new StringBuilder("SPECIAL PATTERNS  (target: " + (target.isEmpty() ? "ALL" : target) + ")\n");
        sb.append("---------------------------------------------\n");
        sb.append("Night calls 00:00-05:00 (answered): ").append(n1).append('\n').append(night).append('\n');
        sb.append("Numbers longer than 10 digits (international / VoIP-style): ").append(n2).append('\n').append(intl).append('\n');
        sb.append("Short codes (6 digits or fewer): ").append(n3).append('\n').append(shortc);
        return sb.toString();
    }

    // ------------------------------------------------------------------ 8. timeline
    public static String timeline(List<CdrRecord> all, String target, int max) {
        List<CdrRecord> r = forTarget(all, target);
        StringBuilder sb = new StringBuilder("TIMELINE  (target: " + (target.isEmpty() ? "ALL" : target) + ")\n");
        sb.append(Util.pad("Date/Time", 20)).append(Util.pad("Type", 10)).append(Util.pad("Other party", 14))
                .append(Util.pad("Dur", 10)).append("Tower\n");
        sb.append("------------------------------------------------------------------------\n");
        int n = 0;
        for (CdrRecord x : r) {
            if (n++ >= max) {
                sb.append("... truncated, ").append(r.size() - max).append(" more records. Use Save Report for full output.\n");
                break;
            }
            sb.append(Util.pad(Util.fmt(x.time), 20)).append(Util.pad(x.type, 10)).append(Util.pad(other(x, target), 14))
                    .append(Util.pad(x.isSms() ? "-" : Util.duration(x.durationSec), 10)).append(x.towerKey()).append('\n');
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ 9. compare two CDRs
    public static String compare(List<CdrRecord> a, String nameA, List<CdrRecord> b, String nameB) {
        String ta = detectTarget(a), tb = detectTarget(b);
        Map<String, Integer> ca = contactCounts(a, ta), cb = contactCounts(b, tb);
        StringBuilder sb = new StringBuilder("COMMON CONTACTS BETWEEN TWO CDRs\n");
        sb.append("A: ").append(nameA).append("  (target ").append(ta).append(")\n");
        sb.append("B: ").append(nameB).append("  (target ").append(tb).append(")\n");
        sb.append("---------------------------------------------\n");
        boolean direct = ca.containsKey(tb) || cb.containsKey(ta);
        sb.append("Direct contact between the two targets: ").append(direct ? "YES" : "no").append('\n');
        if (direct) {
            sb.append("   records in file A involving B's number : ").append(ca.containsKey(tb) ? ca.get(tb) : 0).append("\n");
            sb.append("   records in file B involving A's number : ").append(cb.containsKey(ta) ? cb.get(ta) : 0).append("\n");
        }
        sb.append("\nNumbers contacted by BOTH:\n");
        sb.append(Util.pad("Number", 14)).append(Util.lpad("with A", 8)).append(Util.lpad("with B", 8)).append('\n');
        int n = 0;
        List<String> common = new ArrayList<>();
        for (String k : ca.keySet()) if (cb.containsKey(k) && !k.equals(ta) && !k.equals(tb)) common.add(k);
        Collections.sort(common);
        for (String k : common) {
            sb.append(Util.pad(k, 14)).append(Util.lpad("" + ca.get(k), 8)).append(Util.lpad("" + cb.get(k), 8)).append('\n');
            n++;
        }
        if (n == 0) sb.append("  none\n");
        // shared handsets
        Set<String> ia = imeis(a), ib = imeis(b);
        ia.retainAll(ib);
        sb.append("\nSame IMEI seen in both files: ").append(ia.isEmpty() ? "none" : ia.toString()).append('\n');
        return sb.toString();
    }

    private static Map<String, Integer> contactCounts(List<CdrRecord> recs, String target) {
        Map<String, Integer> m = new HashMap<>();
        for (CdrRecord x : recs) {
            if (!x.aParty.equals(target) && !x.bParty.equals(target)) continue;
            String o = other(x, target);
            if (!o.isEmpty()) inc(m, o);
        }
        return m;
    }

    private static Set<String> imeis(List<CdrRecord> recs) {
        Set<String> s = new HashSet<>();
        for (CdrRecord x : recs) if (!x.imei.isEmpty()) s.add(x.imei);
        return s;
    }

    // ------------------------------------------------------------------ helpers
    static long firstValidTime(List<CdrRecord> r) {
        for (CdrRecord x : r) if (x.time > 0) return x.time;
        return -1;
    }

    static long lastValidTime(List<CdrRecord> r) {
        for (int i = r.size() - 1; i >= 0; i--) if (r.get(i).time > 0) return r.get(i).time;
        return -1;
    }

    static void inc(Map<String, Integer> m, String k) {
        Integer v = m.get(k);
        m.put(k, v == null ? 1 : v + 1);
    }

    static Set<String> getSet(Map<String, Set<String>> m, String k) {
        Set<String> s = m.get(k);
        if (s == null) {
            s = new HashSet<>();
            m.put(k, s);
        }
        return s;
    }

    static List<Map.Entry<String, Integer>> sortDesc(Map<String, Integer> m) {
        List<Map.Entry<String, Integer>> l = new ArrayList<>(m.entrySet());
        Collections.sort(l, new Comparator<Map.Entry<String, Integer>>() {
            @Override
            public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) {
                return b.getValue() - a.getValue();
            }
        });
        return l;
    }
}
