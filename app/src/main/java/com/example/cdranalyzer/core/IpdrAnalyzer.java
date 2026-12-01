package com.example.cdranalyzer.core;

import com.example.cdranalyzer.core.Models.IpdrRecord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** IPDR (internet protocol detail record) analyses. */
public final class IpdrAnalyzer {
    private IpdrAnalyzer() {}

    private static boolean matches(IpdrRecord r, String f) {
        if (f.isEmpty()) return true;
        String q = f.toLowerCase(Locale.ENGLISH);
        return r.msisdn.contains(q) || r.privateIp.equals(f) || r.publicIp.equals(f) || r.destIp.equals(f)
                || r.domain.contains(q);
    }

    private static List<IpdrRecord> filter(List<IpdrRecord> all, String f) {
        List<IpdrRecord> out = new ArrayList<>();
        for (IpdrRecord r : all) if (matches(r, f)) out.add(r);
        Collections.sort(out, new Comparator<IpdrRecord>() {
            @Override
            public int compare(IpdrRecord a, IpdrRecord b) {
                return Long.compare(a.start, b.start);
            }
        });
        return out;
    }

    public static String summary(List<IpdrRecord> all, String filter) {
        List<IpdrRecord> r = filter(all, filter);
        StringBuilder sb = new StringBuilder("IPDR SUMMARY  (filter: " + (filter.isEmpty() ? "none" : filter) + ")\n");
        sb.append("---------------------------------------------\n");
        if (r.isEmpty()) return sb.append("No matching sessions.\n").toString();
        long up = 0, down = 0, first = Long.MAX_VALUE, last = 0;
        Set<String> subs = new HashSet<>(), pub = new HashSet<>(), dst = new HashSet<>(), dom = new HashSet<>();
        for (IpdrRecord x : r) {
            up += x.upBytes;
            down += x.downBytes;
            if (!x.msisdn.isEmpty()) subs.add(x.msisdn);
            if (!x.publicIp.isEmpty()) pub.add(x.publicIp);
            if (!x.destIp.isEmpty()) dst.add(x.destIp);
            if (!x.domain.isEmpty()) dom.add(x.domain);
            if (x.start > 0) {
                first = Math.min(first, x.start);
                last = Math.max(last, Math.max(x.start, x.end));
            }
        }
        sb.append("Sessions          : ").append(r.size()).append('\n');
        sb.append("Period            : ").append(Util.fmt(first == Long.MAX_VALUE ? -1 : first)).append(" -> ").append(Util.fmt(last)).append('\n');
        sb.append("Subscribers       : ").append(subs.size()).append('\n');
        sb.append("Public IPs used   : ").append(pub.size()).append('\n');
        sb.append("Destination IPs   : ").append(dst.size()).append('\n');
        sb.append("Domains / URLs    : ").append(dom.size()).append('\n');
        sb.append("Uploaded          : ").append(Util.bytes(up)).append('\n');
        sb.append("Downloaded        : ").append(Util.bytes(down)).append('\n');
        return sb.toString();
    }

    public static String topDestinations(List<IpdrRecord> all, String filter, int top) {
        List<IpdrRecord> r = filter(all, filter);
        Map<String, long[]> ip = new HashMap<>(), dom = new HashMap<>(); // {sessions, bytes}
        for (IpdrRecord x : r) {
            long b = x.upBytes + x.downBytes;
            if (!x.destIp.isEmpty()) add(ip, x.destIp + (x.destPort.isEmpty() ? "" : ":" + x.destPort), b);
            if (!x.domain.isEmpty()) add(dom, x.domain, b);
        }
        StringBuilder sb = new StringBuilder("TOP DESTINATIONS  (filter: " + (filter.isEmpty() ? "none" : filter) + ")\n");
        sb.append("---------------------------------------------\n");
        sb.append("By destination IP:port\n");
        appendTop(sb, ip, top);
        sb.append("\nBy domain / URL\n");
        appendTop(sb, dom, top);
        return sb.toString();
    }

    /** Lists matching sessions. Typical use: "who had public IP x.x.x.x at time T" -> filter by IP. */
    public static String search(List<IpdrRecord> all, String filter, int max) {
        List<IpdrRecord> r = filter(all, filter);
        StringBuilder sb = new StringBuilder("IPDR SESSION SEARCH  (filter: " + (filter.isEmpty() ? "none" : filter) + ")\n");
        sb.append("Filter matches MSISDN (partial), private/public/destination IP (exact) or domain (partial).\n");
        sb.append("--------------------------------------------------------------------------------------\n");
        sb.append(Util.pad("Start", 20)).append(Util.pad("End", 20)).append(Util.pad("MSISDN", 12))
                .append(Util.pad("Public IP:port", 24)).append("Destination\n");
        int n = 0;
        for (IpdrRecord x : r) {
            if (n++ >= max) {
                sb.append("... ").append(r.size() - max).append(" more sessions. Use Save Report for the full list.\n");
                break;
            }
            String pubp = x.publicIp + (x.srcPort.isEmpty() ? "" : ":" + x.srcPort);
            String dest = x.destIp + (x.destPort.isEmpty() ? "" : ":" + x.destPort) + (x.domain.isEmpty() ? "" : "  " + x.domain);
            sb.append(Util.pad(Util.fmt(x.start), 20)).append(Util.pad(Util.fmt(x.end), 20)).append(Util.pad(x.msisdn, 12))
                    .append(Util.pad(pubp, 24)).append(dest).append('\n');
        }
        sb.append("\nMatches: ").append(r.size()).append('\n');
        return sb.toString();
    }

    /** Public IP shared by several subscribers (CGNAT) - warns that time AND port are needed to identify a user. */
    public static String sharedIps(List<IpdrRecord> all) {
        Map<String, Set<String>> m = new HashMap<>();
        for (IpdrRecord x : all) {
            if (x.publicIp.isEmpty() || x.msisdn.isEmpty()) continue;
            CdrAnalyzer.getSet(m, x.publicIp).add(x.msisdn);
        }
        StringBuilder sb = new StringBuilder("PUBLIC IPs SHARED BY MULTIPLE SUBSCRIBERS (CGNAT)\n");
        sb.append("Several users can share one public IP; only IP + source port + exact time identifies one user.\n");
        sb.append("--------------------------------------------------------------------------------------\n");
        int n = 0;
        for (Map.Entry<String, Set<String>> e : m.entrySet()) {
            if (e.getValue().size() > 1 && n++ < 200)
                sb.append(Util.pad(e.getKey(), 18)).append(Util.lpad("" + e.getValue().size(), 5)).append(" subscribers\n");
        }
        if (n == 0) sb.append("none\n");
        return sb.toString();
    }

    private static void add(Map<String, long[]> m, String k, long bytes) {
        long[] v = m.get(k);
        if (v == null) {
            v = new long[2];
            m.put(k, v);
        }
        v[0]++;
        v[1] += bytes;
    }

    private static void appendTop(StringBuilder sb, Map<String, long[]> m, int top) {
        List<Map.Entry<String, long[]>> l = new ArrayList<>(m.entrySet());
        Collections.sort(l, new Comparator<Map.Entry<String, long[]>>() {
            @Override
            public int compare(Map.Entry<String, long[]> a, Map.Entry<String, long[]> b) {
                return Long.compare(b.getValue()[0], a.getValue()[0]);
            }
        });
        if (l.isEmpty()) {
            sb.append("  (column not present)\n");
            return;
        }
        sb.append(Util.pad("  Destination", 44)).append(Util.lpad("Sessions", 9)).append(Util.lpad("Data", 14)).append('\n');
        int n = 0;
        for (Map.Entry<String, long[]> e : l) {
            if (n++ >= top) break;
            sb.append(Util.pad("  " + e.getKey(), 44)).append(Util.lpad("" + e.getValue()[0], 9))
                    .append(Util.lpad(Util.bytes(e.getValue()[1]), 14)).append('\n');
        }
    }
}
