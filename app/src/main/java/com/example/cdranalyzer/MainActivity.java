package com.example.cdranalyzer;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.res.AssetManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.example.cdranalyzer.core.Models.Named;
import com.example.cdranalyzer.core.Runner;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Single-screen analyser: 1) add CSV files  2) choose an analysis  3) read / copy / share / save the result.
 * All state lives in {@link Session}; this class only draws it ({@link #render()}) and reacts to taps.
 */
public class MainActivity extends AppCompatActivity {

    private static final int REQ_PICK = 100;   // + category (0 CDR, 1 tower, 2 IPDR)
    private static final int REQ_SAVE = 200;
    private static final int MAX_DISPLAY_CHARS = 150_000;  // keeps the TextView responsive; Save has everything
    private static final int MAX_CLIP_CHARS = 100_000;     // Android limits what can be copied / shared in one go

    private static final String[] SAMPLE_FILES = {"sample_cdr.csv", "sample_cdr_2.csv",
            "sample_tower_dump_A.csv", "sample_tower_dump_B.csv", "sample_ipdr.csv"};
    private static final int[] SAMPLE_KIND = {Runner.CAT_CDR, Runner.CAT_CDR,
            Runner.CAT_TOWER, Runner.CAT_TOWER, Runner.CAT_IPDR};

    private TextView tvCdrCount, tvTowerCount, tvIpdrCount, tvAnalysisDesc, tvRunHint, tvResultTitle, tvOutput;
    private TextView[] segments;
    private LinearLayout filesList, filesEmpty, cardResults;
    private EditText etFilter;
    private Spinner spinner;
    private Button btnRun, btnCopy, btnShare, btnSave;
    private ProgressBar progress;
    private ScrollView scroll;

    private int shownCategory = -1;
    private boolean rendering = false;
    private boolean scrollToResult = false;

    private final Runnable uiListener = new Runnable() {
        @Override
        public void run() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    render();
                }
            });
        }
    };

    // ================================================================== lifecycle
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.inflateMenu(R.menu.main);
        toolbar.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.action_sample) loadSamples();
            else if (id == R.id.action_help) showHelp();
            else if (id == R.id.action_clear) confirmClear();
            return true;
        });

        progress = findViewById(R.id.progress);
        scroll = findViewById(R.id.scroll);
        cardResults = findViewById(R.id.cardResults);
        tvCdrCount = findViewById(R.id.tvCdrCount);
        tvTowerCount = findViewById(R.id.tvTowerCount);
        tvIpdrCount = findViewById(R.id.tvIpdrCount);
        filesList = findViewById(R.id.filesList);
        filesEmpty = findViewById(R.id.filesEmpty);
        spinner = findViewById(R.id.spinner);
        tvAnalysisDesc = findViewById(R.id.tvAnalysisDesc);
        etFilter = findViewById(R.id.etFilter);
        btnRun = findViewById(R.id.btnRun);
        tvRunHint = findViewById(R.id.tvRunHint);
        tvResultTitle = findViewById(R.id.tvResultTitle);
        tvOutput = findViewById(R.id.tvOutput);
        btnCopy = findViewById(R.id.btnCopy);
        btnShare = findViewById(R.id.btnShare);
        btnSave = findViewById(R.id.btnSave);

        segments = new TextView[]{findViewById(R.id.segCdr), findViewById(R.id.segTower), findViewById(R.id.segIpdr)};
        for (int i = 0; i < segments.length; i++) {
            final int cat = i;
            segments[i].setOnClickListener(v -> selectCategory(cat));
        }

        findViewById(R.id.tileCdr).setOnClickListener(v -> pickFiles(Runner.CAT_CDR));
        findViewById(R.id.tileTower).setOnClickListener(v -> pickFiles(Runner.CAT_TOWER));
        findViewById(R.id.tileIpdr).setOnClickListener(v -> pickFiles(Runner.CAT_IPDR));
        findViewById(R.id.btnSample).setOnClickListener(v -> loadSamples());

        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                Session.analysisPos = position;
                updateDescription();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        etFilter.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (!rendering) Session.filter = s.toString();
            }
        });

        btnRun.setOnClickListener(v -> runAnalysis());
        btnCopy.setOnClickListener(v -> copyResult());
        btnShare.setOnClickListener(v -> shareResult());
        btnSave.setOnClickListener(v -> saveReport());
        findViewById(R.id.btnSmaller).setOnClickListener(v -> changeTextSize(-1f));
        findViewById(R.id.btnBigger).setOnClickListener(v -> changeTextSize(1f));
    }

    @Override
    protected void onResume() {
        super.onResume();
        Session.listener = uiListener;   // background tasks redraw the screen through this
        render();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (Session.listener == uiListener) Session.listener = null;
    }

    // ================================================================== drawing
    /** Draws the whole screen from {@link Session}. Safe to call any time on the UI thread. */
    private void render() {
        rendering = true;
        try {
            final int cat = Session.category;
            final boolean busy = Session.busy.get() > 0;

            // --- 1. data tiles + file list
            tvCdrCount.setText(countText(Session.cdrs));
            tvTowerCount.setText(countText(Session.dumps));
            tvIpdrCount.setText(countText(Session.ipdrs));
            rebuildFileList();

            // --- 2. category segments
            for (int i = 0; i < segments.length; i++) {
                boolean on = i == cat;
                int n = Session.fileCount(i);
                segments[i].setText(Runner.CATEGORY_LABEL[i] + (n > 0 ? "  ·  " + n : ""));
                segments[i].setBackgroundResource(on ? R.drawable.bg_segment_on : 0);
                segments[i].setTextColor(getColor(on ? R.color.on_primary : R.color.text_muted));
            }

            // --- analysis spinner (rebuilt only when the category changed)
            if (shownCategory != cat) {
                ArrayAdapter<String> adapter = new ArrayAdapter<>(this, R.layout.spinner_item, Runner.NAMES[cat]);
                adapter.setDropDownViewResource(R.layout.spinner_dropdown);
                spinner.setAdapter(adapter);
                spinner.setSelection(Math.min(Session.analysisPos, Runner.NAMES[cat].length - 1), false);
                shownCategory = cat;
            }
            updateDescription();

            // --- filter box
            String hint = Runner.FILTER_HINT[cat];
            etFilter.setEnabled(hint != null);
            etFilter.setAlpha(hint != null ? 1f : 0.5f);
            etFilter.setHint(hint != null ? hint : "No filter needed for this data type");
            if (!etFilter.getText().toString().equals(Session.filter)) etFilter.setText(Session.filter);

            // --- run button
            boolean has = Session.hasData(cat);
            btnRun.setEnabled(has && !busy);
            btnRun.setText(busy ? "Working…" : getString(R.string.btn_run));
            progress.setVisibility(busy ? View.VISIBLE : View.INVISIBLE);
            if (!has) {
                tvRunHint.setText("Add a " + Runner.CATEGORY_LABEL[cat] + " CSV file in step 1 to enable this.");
                tvRunHint.setVisibility(View.VISIBLE);
            } else {
                tvRunHint.setVisibility(View.GONE);
            }

            // --- 3. results
            String text = Session.resultText;
            boolean hasResult = !text.isEmpty();
            tvResultTitle.setText(hasResult ? Session.resultTitle : "No result yet");
            tvOutput.setTextSize(TypedValue.COMPLEX_UNIT_SP, Session.outputTextSp);
            if (hasResult) {
                tvOutput.setTextColor(getColor(R.color.text_primary));
                tvOutput.setText(text.length() > MAX_DISPLAY_CHARS
                        ? text.substring(0, MAX_DISPLAY_CHARS) + "\n\n... output shortened on screen. Use “Save .txt” for the complete report."
                        : text);
            } else {
                tvOutput.setTextColor(getColor(R.color.text_muted));
                tvOutput.setText(R.string.results_empty);
            }
            setEnabledLook(btnCopy, hasResult);
            setEnabledLook(btnShare, hasResult);
            setEnabledLook(btnSave, !Session.fullReport.isEmpty());

            if (scrollToResult && !busy) {
                scrollToResult = false;
                scroll.post(new Runnable() {
                    @Override
                    public void run() {
                        scroll.smoothScrollTo(0, Math.max(0, cardResults.getTop() - dp(34)));
                    }
                });
            }
        } finally {
            rendering = false;
        }
    }

    private void updateDescription() {
        int cat = Session.category;
        int pos = Math.min(Session.analysisPos, Runner.DESCRIPTIONS[cat].length - 1);
        tvAnalysisDesc.setText(Runner.DESCRIPTIONS[cat][pos]);
    }

    private void rebuildFileList() {
        filesList.removeAllViews();
        addFileRows(Session.cdrs, Runner.CAT_CDR);
        addFileRows(Session.dumps, Runner.CAT_TOWER);
        addFileRows(Session.ipdrs, Runner.CAT_IPDR);
        filesEmpty.setVisibility(Session.hasAnyData() ? View.GONE : View.VISIBLE);
    }

    private void addFileRows(final List<? extends Named<?>> list, int kind) {
        LayoutInflater inflater = LayoutInflater.from(this);
        for (final Named<?> n : list) {
            View row = inflater.inflate(R.layout.item_file, filesList, false);
            TextView badge = row.findViewById(R.id.fileBadge);
            badge.setText(kind == Runner.CAT_CDR ? "CDR" : kind == Runner.CAT_TOWER ? "TOWER" : "IPDR");
            badge.setBackgroundResource(kind == Runner.CAT_CDR ? R.drawable.badge_cdr
                    : kind == Runner.CAT_TOWER ? R.drawable.badge_tower : R.drawable.badge_ipdr);
            ((TextView) row.findViewById(R.id.fileName)).setText(n.name);
            String meta = n.items.size() + (kind == Runner.CAT_IPDR ? " sessions" : " records");
            if (n.skipped > 0) meta += " · " + n.skipped + " rows skipped";
            ((TextView) row.findViewById(R.id.fileMeta)).setText(meta);
            row.findViewById(R.id.fileRemove).setOnClickListener(v -> {
                list.remove(n);
                render();
            });
            filesList.addView(row);
        }
    }

    private static String countText(List<? extends Named<?>> list) {
        if (list.isEmpty()) return "No files";
        int rows = 0;
        for (Named<?> n : list) rows += n.items.size();
        return list.size() + (list.size() == 1 ? " file" : " files") + " · " + rows + " rows";
    }

    private static void setEnabledLook(View v, boolean enabled) {
        v.setEnabled(enabled);
        v.setAlpha(enabled ? 1f : 0.4f);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    // ================================================================== actions
    private void selectCategory(int cat) {
        if (Session.category == cat) return;
        Session.category = cat;
        Session.analysisPos = 0;
        render();
    }

    private void changeTextSize(float delta) {
        Session.outputTextSp = Math.max(8f, Math.min(18f, Session.outputTextSp + delta));
        render();
    }

    private void confirmClear() {
        if (!Session.hasAnyData() && Session.resultText.isEmpty()) {
            toast("Nothing to clear");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Clear all data?")
                .setMessage("This removes every loaded file and the current result from the app's memory. Your original files are not touched.")
                .setPositiveButton("Clear", (d, w) -> {
                    Session.clearAll();
                    shownCategory = -1;
                    render();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showHelp() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.help_title)
                .setMessage(R.string.help_text)
                .setPositiveButton(R.string.btn_ok, null)
                .show();
    }

    // ------------------------------------------------------------------ file picking / loading
    private void pickFiles(int cat) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*"); // CSV exports are reported with many different MIME types, so do not restrict
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, REQ_PICK + cat);
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != Activity.RESULT_OK || data == null) return;

        if (requestCode == REQ_SAVE) {
            if (data.getData() != null) writeReport(data.getData());
            return;
        }
        int kind = requestCode - REQ_PICK;
        if (kind < 0 || kind > 2) return;

        List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int k = 0; k < clip.getItemCount(); k++) uris.add(clip.getItemAt(k).getUri());
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        if (!uris.isEmpty()) loadFiles(kind, uris);
    }

    private void loadFiles(final int kind, final List<Uri> uris) {
        final ContentResolver cr = getApplicationContext().getContentResolver();
        Session.busy.incrementAndGet();
        render();
        Session.pool.execute(() -> {
            StringBuilder msg = new StringBuilder();
            for (Uri uri : uris) {
                String name = displayName(cr, uri);
                try (InputStream in = cr.openInputStream(uri)) {
                    msg.append(Importer.load(kind, name, in));
                } catch (Exception e) {
                    msg.append("✗ ").append(name).append(": ").append(e.getMessage()).append('\n');
                }
            }
            Session.setResult("Import log", msg.toString(), "");
            Session.category = kind;
            Session.analysisPos = 0;
            Session.busy.decrementAndGet();
            Session.changed();
        });
    }

    private void loadSamples() {
        final AssetManager am = getApplicationContext().getAssets();
        Session.busy.incrementAndGet();
        render();
        Session.pool.execute(() -> {
            StringBuilder msg = new StringBuilder();
            for (int i = 0; i < SAMPLE_FILES.length; i++) {
                String name = "(demo) " + SAMPLE_FILES[i];
                try (InputStream in = am.open("samples/" + SAMPLE_FILES[i])) {
                    msg.append(Importer.load(SAMPLE_KIND[i], name, in));
                } catch (Exception e) {
                    msg.append("✗ ").append(name).append(": ").append(e.getMessage()).append('\n');
                }
            }
            msg.append("\nDemo data is synthetic. Choose an analysis in step 2 and tap “Run analysis”.\n");
            Session.setResult("Demo data loaded", msg.toString(), "");
            Session.category = Runner.CAT_CDR;
            Session.analysisPos = 0;
            Session.busy.decrementAndGet();
            Session.changed();
        });
    }

    private static String displayName(ContentResolver cr, Uri uri) {
        String name = "file.csv";
        try (Cursor c = cr.query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0 && c.getString(i) != null) name = c.getString(i);
            }
        } catch (Exception ignored) {
        }
        return name;
    }

    // ------------------------------------------------------------------ analysis
    private void runAnalysis() {
        final int cat = Session.category;
        final int pos = Session.analysisPos;
        if (!Session.hasData(cat)) {
            toast("Add a " + Runner.CATEGORY_LABEL[cat] + " file first");
            return;
        }
        final String filter = etFilter.getText().toString().trim();
        Session.filter = filter;

        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(etFilter.getWindowToken(), 0);

        // Snapshots, so "Remove file" / "Clear all" during a run cannot disturb the worker thread.
        final List<Named<com.example.cdranalyzer.core.Models.CdrRecord>> cdrs = new ArrayList<>(Session.cdrs);
        final List<Named<com.example.cdranalyzer.core.Models.CdrRecord>> dumps = new ArrayList<>(Session.dumps);
        final List<Named<com.example.cdranalyzer.core.Models.IpdrRecord>> ipdrs = new ArrayList<>(Session.ipdrs);

        Session.busy.incrementAndGet();
        scrollToResult = true;
        render();
        Session.pool.execute(() -> {
            String out;
            try {
                out = Runner.run(cat, pos, filter, cdrs, dumps, ipdrs);
            } catch (Throwable t) {
                out = "Analysis failed: " + t;
            }
            Session.setResult(Runner.CATEGORY_LABEL[cat] + " · " + Runner.NAMES[cat][pos],
                    out, Runner.reportHeader(cdrs, dumps, ipdrs) + out);
            Session.busy.decrementAndGet();
            Session.changed();
        });
    }

    // ------------------------------------------------------------------ copy / share / save
    private static String limited(String s) {
        return s.length() > MAX_CLIP_CHARS ? s.substring(0, MAX_CLIP_CHARS) : s;
    }

    private String shareText() {
        return !Session.fullReport.isEmpty() ? Session.fullReport : Session.resultText;
    }

    private void copyResult() {
        String text = shareText();
        if (text.isEmpty()) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return;
        cm.setPrimaryClip(ClipData.newPlainText("analysis", limited(text)));
        toast(text.length() > MAX_CLIP_CHARS ? "Copied the first 100,000 characters. Use Save .txt for everything." : "Copied");
    }

    private void shareResult() {
        String text = shareText();
        if (text.isEmpty()) return;
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, Session.resultTitle);
        send.putExtra(Intent.EXTRA_TEXT, limited(text));
        startActivity(Intent.createChooser(send, "Share report"));
        if (text.length() > MAX_CLIP_CHARS) toast("Shared the first 100,000 characters. Use Save .txt for everything.");
    }

    private void saveReport() {
        if (Session.fullReport.isEmpty()) {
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

    @SuppressWarnings("deprecation")
    private void writeReport(final Uri uri) {
        final String report = Session.fullReport;
        final ContentResolver cr = getApplicationContext().getContentResolver();
        Session.pool.execute(() -> {
            String result;
            try (OutputStream os = cr.openOutputStream(uri)) {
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
