package com.example.cdranalyzer.core;

import com.example.cdranalyzer.core.Models.CdrRecord;
import com.example.cdranalyzer.core.Models.IpdrRecord;
import com.example.cdranalyzer.core.Models.ParseResult;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Flexible column-name based parsers for CDR / tower dump / IPDR CSV exports. */
public final class Parsers {
    private Parsers() {}

    // ---- header aliases (already normalised with Util.key) ----
    static final String[] A = {"anumber", "aparty", "callingnumber", "calling", "caller", "msisdn", "mobilenumber", "targetnumber", "source", "from", "subscriber", "number"};
    static final String[] B = {"bnumber", "bparty", "callednumber", "called", "dialed", "dialledno", "otherparty", "destination", "to", "bpartynumber"};
    static final String[] TYPE = {"calltype", "type", "calltypeid", "usagetype", "service", "callcategory", "direction"};
    static final String[] DUR = {"duration", "callduration", "durationsec", "durationsecs", "seconds", "callduratioinsec"};
    static final String[] DT = {"datetime", "starttime", "timestamp", "callstarttime", "datetimeofcall", "calldatetime", "calldateandtime"};
    static final String[] DATE = {"date", "calldate", "startdate"};
    static final String[] TIME = {"time", "calltime"};
    static final String[] IMEI = {"imei", "firstimei", "imeinumber", "aimei"};
    static final String[] IMSI = {"imsi", "firstimsi", "imsinumber"};
    static final String[] CELL = {"cellid", "firstcellid", "cellidfirst", "cgi", "firstcgi", "towerid", "cellidcgi", "lacci", "cellname"};
    static final String[] LAT = {"lat", "latitude", "firstcelllat", "celllat", "towerlat"};
    static final String[] LON = {"lon", "lng", "long", "longitude", "firstcelllong", "firstcelllon", "celllong", "towerlong"};
    static final String[] ADDR = {"address", "firstcelladdress", "celladdress", "towerlocation", "location", "site", "siteaddress", "toweraddress"};

    static final String[] I_MSISDN = {"msisdn", "mobilenumber", "subscriber", "subscribernumber", "anumber", "number"};
    static final String[] I_PRIV = {"privateip", "privateipaddress", "sourceip", "srcip", "ipaddress", "assignedip"};
    static final String[] I_PUB = {"publicip", "publicipaddress", "natip", "translatedip", "sourcepublicip", "srcpublicip"};
    static final String[] I_SPORT = {"sourceport", "srcport", "publicport", "sport", "natport", "sourceportpublic"};
    static final String[] I_DIP = {"destinationip", "destip", "dstip", "destinationipaddress", "destip4"};
    static final String[] I_DPORT = {"destinationport", "destport", "dstport", "dport"};
    static final String[] I_DOMAIN = {"url", "domain", "host", "hostname", "website", "destinationdomain", "sni"};
    static final String[] I_PROTO = {"protocol", "proto"};
    static final String[] I_START = {"starttime", "sessionstarttime", "starttimestamp", "datetime", "timestamp", "starttimeoflogin", "logintime"};
    static final String[] I_END = {"endtime", "sessionendtime", "endtimestamp", "logouttime"};
    static final String[] I_UP = {"upload", "uploadbytes", "bytesup", "bytessent", "uplinkbytes", "uplinkvolume"};
    static final String[] I_DOWN = {"download", "downloadbytes", "bytesdown", "bytesreceived", "downlinkbytes", "downlinkvolume"};

    private static Set<String> known(String[]... groups) {
        Set<String> s = new HashSet<>();
        for (String[] g : groups) s.addAll(Arrays.asList(g));
        return s;
    }

    // ------------------------------------------------------------------ CDR / tower dump
    public static ParseResult<CdrRecord> parseCdr(InputStream in) {
        ParseResult<CdrRecord> res = new ParseResult<>();
        try {
            TableReader.Table t = TableReader.read(in, known(A, B, TYPE, DUR, DT, DATE, IMEI, IMSI, CELL, LAT, LON, ADDR));
            if (t.index.isEmpty()) {
                res.error = "No recognisable header row found. Expected columns like A-Party, B-Party, Date/Time, Duration, IMEI, Cell ID.";
                return res;
            }
            int a = TableReader.find(t, A), b = TableReader.find(t, B), ty = TableReader.find(t, TYPE),
                    du = TableReader.find(t, DUR), dt = TableReader.find(t, DT), d = TableReader.find(t, DATE),
                    tm = TableReader.find(t, TIME), ie = TableReader.find(t, IMEI), is = TableReader.find(t, IMSI),
                    ce = TableReader.find(t, CELL), la = TableReader.find(t, LAT), lo = TableReader.find(t, LON),
                    ad = TableReader.find(t, ADDR);
            // "Date" column that also holds time -> treat as datetime
            if (dt < 0 && d >= 0 && tm < 0) {
                dt = d;
                d = -1;
            }
            res.columnsFound = "A=" + a + " B=" + b + " type=" + ty + " dur=" + du + " datetime=" + dt
                    + " date=" + d + " time=" + tm + " imei=" + ie + " imsi=" + is + " cell=" + ce
                    + " lat=" + la + " lon=" + lo + " addr=" + ad;
            Util.DateParser dp = new Util.DateParser();
            for (String[] row : t.rows) {
                res.totalRows++;
                CdrRecord r = new CdrRecord();
                r.aParty = Util.normNumber(TableReader.get(row, a));
                r.bParty = Util.normNumber(TableReader.get(row, b));
                String ts = dt >= 0 ? TableReader.get(row, dt)
                        : (TableReader.get(row, d) + " " + TableReader.get(row, tm)).trim();
                r.time = dp.parse(ts);
                if (r.time < 0 && r.aParty.isEmpty() && r.bParty.isEmpty()) {
                    res.skippedRows++;
                    continue;
                }
                r.type = normType(TableReader.get(row, ty));
                r.durationSec = parseLong(TableReader.get(row, du));
                r.imei = digits(TableReader.get(row, ie));
                r.imsi = digits(TableReader.get(row, is));
                r.cellId = TableReader.get(row, ce);
                r.address = TableReader.get(row, ad);
                r.lat = parseDouble(TableReader.get(row, la));
                r.lon = parseDouble(TableReader.get(row, lo));
                res.records.add(r);
            }
        } catch (IOException e) {
            res.error = "Read error: " + e.getMessage();
        }
        return res;
    }

    static String normType(String raw) {
        String s = raw.toUpperCase(Locale.ENGLISH).trim();
        if (s.isEmpty()) return "";
        boolean sms = s.contains("SMS") || s.contains("MESSAGE");
        boolean in = s.contains("INCOMING") || s.endsWith("IN") || s.contains("MT") || s.contains("RECEIVED") || s.equals("I");
        boolean out = s.contains("OUTGOING") || s.endsWith("OUT") || s.contains("MO") || s.contains("SENT") || s.equals("O");
        if (sms) return in ? "SMS-IN" : out ? "SMS-OUT" : "SMS";
        if (in) return "CALL-IN";
        if (out) return "CALL-OUT";
        return s;
    }

    // ------------------------------------------------------------------ IPDR
    public static ParseResult<IpdrRecord> parseIpdr(InputStream in) {
        ParseResult<IpdrRecord> res = new ParseResult<>();
        try {
            TableReader.Table t = TableReader.read(in, known(I_MSISDN, I_PRIV, I_PUB, I_SPORT, I_DIP, I_DPORT, I_DOMAIN, I_START, I_END, I_UP, I_DOWN));
            if (t.index.isEmpty()) {
                res.error = "No recognisable header row found. Expected columns like MSISDN, Private IP, Public IP, Source Port, Destination IP, Start Time.";
                return res;
            }
            int ms = TableReader.find(t, I_MSISDN), pr = TableReader.find(t, I_PRIV), pu = TableReader.find(t, I_PUB),
                    sp = TableReader.find(t, I_SPORT), di = TableReader.find(t, I_DIP), dp = TableReader.find(t, I_DPORT),
                    dm = TableReader.find(t, I_DOMAIN), pt = TableReader.find(t, I_PROTO), st = TableReader.find(t, I_START),
                    en = TableReader.find(t, I_END), up = TableReader.find(t, I_UP), dn = TableReader.find(t, I_DOWN);
            res.columnsFound = "msisdn=" + ms + " privIP=" + pr + " pubIP=" + pu + " sport=" + sp + " dIP=" + di
                    + " dport=" + dp + " domain=" + dm + " start=" + st + " end=" + en + " up=" + up + " down=" + dn;
            Util.DateParser d = new Util.DateParser();
            for (String[] row : t.rows) {
                res.totalRows++;
                IpdrRecord r = new IpdrRecord();
                r.msisdn = Util.normNumber(TableReader.get(row, ms));
                r.privateIp = TableReader.get(row, pr);
                r.publicIp = TableReader.get(row, pu);
                r.srcPort = TableReader.get(row, sp);
                r.destIp = TableReader.get(row, di);
                r.destPort = TableReader.get(row, dp);
                r.domain = TableReader.get(row, dm).toLowerCase(Locale.ENGLISH);
                r.protocol = TableReader.get(row, pt);
                r.start = d.parse(TableReader.get(row, st));
                r.end = d.parse(TableReader.get(row, en));
                r.upBytes = parseLong(TableReader.get(row, up));
                r.downBytes = parseLong(TableReader.get(row, dn));
                if (r.start < 0 && r.msisdn.isEmpty() && r.publicIp.isEmpty() && r.destIp.isEmpty()) {
                    res.skippedRows++;
                    continue;
                }
                res.records.add(r);
            }
        } catch (IOException e) {
            res.error = "Read error: " + e.getMessage();
        }
        return res;
    }

    // ------------------------------------------------------------------ helpers
    static long parseLong(String s) {
        if (s == null) return 0;
        s = s.trim().replace(",", "");
        if (s.isEmpty()) return 0;
        try {
            if (s.contains(":")) { // hh:mm:ss duration
                String[] p = s.split(":");
                long v = 0;
                for (String x : p) v = v * 60 + Long.parseLong(x.trim());
                return v;
            }
            return (long) Double.parseDouble(s);
        } catch (Exception e) {
            return 0;
        }
    }

    static double parseDouble(String s) {
        try {
            return s == null || s.trim().isEmpty() ? Double.NaN : Double.parseDouble(s.trim());
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    static String digits(String s) {
        return s == null ? "" : s.replaceAll("[^0-9]", "");
    }
}
