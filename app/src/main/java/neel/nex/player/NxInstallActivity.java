package neel.nex.player;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

import neel.nex.player.modules.host.NxPackage;

/** Open-with installer for .nx module files: another app hands
 *  NexPlayer a .nx file, this page shows the verified module and
 *  the user's only task is tapping Install. If the Modules tab
 *  is disabled, nothing is installed: a message says to enable
 *  Modules from Settings, and Back lands on NexPlayer Home. */
public class NxInstallActivity extends ThemedActivity {
    private TextView verdict;
    private TextView info;
    private Button installBtn;
    private byte[] bytes;
    private NxPackage.Parsed parsed;
    private boolean modulesOn;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SecUtil.guardSensitiveWindow(getWindow()); // C6 tapjacking
        modulesOn = new Prefs(this).modulesTabShown();
        float d = getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding((int) (24 * d), (int) (32 * d), (int) (24 * d), (int) (24 * d));
        root.setBackgroundColor(Themes.color(this, R.attr.nexBg));

        TextView title = new TextView(this);
        title.setText(R.string.module_add);
        title.setTextSize(28);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        title.setTextColor(Themes.color(this, R.attr.nexText));
        root.addView(title);

        // Fixed host verdict above all module-supplied text (H6).
        verdict = new TextView(this);
        verdict.setTextSize(17);
        verdict.setTypeface(verdict.getTypeface(),
                android.graphics.Typeface.BOLD);
        verdict.setTextColor(Themes.color(this, R.attr.nexText));
        verdict.setPadding(0, (int) (16 * d), 0, 0);
        root.addView(verdict);

        info = new TextView(this);
        info.setTextSize(16);
        info.setTextColor(Themes.color(this, R.attr.nexText2));
        info.setPadding(0, (int) (8 * d), 0, (int) (24 * d));
        // Scrollable: long text can never push Install/Cancel
        // off-screen or bury the verdict (H6).
        ScrollView scroll = new ScrollView(this);
        scroll.addView(info);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        installBtn = new Button(this);
        installBtn.setText(R.string.apk_install_install);
        installBtn.setEnabled(false);
        installBtn.setOnClickListener(v -> install());
        root.addView(installBtn);

        Button cancel = new Button(this);
        cancel.setText(android.R.string.cancel);
        cancel.setOnClickListener(v -> onBackPressed());
        root.addView(cancel);
        setContentView(root);

        if (!modulesOn) {
            info.setText(R.string.nx_install_disabled);
            installBtn.setVisibility(android.view.View.GONE);
            return;
        }
        Uri uri = null;
        String action = getIntent() == null ? null : getIntent().getAction();
        if (Intent.ACTION_VIEW.equals(action)) uri = getIntent().getData();
        else if (Intent.ACTION_SEND.equals(action))
            uri = getIntent().getParcelableExtra(Intent.EXTRA_STREAM);
        if (uri == null || !acceptableUri(uri)) {
            info.setText(R.string.nx_install_no_file);
            return;
        }
        final Uri fileUri = uri;
        info.setText(R.string.nx_install_checking);
        new Thread(() -> {
            try {
                byte[] data = readAll(fileUri);
                NxPackage.Parsed p = ModuleLoader.inspect(data);
                NxPackage.Parsed old =
                        ModuleLoader.existing(this, p.manifest.id);
                boolean corrupt = ModuleLoader.existingCorrupt(
                        this, p.manifest.id);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    bytes = data;
                    parsed = p;
                    boolean official = ModuleLoader.isOfficial(p.fingerprint);
                    verdict.setText(ModuleConsent.verdict(this, official));
                    info.setText(ModuleConsent.body(this, p, old, official,
                            corrupt));
                    // D13: rotation during an install re-inspects;
                    // Install stays disabled until that install ends.
                    installBtn.setEnabled(!ModuleLoader.installInFlight());
                    if (ModuleLoader.installInFlight())
                        info.setText(info.getText()
                                + "\n\n" + getString(R.string.nx_install_installing));
                });
            } catch (Throwable e) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed())
                        info.setText(getString(R.string.modules_refused, e.getMessage()));
                });
            }
        }, "nex-nx-open").start();
    }

    /** C2: only content/file URIs handed to us for install;
     *  never our own FileProvider (confused-deputy read of
     *  private files through the exported activity). */
    private boolean acceptableUri(Uri uri) {
        String scheme = uri.getScheme();
        if (!"content".equals(scheme) && !"file".equals(scheme))
            return false;
        String authority = uri.getAuthority();
        return authority == null
                || (!authority.equals(getPackageName() + ".fileprovider")
                        && !authority.equals(getPackageName()
                                + ".fileprovider.share")
                        && !authority.equals(ApkInstaller.PROVIDER_AUTHORITY)
                        && !authority.equals(
                                ApkInstaller.SHARE_PROVIDER_AUTHORITY));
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

    private void install() {
        if (bytes == null || parsed == null) return;
        if (!ModuleLoader.tryBeginInstall()) {
            info.setText(R.string.nx_install_running);
            return;
        }
        installBtn.setEnabled(false);
        final byte[] data = bytes;
        final NxPackage.Parsed p = parsed;
        new Thread(() -> {
            try {
                boolean live = ModuleLoader.install(this, data);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(this, live
                            ? getString(R.string.modules_installed_toast, p.manifest.name)
                            : getString(R.string.modules_updated_restart, p.manifest.name),
                            Toast.LENGTH_LONG).show();
                    openModules();
                });
            } catch (Throwable e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    installBtn.setEnabled(true);
                    info.setText(getString(R.string.modules_install_failed, e.getMessage()));
                });
            } finally {
                ModuleLoader.endInstall();
            }
        }, "nex-nx-install").start();
    }

    private void openModules() {
        Intent i = new Intent(this, ModulesActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(i);
        finish();
    }

    @Override public void onBackPressed() {
        if (!modulesOn) {
            // Disabled: nothing happened; Back = NexPlayer Home.
            Intent i = new Intent(this, HomeActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
            finish();
            return;
        }
        openModules();
    }
}
