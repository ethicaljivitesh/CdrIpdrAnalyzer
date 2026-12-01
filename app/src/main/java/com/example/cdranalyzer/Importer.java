package com.example.cdranalyzer;

import com.example.cdranalyzer.core.Models.CdrRecord;
import com.example.cdranalyzer.core.Models.IpdrRecord;
import com.example.cdranalyzer.core.Models.Named;
import com.example.cdranalyzer.core.Models.ParseResult;
import com.example.cdranalyzer.core.Parsers;
import com.example.cdranalyzer.core.Runner;

import java.io.InputStream;
import java.util.Locale;

/** Parses one CSV stream and adds it to the Session. Pure Java; returns a one-line status message. */
final class Importer {
    private Importer() {}

    static String load(int kind, String name, InputStream in) {
        String lower = name.toLowerCase(Locale.ENGLISH);
        if (lower.endsWith(".xlsx") || lower.endsWith(".xls") || lower.endsWith(".pdf") || lower.endsWith(".zip")) {
            return "✗ " + name + ": not a CSV file. In Excel use Save As > CSV, then add it again.\n";
        }
        if (in == null) return "✗ " + name + ": cannot open the file.\n";
        try {
            if (kind == Runner.CAT_IPDR) {
                ParseResult<IpdrRecord> r = Parsers.parseIpdr(in);
                if (r.error != null) return "✗ " + name + ": " + r.error + "\n";
                Session.ipdrs.add(new Named<>(name, r.records, r.skippedRows));
                return ok(name, r.records.size(), "sessions", r.skippedRows);
            }
            ParseResult<CdrRecord> r = Parsers.parseCdr(in);
            if (r.error != null) return "✗ " + name + ": " + r.error + "\n";
            (kind == Runner.CAT_TOWER ? Session.dumps : Session.cdrs).add(new Named<>(name, r.records, r.skippedRows));
            return ok(name, r.records.size(), "records", r.skippedRows);
        } catch (Throwable t) {
            return "✗ " + name + ": " + t + "\n";
        }
    }

    private static String ok(String name, int rows, String what, int skipped) {
        String s = "✓ " + name + ": " + rows + " " + what;
        if (skipped > 0) s += " (" + skipped + " unreadable rows skipped)";
        return s + "\n";
    }
}
