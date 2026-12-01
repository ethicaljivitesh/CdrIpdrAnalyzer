package com.example.cdranalyzer;

import com.example.cdranalyzer.core.Models.CdrRecord;
import com.example.cdranalyzer.core.Models.IpdrRecord;
import com.example.cdranalyzer.core.Models.Named;
import com.example.cdranalyzer.core.Runner;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-memory app state. It lives in static fields so rotating the phone, or Android recreating the
 * Activity (for example when dark mode is switched), does not lose the loaded files or the last result.
 * Nothing here is ever written to disk; "Clear all data" empties it. Pure Java (no Android classes).
 */
final class Session {
    private Session() {}

    static final List<Named<CdrRecord>> cdrs = new CopyOnWriteArrayList<>();
    static final List<Named<CdrRecord>> dumps = new CopyOnWriteArrayList<>();
    static final List<Named<IpdrRecord>> ipdrs = new CopyOnWriteArrayList<>();

    static final ExecutorService pool = Executors.newSingleThreadExecutor();
    static final AtomicInteger busy = new AtomicInteger();

    // UI selections
    static volatile int category = Runner.CAT_CDR;
    static volatile int analysisPos = 0;
    static volatile String filter = "";
    static volatile float outputTextSp = 11f;

    // last result
    static volatile String resultTitle = "";
    static volatile String resultText = "";   // what is shown (may also be an import log)
    static volatile String fullReport = "";   // header + analysis; used by Save

    /** Set by the visible Activity; called from any thread when state changed. */
    static volatile Runnable listener;

    static void changed() {
        Runnable r = listener;
        if (r != null) r.run();
    }

    static int fileCount(int cat) {
        return cat == Runner.CAT_CDR ? cdrs.size() : cat == Runner.CAT_TOWER ? dumps.size() : ipdrs.size();
    }

    static boolean hasData(int cat) {
        return fileCount(cat) > 0;
    }

    static boolean hasAnyData() {
        return !cdrs.isEmpty() || !dumps.isEmpty() || !ipdrs.isEmpty();
    }

    static void setResult(String title, String text, String report) {
        resultTitle = title;
        resultText = text;
        fullReport = report;
    }

    static void clearAll() {
        cdrs.clear();
        dumps.clear();
        ipdrs.clear();
        setResult("", "", "");
        category = Runner.CAT_CDR;
        analysisPos = 0;
        filter = "";
    }
}
