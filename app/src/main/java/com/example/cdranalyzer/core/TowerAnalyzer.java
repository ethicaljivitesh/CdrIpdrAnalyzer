package com.example.cdranalyzer.core;

import com.example.cdranalyzer.core.Models.CdrRecord;
import com.example.cdranalyzer.core.Models.Named;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tower-dump analyses. A tower dump lists every subscriber seen on a cell (or a set of cells)
 * in a time window. The investigator loads one dump per crime scene / tower and looks for
 * numbers that appear in several of them.
 */
public final class TowerAnalyzer {
    private TowerAnalyzer() {}

    /** Unique subscribers per tower, plus overall counts. */
    public static String summary(List<Named<CdrRecord>> dumps) {
        StringBuilder sb = new StringBuilder("TOWER DUMP SUMMARY\n");
        sb.append("---------------------------------------------\n");
        if (dumps.isEmpty()) return sb.append("No tower dump loaded.\n").toString();
        for (Named<CdrRecord> d : dumps) {
            Set<String> nums = new HashSet<>();
            Map<String, Set<String>> perTower = new HashMap<>();
            long min = Long.MAX_VALUE, max = 0;
            for (CdrRecord r : d.items) {
                if (r.aParty.isEmpty()) continue;
                nums.add(r.aParty);
                String k = r.towerKey();
                if (!k.isEmpty()) CdrAnalyzer.getSet(perTower, k).add(r.aParty);
                if (r.time > 0) {
                    min = Math.min(min, r.time);
                    max = Math.max(max, r.time);
                }
            }
            sb.append("\nFile: ").append(d.name).append('\n');
            sb.append("  Records: ").append(d.items.size()).append("   Unique numbers: ").append(nums.size()).append('\n');
            sb.append("  Window : ").append(Util.fmt(min == Long.MAX_VALUE ? -1 : min)).append(" -> ").append(Util.fmt(max)).append('\n');
            sb.append("  Towers : ").append(perTower.size()).append('\n');
            List<Map.Entry<String, Set<String>>> l = new ArrayList<>(perTower.entrySet());
            Collections.sort(l, new Comparator<Map.Entry<String, Set<String>>>() {
                @Override
                public int compare(Map.Entry<String, Set<String>> a, Map.Entry<String, Set<String>> b) {
                    return b.getValue().size() - a.getValue().size();
                }
            });
            int n = 0;
            for (Map.Entry<String, Set<String>> e : l) {
                if (n++ >= 15) break;
                sb.append("     ").append(Util.pad(e.getKey(), 20)).append(Util.lpad("" + e.getValue().size(), 7)).append(" numbers\n");
            }
        }
        return sb.toString();
    }

    /** Numbers that appear on at least minTowers different towers (within one or all loaded dumps). */
    public static String multiTower(List<Named<CdrRecord>> dumps, int minTowers) {
        Map<String, Set<String>> towers = new HashMap<>();
        Map<String, Integer> hits = new HashMap<>();
        for (Named<CdrRecord> d : dumps) {
            for (CdrRecord r : d.items) {
                if (r.aParty.isEmpty() || r.towerKey().isEmpty()) continue;
                CdrAnalyzer.getSet(towers, r.aParty).add(r.towerKey());
                CdrAnalyzer.inc(hits, r.aParty);
            }
        }
        List<Map.Entry<String, Set<String>>> l = new ArrayList<>();
        for (Map.Entry<String, Set<String>> e : towers.entrySet()) if (e.getValue().size() >= minTowers) l.add(e);
        Collections.sort(l, new Comparator<Map.Entry<String, Set<String>>>() {
            @Override
            public int compare(Map.Entry<String, Set<String>> a, Map.Entry<String, Set<String>> b) {
                return b.getValue().size() - a.getValue().size();
            }
        });
        StringBuilder sb = new StringBuilder("NUMBERS SEEN ON " + minTowers + "+ DIFFERENT TOWERS\n");
        sb.append("---------------------------------------------\n");
        if (l.isEmpty()) return sb.append("None. (Needs a Cell ID or tower address column.)\n").toString();
        sb.append(Util.pad("Number", 14)).append(Util.lpad("Towers", 8)).append(Util.lpad("Records", 9)).append("  Tower IDs\n");
        int n = 0;
        for (Map.Entry<String, Set<String>> e : l) {
            if (n++ >= 300) {
                sb.append("... ").append(l.size() - 300).append(" more\n");
                break;
            }
            List<String> t = new ArrayList<>(e.getValue());
            Collections.sort(t);
            sb.append(Util.pad(e.getKey(), 14)).append(Util.lpad("" + t.size(), 8)).append(Util.lpad("" + hits.get(e.getKey()), 9))
                    .append("  ").append(t).append('\n');
        }
        sb.append("\nTotal: ").append(l.size()).append(" numbers\n");
        return sb.toString();
    }

    /** Numbers present in several separate dump files, i.e. present at several crime scenes. */
    public static String commonAcrossDumps(List<Named<CdrRecord>> dumps) {
        StringBuilder sb = new StringBuilder("COMMON NUMBERS ACROSS TOWER DUMPS\n");
        sb.append("---------------------------------------------\n");
        if (dumps.size() < 2) return sb.append("Load at least two tower dump files (one per location/incident).\n").toString();
        Map<String, Set<Integer>> where = new HashMap<>();
        for (int i = 0; i < dumps.size(); i++) {
            for (CdrRecord r : dumps.get(i).items) {
                if (r.aParty.isEmpty()) continue;
                Set<Integer> s = where.get(r.aParty);
                if (s == null) {
                    s = new HashSet<>();
                    where.put(r.aParty, s);
                }
                s.add(i);
            }
        }
        for (int i = 0; i < dumps.size(); i++) sb.append("[D").append(i + 1).append("] ").append(dumps.get(i).name).append('\n');
        List<Map.Entry<String, Set<Integer>>> l = new ArrayList<>();
        for (Map.Entry<String, Set<Integer>> e : where.entrySet()) if (e.getValue().size() >= 2) l.add(e);
        Collections.sort(l, new Comparator<Map.Entry<String, Set<Integer>>>() {
            @Override
            public int compare(Map.Entry<String, Set<Integer>> a, Map.Entry<String, Set<Integer>> b) {
                int d = b.getValue().size() - a.getValue().size();
                return d != 0 ? d : a.getKey().compareTo(b.getKey());
            }
        });
        sb.append('\n').append(Util.pad("Number", 14)).append(Util.lpad("Dumps", 7)).append("  Present in\n");
        int all = 0, n = 0;
        for (Map.Entry<String, Set<Integer>> e : l) {
            if (e.getValue().size() == dumps.size()) all++;
            if (n++ >= 500) continue;
            List<Integer> idx = new ArrayList<>(e.getValue());
            Collections.sort(idx);
            StringBuilder p = new StringBuilder();
            for (int i : idx) p.append("D").append(i + 1).append(' ');
            sb.append(Util.pad(e.getKey(), 14)).append(Util.lpad("" + e.getValue().size(), 7)).append("  ").append(p).append('\n');
        }
        if (l.isEmpty()) sb.append("  none\n");
        sb.append("\nNumbers in 2+ dumps: ").append(l.size()).append("   in ALL ").append(dumps.size()).append(" dumps: ").append(all).append('\n');
        return sb.toString();
    }

    /** Numbers with many records in the dump (heavy users / repeated presence). */
    public static String frequent(List<Named<CdrRecord>> dumps, int minHits) {
        Map<String, Integer> c = new HashMap<>();
        Map<String, Set<String>> imei = new HashMap<>();
        for (Named<CdrRecord> d : dumps) {
            for (CdrRecord r : d.items) {
                if (r.aParty.isEmpty()) continue;
                CdrAnalyzer.inc(c, r.aParty);
                if (!r.imei.isEmpty()) CdrAnalyzer.getSet(imei, r.aParty).add(r.imei);
            }
        }
        StringBuilder sb = new StringBuilder("FREQUENT NUMBERS (" + minHits + "+ records)\n");
        sb.append("---------------------------------------------\n");
        sb.append(Util.pad("Number", 14)).append(Util.lpad("Records", 9)).append(Util.lpad("IMEIs", 7)).append('\n');
        int n = 0, total = 0;
        for (Map.Entry<String, Integer> e : CdrAnalyzer.sortDesc(c)) {
            if (e.getValue() < minHits) break;
            total++;
            if (n++ >= 300) continue;
            Set<String> im = imei.get(e.getKey());
            sb.append(Util.pad(e.getKey(), 14)).append(Util.lpad("" + e.getValue(), 9))
                    .append(Util.lpad("" + (im == null ? 0 : im.size()), 7)).append('\n');
        }
        sb.append("\nTotal numbers: ").append(total).append('\n');
        return sb.toString();
    }
}
