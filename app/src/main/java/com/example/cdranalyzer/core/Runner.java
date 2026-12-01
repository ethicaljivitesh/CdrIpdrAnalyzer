package com.example.cdranalyzer.core;

import com.example.cdranalyzer.core.Models.CdrRecord;
import com.example.cdranalyzer.core.Models.IpdrRecord;
import com.example.cdranalyzer.core.Models.Named;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Maps the analysis list shown in the UI to the analyzer methods. Pure Java. */
public final class Runner {
    private Runner() {}

    public static final int CAT_CDR = 0, CAT_TOWER = 1, CAT_IPDR = 2;

    public static final String[] CATEGORY_LABEL = {"CDR", "Tower dump", "IPDR"};

    /** Analysis names per category. The order here defines the global index used in run(). */
    public static final String[][] NAMES = {
            {"Summary", "Top contacts", "Hourly activity", "IMEI / IMSI changes", "Tower / location usage",
                    "Impossible travel", "Night / international / short codes", "Timeline", "Compare two CDR files"},
            {"Summary", "Numbers on 2+ towers", "Common numbers across dumps", "Frequent numbers"},
            {"Summary", "Top destinations / domains", "Session search", "Shared public IPs (CGNAT)"}
    };

    public static final String[][] DESCRIPTIONS = {
            {"Totals, period, talk time, unique contacts, handsets and towers.",
                    "Who the target talks to most, with first and last contact.",
                    "Activity by hour of day: shows the daily routine.",
                    "Handsets and SIMs used, and when the handset was changed.",
                    "Most used towers: likely home and work locations.",
                    "Consecutive records too far apart for the time gap (second SIM, wrong tower or forwarding?).",
                    "Answered night calls, numbers longer than 10 digits, short codes.",
                    "Chronological list of calls and SMS (first 1000 records).",
                    "Common contacts and shared IMEI between the first two CDR files you added."},
            {"Records, unique numbers and busiest towers for each dump.",
                    "Numbers seen on two or more different towers.",
                    "Numbers present in several dumps, i.e. at several incident sites.",
                    "Numbers with 3 or more records in the dumps."},
            {"Sessions, subscribers, IPs, domains and data volume.",
                    "Most contacted destination IPs and domains.",
                    "Lists sessions that match the filter (MSISDN, IP or domain).",
                    "Public IPs used by several subscribers: needs port and exact time to identify one user."}
    };

    /** Hint text for the filter box, per category. null = filter not used. */
    public static final String[] FILTER_HINT = {
            "Target number (blank = most frequent number)",
            null,
            "MSISDN, IP address or domain (optional)"
    };

    private static final int[] OFFSET = {0, 9, 13};

    public static int globalIndex(int category, int position) {
        return OFFSET[category] + position;
    }

    public static String run(int category, int position, String filterRaw,
                             List<Named<CdrRecord>> cdrs, List<Named<CdrRecord>> dumps, List<Named<IpdrRecord>> ipdrs) {
        int which = globalIndex(category, position);
        List<CdrRecord> merged = new ArrayList<>();
        for (Named<CdrRecord> n : cdrs) merged.addAll(n.items);
        String target = Util.normNumber(filterRaw);
        if (target.isEmpty() && which <= 7 && !merged.isEmpty()) target = CdrAnalyzer.detectTarget(merged);

        List<IpdrRecord> ipAll = new ArrayList<>();
        for (Named<IpdrRecord> n : ipdrs) ipAll.addAll(n.items);
        String ipFilter = filterRaw == null ? "" : filterRaw.trim();

        switch (which) {
            case 0:
                return CdrAnalyzer.summary(merged, target);
            case 1:
                return CdrAnalyzer.topContacts(merged, target, 50);
            case 2:
                return CdrAnalyzer.hourly(merged, target);
            case 3:
                return CdrAnalyzer.imeiAnalysis(merged, target);
            case 4:
                return CdrAnalyzer.towerUsage(merged, target, 50);
            case 5:
                return CdrAnalyzer.impossibleTravel(merged, target, 120);
            case 6:
                return CdrAnalyzer.special(merged, target);
            case 7:
                return CdrAnalyzer.timeline(merged, target, 1000);
            case 8:
                if (cdrs.size() < 2) return "Add two CDR files (one per target) to compare them.";
                return CdrAnalyzer.compare(cdrs.get(0).items, cdrs.get(0).name, cdrs.get(1).items, cdrs.get(1).name);
            case 9:
                return TowerAnalyzer.summary(dumps);
            case 10:
                return TowerAnalyzer.multiTower(dumps, 2);
            case 11:
                return TowerAnalyzer.commonAcrossDumps(dumps);
            case 12:
                return TowerAnalyzer.frequent(dumps, 3);
            case 13:
                return IpdrAnalyzer.summary(ipAll, ipFilter);
            case 14:
                return IpdrAnalyzer.topDestinations(ipAll, ipFilter, 25);
            case 15:
                return IpdrAnalyzer.search(ipAll, ipFilter, 2000);
            case 16:
                return IpdrAnalyzer.sharedIps(ipAll);
            default:
                return "Unknown analysis";
        }
    }

    /** Header placed on top of saved / shared reports. */
    public static String reportHeader(List<Named<CdrRecord>> c, List<Named<CdrRecord>> d, List<Named<IpdrRecord>> i) {
        StringBuilder sb = new StringBuilder();
        sb.append("CDR / IPDR ANALYSIS REPORT\n");
        sb.append("Generated: ").append(new SimpleDateFormat("dd-MM-yyyy HH:mm:ss", Locale.ENGLISH).format(new Date())).append('\n');
        sb.append("Source files:\n");
        for (Named<CdrRecord> n : c) sb.append("  CDR   : ").append(n.name).append(" (").append(n.items.size()).append(" rows)\n");
        for (Named<CdrRecord> n : d) sb.append("  TOWER : ").append(n.name).append(" (").append(n.items.size()).append(" rows)\n");
        for (Named<IpdrRecord> n : i) sb.append("  IPDR  : ").append(n.name).append(" (").append(n.items.size()).append(" rows)\n");
        sb.append("Note: findings are investigative leads. Verify against the original records before relying on them.\n");
        sb.append("==================================================================\n\n");
        return sb.toString();
    }
}
