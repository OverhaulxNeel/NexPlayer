package neel.nex.player;

import android.app.ProgressDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;

import neel.nex.player.modules.host.ModuleRegistry;
import neel.nex.player.modules.host.NxPackage;

/** Modules screen: installed .nx modules as plain rows,
 *  Install module loads one from a file, Visit repo opens
 *  the official module repo. Tapping a row opens the
 *  module detail page (Open, real feature switches, Delete
 *  inside). No placeholders. Deleting runs the module's
 *  onRemove hook first (Vault restores its files); failure
 *  keeps the module. */
public class ModulesActivity extends ThemedActivity {
    private static final int REQ_PICK_NX = 91;
    private LinearLayout listBox;
    private String detailId;
    private ProgressDialog deleteDialog;
    /** One delete at a time, across rotation (D13). */
    private static final java.util.concurrent.atomic.AtomicBoolean
            DELETING = new java.util.concurrent.atomic.AtomicBoolean();

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_modules);
        SecUtil.guardSensitiveWindow(getWindow());
        listBox = findViewById(R.id.modulesList);
        findViewById(R.id.moduleAdd).setOnClickListener(v -> pickModule());
        findViewById(R.id.moduleVisitRepo).setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                        "https://github.com/OverhaulxNeel/NexPlayerModules")));
            } catch (Exception ignored) {}
        });
        BottomNav.attach(this, BottomNav.MODULES);
        CastHeader.attach(this, findViewById(R.id.btnCast),
                false);
        RemoteHeaderChunk.attach(this,
                findViewById(R.id.btnRemote), false);
        if (savedInstanceState != null)
            detailId = savedInstanceState.getString("detailId");
        refresh();
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("detailId", detailId);
    }

    @Override protected void onDestroy() {
        if (deleteDialog != null) {
            try { deleteDialog.dismiss(); } catch (Exception ignored) {}
            deleteDialog = null;
        }
        super.onDestroy();
    }

    private boolean uiAlive() { return !isFinishing() && !isDestroyed(); }

    @Override protected void onResume() {
        super.onResume();
        CastHeader.refresh(this, findViewById(R.id.btnCast),
                false);
        RemoteHeaderChunk.refresh(this,
                findViewById(R.id.btnRemote), false);
        BottomNav.attach(this, BottomNav.MODULES);
        BottomNav.showBarAnimated(this);
        refresh();
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    private void refresh() {
        if (listBox == null) return;
        List<ModuleLoader.Loaded> modules = ModuleRegistry.installed(this);
        TextView sub = findViewById(R.id.modulesSubtitle);
        if (sub != null) sub.setText(getResources().getQuantityString(
                R.plurals.modules_installed_count, modules.size(), modules.size()));
        findViewById(R.id.moduleActions).setVisibility(
                detailId == null ? View.VISIBLE : View.GONE);
        listBox.removeAllViews();
        if (detailId != null) {
            for (ModuleLoader.Loaded l : modules) {
                if (detailId.equals(l.manifest.id)) {
                    listBox.addView(ModuleDetailView.build(this, l,
                            new ModuleDetailView.Actions() {
                                @Override public void open(ModuleLoader.Loaded m) {
                                    ModuleRegistry.open(ModulesActivity.this,
                                            m.manifest.id);
                                }
                                @Override public void delete(ModuleLoader.Loaded m) {
                                    confirmDelete(m);
                                }
                                @Override public void back() {
                                    detailId = null;
                                    refresh();
                                }
                            }));
                    return;
                }
            }
            detailId = null; // module gone (deleted): back to list
            findViewById(R.id.moduleActions).setVisibility(View.VISIBLE);
        }
        java.util.List<ModuleLoader.Quarantined> quarantined =
                ModuleLoader.quarantined(this);
        if (modules.isEmpty() && quarantined.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(R.string.modules_empty);
            empty.setGravity(Gravity.CENTER);
            empty.setTextColor(Themes.color(this, R.attr.nexText2));
            empty.setTextSize(15);
            empty.setLineSpacing(0, 1.3f);
            empty.setPadding(0, (int) dp(64), 0, 0);
            listBox.addView(empty);
            return;
        }
        boolean first = true;
        for (ModuleLoader.Loaded l : modules) {
            if (!first) listBox.addView(hairline());
            first = false;
            listBox.addView(ModuleRowView.build(this, l,
                    m -> { detailId = m.manifest.id; refresh(); }));
        }
        // M14: refused modules stay visible and deletable.
        for (ModuleLoader.Quarantined q : quarantined) {
            if (!first) listBox.addView(hairline());
            first = false;
            TextView row = new TextView(this);
            row.setText(getString(R.string.modules_quarantined_row,
                    q.file.getName(), q.reason));
            row.setTextSize(15);
            row.setTextColor(Themes.color(this, R.attr.nexText2));
            row.setPadding(0, (int) dp(14), 0, (int) dp(14));
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> confirmDeleteQuarantined(q));
            listBox.addView(row);
        }
    }

    private void confirmDeleteQuarantined(ModuleLoader.Quarantined q) {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.modules_delete_refused_title)
                .setMessage(getString(R.string.modules_delete_refused_msg,
                        q.file.getName(), q.reason))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.delete_button, (d, w) -> {
                    try {
                        ModuleLoader.deleteQuarantined(this, q.file);
                        toast(getString(R.string.modules_deleted_file, q.file.getName()));
                    } catch (Exception e) {
                        toast(getString(R.string.modules_delete_failed, e.getMessage()));
                    }
                    refresh();
                })
                .create();
        dialog.show();
        SecUtil.guardSensitiveWindow(dialog.getWindow());
    }

    /** Hairline between plain rows, inset to the text column
     *  (44dp tile + 14dp gap) so it never crosses the tile. */
    private View hairline() {
        View v = new View(this);
        v.setBackgroundColor(Themes.color(this, R.attr.nexDivider));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                Math.max(1, (int) dp(1)));
        lp.leftMargin = (int) dp(58);
        v.setLayoutParams(lp);
        return v;
    }

    @Override public void onBackPressed() {
        if (detailId != null) { detailId = null; refresh(); return; }
        super.onBackPressed();
    }

    // ------------------------------------------------ install
    private void pickModule() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, REQ_PICK_NX);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PICK_NX || res != RESULT_OK || data == null
                || data.getData() == null) return;
        Uri uri = data.getData();
        new Thread(() -> {
            try {
                byte[] bytes = readAll(uri);
                NxPackage.Parsed p = ModuleLoader.inspect(bytes);
                NxPackage.Parsed old =
                        ModuleLoader.existing(this, p.manifest.id);
                boolean corrupt = ModuleLoader.existingCorrupt(
                        this, p.manifest.id);
                runOnUiThread(() -> {
                    if (uiAlive()) warnAndInstall(bytes, p, old, corrupt);
                });
            } catch (Throwable e) {
                runOnUiThread(() -> {
                    if (uiAlive())
                        toast(getString(R.string.modules_refused, e.getMessage()));
                });
            }
        }, "nex-module-inspect").start();
    }

    private byte[] readAll(Uri uri) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IllegalStateException("cannot open file");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > NxPackage.MAX_BYTES)
                    throw new IllegalStateException("module file too large");
            }
            return out.toByteArray();
        }
    }

    private void warnAndInstall(byte[] bytes, NxPackage.Parsed p,
            NxPackage.Parsed old, boolean corruptRepair) {
        boolean official = ModuleLoader.isOfficial(p.fingerprint);
        // Verdict is the fixed dialog title, above module text;
        // AlertDialog message scrolls (H6/C1).
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(ModuleConsent.verdict(this, official))
                .setMessage(ModuleConsent.body(this, p, old, official, corruptRepair))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.apk_install_install, (d, w) -> install(bytes, p))
                .create();
        dialog.show();
        SecUtil.guardSensitiveWindow(dialog.getWindow()); // C6
    }

    private void install(byte[] bytes, NxPackage.Parsed p) {
        if (!ModuleLoader.tryBeginInstall()) {
            toast(getString(R.string.modules_install_running));
            return;
        }
        new Thread(() -> {
            try {
                boolean live = ModuleLoader.install(this, bytes);
                runOnUiThread(() -> {
                    if (!uiAlive()) return;
                    toast(live ? getString(R.string.modules_installed_toast, p.manifest.name)
                            : getString(R.string.modules_updated_restart, p.manifest.name));
                    refresh();
                });
            } catch (Throwable e) {
                runOnUiThread(() -> {
                    if (uiAlive())
                        toast(getString(R.string.modules_install_failed, e.getMessage()));
                });
            } finally {
                ModuleLoader.endInstall();
            }
        }, "nex-module-install").start();
    }

    // ------------------------------------------------ delete
    private void confirmDelete(ModuleLoader.Loaded l) {
        String prompt;
        try {
            prompt = l.module.removalPrompt(this);
        } catch (Throwable t) {
            // D3: a broken module must stay deletable.
            prompt = null;
        }
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.modules_delete_title, l.manifest.name))
                .setMessage(prompt != null ? prompt
                        : getString(R.string.modules_delete_default_msg))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.delete_button, (d, w) -> delete(l))
                .show();
    }

    private void delete(ModuleLoader.Loaded l) {
        if (!DELETING.compareAndSet(false, true)) {
            toast(getString(R.string.modules_delete_running));
            return;
        }
        ProgressDialog pd = new ProgressDialog(this);
        deleteDialog = pd;
        pd.setTitle(l.manifest.name);
        pd.setMessage(getString(R.string.modules_removing));
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        pd.show();
        new Thread(() -> {
            String[] err = {""};
            int[] r;
            try {
                r = l.module.onRemove(this, (done, total, mbps) -> runOnUiThread(() -> {
                    int pct = total <= 0 ? 100 : (int) (done * 100 / total);
                    pd.setProgress(pct);
                    pd.setMessage(getString(R.string.modules_restoring_progress, pct, mbps));
                }), err);
            } catch (Throwable e) {
                // D3: an Error from module code must not kill
                // this thread with the dialog up.
                r = new int[]{0, 1};
                err[0] = String.valueOf(e.getMessage());
            }
            if (r == null || r.length < 2) r = new int[]{0, 1};
            final int ok = Math.max(0, r[0]);
            final int failed = Math.max(0, r[1]);
            final String error = err[0] == null ? "" : err[0];
            runOnUiThread(() -> {
                DELETING.set(false);
                if (deleteDialog == pd) deleteDialog = null;
                try { pd.dismiss(); } catch (Exception ignored) {}
                if (!uiAlive()) {
                    // Rotated away mid-delete: onRemove already
                    // ran, so finish the file delete silently on
                    // success; on failure the module is kept and
                    // the user can retry from the new screen.
                    if (failed == 0) {
                        try {
                            ModuleLoader.deleteFile(this, l);
                            CastHostState.moduleRemoved(this, l);
                        } catch (Exception ignored) {}
                    }
                    return;
                }
                if (failed > 0) {
                    // M14: a failing onRemove must not make the
                    // module undeletable forever. Offer force
                    // delete, naming what is skipped (e.g. Vault
                    // files stay encrypted in place).
                    AlertDialog dialog = new AlertDialog.Builder(this)
                            .setTitle(R.string.modules_delete_stopped_title)
                            .setMessage(getString(R.string.modules_delete_stopped_msg, failed, error))
                            .setNegativeButton(R.string.modules_keep_module, null)
                            .setPositiveButton(R.string.modules_force_delete, (d, w) -> {
                                try {
                                    ModuleLoader.deleteFile(this, l);
                                    CastHostState.moduleRemoved(this, l);
                                    detailId = null;
                                    toast(getString(R.string.modules_deleted_restart, l.manifest.name));
                                } catch (Exception e) {
                                    toast(getString(R.string.modules_delete_failed, e.getMessage()));
                                }
                                refresh();
                            })
                            .create();
                    dialog.show();
                    SecUtil.guardSensitiveWindow(dialog.getWindow());
                    refresh();
                    return;
                }
                try {
                    ModuleLoader.deleteFile(this, l);
                    // 5.4.13: removing the Cast enabler stops
                    // the host cast session/discovery at once.
                    CastHostState.moduleRemoved(this, l);
                    detailId = null;
                    toast(ok > 0
                            ? getString(R.string.modules_deleted_restored_restart, l.manifest.name, ok)
                            : getString(R.string.modules_deleted_restart, l.manifest.name));
                } catch (Exception e) {
                    toast(getString(R.string.modules_restored_delete_failed, e.getMessage()));
                }
                refresh();
            });
        }, "nex-module-delete").start();
    }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }
}
