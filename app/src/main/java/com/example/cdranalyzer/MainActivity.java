package com.example.cdranalyzer;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.cdranalyzer.core.CdrAnalyzer;
import com.example.cdranalyzer.core.IpdrAnalyzer;
import com.example.cdranalyzer.core.Models.CdrRecord;
import com.example.cdranalyzer.core.Models.IpdrRecord;
import com.example.cdranalyzer.core.Models.Named;
import com.example.cdranalyzer.core.Models.ParseResult;
import com.example.cdranalyzer.core.Parsers;
import com.example.cdranalyzer.core.TowerAnalyzer;
import com.example.cdranalyzer.core.Util;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Single-screen CDR / Tower-dump / IPDR analyser.
 * Flow: add one or more CSV files -> choose an analysis -> Run -> (optional) Save report.
 * Parsing and analysis run on a background thread; everything is offline.
 */
public class MainActivity extends AppCompatActivity {

    private static final int REQ_CDR = 101, REQ_TOWER = 102, REQ_IPDR = 103, REQ_SAVE = 104;
    private static final int MAX_DISPLAY_CHARS = 150_000; // keep TextView responsive; Save report has everything

    private final List<Named<CdrRecord>> cdrs = new CopyOnWriteArrayList<>(); // written by the loader thread, read by the UI thread
    private final List<Named<CdrRecord>> dumps = new CopyOnWriteArrayList<>();
    private final List<Named<IpdrRecord>> ipdrs = new CopyOnWriteArrayList<>();
    private final ExecutorService pool = Executors.newSingleThreadExecutor();

    private TextView tvStatus, tvOutput;
    private EditText etFilter;
    private Spinner spinner;
    private ProgressBar progress;
    private String lastReport = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = findViewById(R.id.tvStatus);
        tvOutput = findViewById(R.id.tvOutput);
        etFilter = findViewById(R.id.etFilter);
        spinner = findViewById(R.id.spinner);
        progress = findViewById(R.id.progress);

        ArrayAdapter<CharSequence> ad = ArrayAdapter.createFromResource(
                this, R.array.analyses, android.R.layout.simple_spinner_item);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(ad);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                // nothing: the analysis runs when the user presses "Run analysis"
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        ((Button) findViewById(R.id.btnCdr)).setOnClickListener(v -> pickFiles(REQ_CDR));
        ((Button) findViewById(R.id.btnTower)).setOnClickListener(v -> pickFiles(REQ_TOWER));
        ((Button) findViewById(R.id.btnIpdr)).setOnClickListener(v -> pickFiles(REQ_IPDR));
        ((Button) findViewById(R.id.btnRun)).setOnClickListener(v -> runAnalysis());
        ((Button) findViewById(R.id.btnSave)).setOnClickListener(v -> saveReport());
        ((Button) findViewById(R.id.btnClear)).setOnClickListener(v -> clearAll());
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        pool.shutdownNow();
    }

    // ------------------------------------------------------------------ file picking
    private void pickFiles(int req) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*"); // CSV exports are reported with many MIME types, so do not restrict
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, req);
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != Activity.RESULT_OK || data == null) return;

        if (requestCode == REQ_SAVE) {
            Uri uri = data.getData();
            if (uri != null) writeReport(uri);
            return;
        }

        final List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int k = 0; k < clip.getItemCount(); k++) uris.add(clip.getItemAt(k).getUri());
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        if (uris.isEmpty()) return;
        loadFiles(requestCode, uris);
    }

    private void loadFiles(final int kind, final List<Uri> uris) {
        progress.setVisibility(View.VISIBLE);
        pool.execute(() -> {
            final StringBuilder msg = new StringBuilder();
            for (Uri uri : uris) {
                String name = displayName(uri);
                if (name.toLowerCase(Locale.ENGLISH).matches(".*\\.(xlsx|xls|pdf|zip)$")) {
                    msg.append("✗ ").append(name).append(": convert to CSV first (Excel: Save As > CSV).\n");
                    continue;
                }
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) {
                        msg.append("✗ ").append(name).append(": cannot open\n");
                        continue;
                    }
                    if (kind == REQ_IPDR) {
                        ParseResult<IpdrRecord> r = Parsers.parseIpdr(in);
                        if (r.error != null) {
                            msg.append("✗ ").append(name).append(": ").append(r.error).append('\n');
                        } else {
                            ipdrs.add(new Named<>(name, r.records, r.skippedRows));
                            msg.append("✓ ").append(name).append(": ").append(r.records.size()).append(" sessions");
                            if (r.skippedRows > 0) msg.append(" (").append(r.skippedRows).append(" rows skipped)");
                            msg.append('\n');
                        }
                    } else {
                        ParseResult<CdrRecord> r = Parsers.parseCdr(in);
                        if (r.error != null) {
                            msg.append("✗ ").append(name).append(": ").append(r.error).append('\n');
                        } else {
                            (kind == REQ_TOWER ? dumps : cdrs).add(new Named<>(name, r.records, r.skippedRows));
                            msg.append("✓ ").append(name).append(": ").append(r.records.size()).append(" records");
                            if (r.skippedRows > 0) msg.append(" (").append(r.skippedRows).append(" rows skipped)");
                            msg.append('\n');
                        }
                    }
                } catch (Exception e) {
                    msg.append("✗ ").append(name).append(": ").append(e.getMessage()).append('\n');
                }
            }
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                refreshStatus();
                show(msg.toString());
            });
        });
    }

    private String displayName(Uri uri) {
        String name = "file";
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) name = c.getString(i);
            }
        } catch (Exception ignored) {
        }
        return name;
    }

    private void refreshStatus() {
        if (cdrs.isEmpty() && dumps.isEmpty() && ipdrs.isEmpty()) {
            tvStatus.setText(R.string.status_none);
            return;
        }
        tvStatus.setText("CDR files: " + cdrs.size() + "   Tower dumps: " + dumps.size()
                + "   IPDR files: " + ipdrs.size());
    }

    private void clearAll() {
        cdrs.clear();
        dumps.clear();
        ipdrs.clear();
        lastReport = "";
        tvOutput.setText("");
        refreshStatus();
    }

    // ------------------------------------------------------------------ analysis
    private void runAnalysis() {
        final int which = spinner.getSelectedItemPosition();
        final String filterRaw = etFilter.getText().toString().trim();
        // Snapshot the lists so the worker thread is not affected by a later "Clear all".
        final List<Named<CdrRecord>> cdrSnap = new ArrayList<>(cdrs);
        final List<Named<CdrRecord>> dumpSnap = new ArrayList<>(dumps);
        final List<Named<IpdrRecord>> ipSnap = new ArrayList<>(ipdrs);

        if (which <= 8 && cdrSnap.isEmpty()) {
            toast("Add a CDR file first");
            return;
        }
        if (which >= 9 && which <= 12 && dumpSnap.isEmpty()) {
            toast("Add a tower dump file first");
            return;
        }
        if (which >= 13 && ipSnap.isEmpty()) {
            toast("Add an IPDR file first");
            return;
        }

        progress.setVisibility(View.VISIBLE);
        pool.execute(() -> {
            String out;
            try {
                out = analyse(which, filterRaw, cdrSnap, dumpSnap, ipSnap);
            } catch (Throwable t) {
                out = "Analysis failed: " + t;
            }
            final String text = out;
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                lastReport = header(cdrSnap, dumpSnap, ipSnap) + text;
                show(text);
            });
        });
    }

    private String analyse(int which, String filterRaw, List<Named<CdrRecord>> cdrSnap,
                           List<Named<CdrRecord>> dumpSnap, List<Named<IpdrRecord>> ipSnap) {
        // CDR analyses run on all loaded CDR files merged together (e.g. several months of one target).
        List<CdrRecord> merged = new ArrayList<>();
        for (Named<CdrRecord> n : cdrSnap) merged.addAll(n.items);
        String target = Util.normNumber(filterRaw);
        if (target.isEmpty() && which <= 7 && !merged.isEmpty()) target = CdrAnalyzer.detectTarget(merged);

        List<IpdrRecord> ipAll = new ArrayList<>();
        for (Named<IpdrRecord> n : ipSnap) ipAll.addAll(n.items);
        String ipFilter = filterRaw; // IPDR filter keeps the raw text (IPs, domains)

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
                if (cdrSnap.size() < 2) return "Load two CDR files (one per target) to compare them.";
                return CdrAnalyzer.compare(cdrSnap.get(0).items, cdrSnap.get(0).name,
                        cdrSnap.get(1).items, cdrSnap.get(1).name);
            case 9:
                return TowerAnalyzer.summary(dumpSnap);
            case 10:
                return TowerAnalyzer.multiTower(dumpSnap, 2);
            case 11:
                return TowerAnalyzer.commonAcrossDumps(dumpSnap);
            case 12:
                return TowerAnalyzer.frequent(dumpSnap, 3);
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

    private String header(List<Named<CdrRecord>> c, List<Named<CdrRecord>> d, List<Named<IpdrRecord>> i) {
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

    // ------------------------------------------------------------------ output / save
    private void show(String text) {
        if (text.length() > MAX_DISPLAY_CHARS) {
            text = text.substring(0, MAX_DISPLAY_CHARS) + "\n\n... output truncated on screen. Use 'Save report' for the full text.";
        }
        tvOutput.setText(text);
    }

    private void saveReport() {
        if (lastReport.isEmpty()) {
            toast("Run an analysis first");
            return;
        }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TITLE, "analysis_report_"
                + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ENGLISH).format(new Date()) + ".txt");
        startActivityForResult(i, REQ_SAVE);
    }

    private void writeReport(final Uri uri) {
        final String report = lastReport;
        pool.execute(() -> {
            String result;
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new IllegalStateException("cannot open destination");
                os.write(report.getBytes(StandardCharsets.UTF_8));
                result = "Report saved";
            } catch (Exception e) {
                result = "Save failed: " + e.getMessage();
            }
            final String r = result;
            runOnUiThread(() -> toast(r));
        });
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
