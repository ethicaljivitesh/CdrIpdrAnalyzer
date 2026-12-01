import com.example.cdranalyzer.core.*;
import com.example.cdranalyzer.core.Models.*;
import java.io.*;
import java.util.*;

/** Desktop test of the analysis engine:  java -cp out CoreTest samples/ */
public class CoreTest {
    static <T> List<T> ok(ParseResult<T> r, String n) {
        System.out.println("[" + n + "] rows=" + r.totalRows + " ok=" + r.records.size() + " skipped=" + r.skippedRows
                + (r.error != null ? " ERROR=" + r.error : "") + "\n   cols: " + r.columnsFound);
        return r.records;
    }
    public static void main(String[] a) throws Exception {
        String d = a[0];
        List<CdrRecord> c1 = ok(Parsers.parseCdr(new FileInputStream(d + "sample_cdr.csv")), "cdr1");
        List<CdrRecord> c2 = ok(Parsers.parseCdr(new FileInputStream(d + "sample_cdr_2.csv")), "cdr2");
        List<CdrRecord> tA = ok(Parsers.parseCdr(new FileInputStream(d + "sample_tower_dump_A.csv")), "towerA");
        List<CdrRecord> tB = ok(Parsers.parseCdr(new FileInputStream(d + "sample_tower_dump_B.csv")), "towerB");
        List<IpdrRecord> ip = ok(Parsers.parseIpdr(new FileInputStream(d + "sample_ipdr.csv")), "ipdr");
        String t = CdrAnalyzer.detectTarget(c1);
        System.out.println("target=" + t + "\n");
        System.out.println(CdrAnalyzer.summary(c1, t));
        System.out.println(CdrAnalyzer.topContacts(c1, t, 5));
        System.out.println(CdrAnalyzer.hourly(c1, t));
        System.out.println(CdrAnalyzer.imeiAnalysis(c1, t));
        System.out.println(CdrAnalyzer.towerUsage(c1, t, 10));
        System.out.println(CdrAnalyzer.impossibleTravel(c1, t, 120));
        System.out.println(CdrAnalyzer.special(c1, t));
        System.out.println(CdrAnalyzer.timeline(c1, t, 5));
        System.out.println(CdrAnalyzer.compare(c1, "cdr1", c2, "cdr2"));
        List<Named<CdrRecord>> dumps = new ArrayList<>();
        dumps.add(new Named<>("A", tA, 0));
        dumps.add(new Named<>("B", tB, 0));
        System.out.println(TowerAnalyzer.summary(dumps));
        System.out.println(TowerAnalyzer.commonAcrossDumps(dumps));
        List<Named<CdrRecord>> both = new ArrayList<>(dumps);
        System.out.println(TowerAnalyzer.multiTower(both, 2));
        System.out.println(TowerAnalyzer.frequent(dumps, 3));
        System.out.println(IpdrAnalyzer.summary(ip, ""));
        System.out.println(IpdrAnalyzer.topDestinations(ip, "", 4));
        System.out.println(IpdrAnalyzer.search(ip, "scam-loan", 3));
        System.out.println(IpdrAnalyzer.sharedIps(ip));
    }
}
