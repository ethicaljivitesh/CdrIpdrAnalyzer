package com.example.cdranalyzer;

import com.example.cdranalyzer.core.Runner;
import java.io.*;

/** Desktop test: loads the sample CSVs through Importer/Session and runs every analysis.
 *  javac -d out app/src/main/java/com/example/cdranalyzer/core/*.java app/src/main/java/com/example/cdranalyzer/Session.java \
 *        app/src/main/java/com/example/cdranalyzer/Importer.java tools/AllAnalysesTest.java
 *  java -cp out com.example.cdranalyzer.AllAnalysesTest samples/ */
public class AllAnalysesTest {
    public static void main(String[] a) throws Exception {
        String d = a[0];
        String[] files = {"sample_cdr.csv", "sample_cdr_2.csv", "sample_tower_dump_A.csv", "sample_tower_dump_B.csv", "sample_ipdr.csv"};
        int[] kinds = {0, 0, 1, 1, 2};
        for (int i = 0; i < files.length; i++) System.out.print(Importer.load(kinds[i], "(demo) " + files[i], new FileInputStream(d + files[i])));
        // bad inputs
        System.out.print(Importer.load(0, "book.xlsx", new ByteArrayInputStream(new byte[]{'P', 'K'})));
        System.out.print(Importer.load(0, "junk.csv", new ByteArrayInputStream("hello\nworld".getBytes())));
        System.out.print(Importer.load(2, "empty.csv", new ByteArrayInputStream(new byte[0])));
        int fail = 0, total = 0;
        for (int cat = 0; cat < 3; cat++) {
            for (int pos = 0; pos < Runner.NAMES[cat].length; pos++) {
                total++;
                String filter = cat == 2 && pos == 2 ? "scam-loan" : cat == 0 ? "9000000001" : "";
                String out = Runner.run(cat, pos, filter, Session.cdrs, Session.dumps, Session.ipdrs);
                boolean bad = out == null || out.trim().isEmpty() || out.startsWith("Analysis failed") || out.startsWith("Unknown");
                if (Runner.DESCRIPTIONS[cat].length != Runner.NAMES[cat].length) { bad = true; System.out.println("desc/name length mismatch cat " + cat); }
                System.out.println((bad ? "FAIL " : "ok   ") + Runner.CATEGORY_LABEL[cat] + " / " + Runner.NAMES[cat][pos] + "  (" + (out == null ? 0 : out.length()) + " chars)");
                if (bad) fail++;
            }
        }
        // category with no loaded data / blank filters must not crash
        Session.clearAll();
        for (int cat = 0; cat < 3; cat++) for (int pos = 0; pos < Runner.NAMES[cat].length; pos++) {
            String o = Runner.run(cat, pos, "", Session.cdrs, Session.dumps, Session.ipdrs);
            if (o == null || o.startsWith("Analysis failed")) { fail++; System.out.println("FAIL on empty data: " + cat + "/" + pos + " " + o); }
        }
        System.out.println("\nanalyses: " + total + "  failures: " + fail + "  (also ran all with empty data)");
        System.out.println(Runner.run(0, 8, "", Session.cdrs, Session.dumps, Session.ipdrs));
        System.exit(fail == 0 ? 0 : 1);
    }
}
