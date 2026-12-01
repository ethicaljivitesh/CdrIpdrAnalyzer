package com.example.cdranalyzer.core;

import java.util.ArrayList;
import java.util.List;

/** Plain data classes. */
public final class Models {
    private Models() {}

    /** One CDR row, or one tower-dump row (same shape). */
    public static class CdrRecord {
        public String aParty = "";   // calling / subscriber number
        public String bParty = "";   // called / other party
        public String type = "";     // CALL-IN, CALL-OUT, SMS-IN, SMS-OUT or raw text
        public long time = -1;       // epoch ms
        public long durationSec = 0;
        public String imei = "";
        public String imsi = "";
        public String cellId = "";
        public String address = "";
        public double lat = Double.NaN;
        public double lon = Double.NaN;

        public boolean hasGeo() {
            return !Double.isNaN(lat) && !Double.isNaN(lon) && !(lat == 0 && lon == 0);
        }

        public boolean isSms() {
            return type.startsWith("SMS");
        }

        public String towerKey() {
            if (!cellId.isEmpty()) return cellId;
            return address;
        }
    }

    public static class IpdrRecord {
        public String msisdn = "";
        public String privateIp = "";
        public String publicIp = "";
        public String srcPort = "";
        public String destIp = "";
        public String destPort = "";
        public String domain = "";
        public String protocol = "";
        public long start = -1;
        public long end = -1;
        public long upBytes = 0;
        public long downBytes = 0;
    }

    public static class Named<T> {
        public final String name;
        public final List<T> items;
        public int skipped;

        public Named(String name, List<T> items, int skipped) {
            this.name = name;
            this.items = items;
            this.skipped = skipped;
        }
    }

    /** Parser output with diagnostics so the investigator knows what was (not) understood. */
    public static class ParseResult<T> {
        public final List<T> records = new ArrayList<>();
        public int totalRows = 0;
        public int skippedRows = 0;
        public String columnsFound = "";
        public String error = null;
    }
}
