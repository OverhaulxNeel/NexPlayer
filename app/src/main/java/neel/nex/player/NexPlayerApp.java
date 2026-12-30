package neel.nex.player;

import android.app.Application;

import java.io.File;

/** Applies the saved theme (white default; dark, dimm or system) before any Activity starts. */
public class NexPlayerApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        // 7.6: before any screen, so a running profile holds from the start.
        ProfileLock.init(this);
        // 5.4.14 crash evidence: persist Java stack to the
        // cast stage log (native crashes still leave the
        // last stage marker + cast-vlc.log tail).
        final Thread.UncaughtExceptionHandler prev =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                java.io.File f = new java.io.File(
                        getCacheDir(), "cast-stage.log");
                // D7: redact + cap. Exception messages can
                // carry credential-bearing URIs; the raw
                // Throwable.toString() chain used to land
                // here unredacted and uncapped. Frames
                // (class/method/line) carry no user data.
                DebugLog.rotateIfOversized(f);
                try (java.io.FileOutputStream out =
                        new java.io.FileOutputStream(f, true)) {
                    String thread = SecUtil.sanitizeDisplay(
                            SecUtil.redact(t.getName()))
                            .replace('\n', ' ').replace('\t', ' ')
                            .replace('\r', ' ');
                    if (thread.length() > 64)
                        thread = thread.substring(0, 64);
                    StringBuilder sb = new StringBuilder(
                            "stage=java-crash thread=")
                            .append(thread).append('\n');
                    int causes = 0;
                    for (Throwable c = e; c != null && causes < 4;
                            c = c.getCause(), causes++) {
                        sb.append(SecUtil.redactError(c))
                                .append('\n');
                        StackTraceElement[] frames =
                                c.getStackTrace();
                        int n = Math.min(frames.length, 32);
                        for (int i = 0; i < n; i++)
                            sb.append("  at ").append(frames[i])
                                    .append('\n');
                    }
                    // M9: crash text is redacted + capped —
                    // exception messages can carry play URIs
                    // with the login embedded.
                    String text = SecUtil.redact(sb.toString());
                    if (text.length() > 8192)
                        text = text.substring(0, 8192);
                    out.write(text.getBytes(
                            java.nio.charset.StandardCharsets.UTF_8));
                    out.flush();
                    out.getFD().sync();
                }
            } catch (Exception ignored) {}
            if (prev != null) prev.uncaughtException(t, e);
        });
        // v3.4: the verbose libVLC log can hold smb://user:password@
        // play URIs — never keep it once verbose logging is off.
        // H4: session-only logins died with the last process;
        // purge any libVLC keystore copy playback re-stored.
        try {
            java.util.Set<String> sessionHosts =
                    new Prefs(this).sessionOnlyHosts();
            if (!sessionHosts.isEmpty()) {
                final java.util.Set<String> hosts = sessionHosts;
                new Thread(() -> VlcSmb.forgetStoredCredential(
                        NexPlayerApp.this, hosts, false),
                        "nex-session-purge").start();
            }
        } catch (Exception ignored) {}
        if (!new Prefs(this).verboseLogs()) {
            // D3: vlc.log + cast-vlc.log + cast-stage.log
            // + shared copy all go.
            Prefs.deleteVlcLog(this);
        } else {
            // D3/M9 cap: no log file grows past the cap
            // across restarts (rotate 2 MiB; stage 256 KiB).
            DebugLog.rotateAll(this);
            DebugLog.capFile(DebugLog.stageFile(this),
                    256 * 1024, 128 * 1024);
            // 6.0.3: verbose on but no playback yet (or the
            // cache was wiped) — the log file must still
            // exist for About > Save debug log.
            DebugLog.ensureSeed(this);
            // M8: stale shared-log copies never survive a restart
            // by more than an hour (a mail app may read late).
            try {
                File[] copies = new File(getCacheDir(), "shared-log").listFiles();
                long cutoff = System.currentTimeMillis() - 60L * 60L * 1000L;
                if (copies != null) for (File c : copies) {
                    if (c.isFile() && c.lastModified() < cutoff) c.delete();
                }
            } catch (Exception ignored) {}
        }
        // 5.0.7-test: Subtitle Downloader module removed entirely;
        // wipe its downloaded files and settings, no traces.
        try {
            deleteTree(new File(getFilesDir(), "subtitle_module"));
            getSharedPreferences("subtitle_module", MODE_PRIVATE).edit().clear().apply();
        } catch (Exception ignored) {}
        Prefs prefs = new Prefs(this);
        AppLanguage.applySaved(this);
        // 4.1: white / dark / dimm / system (Dimm is applied per screen
        // by ThemedActivity; here only the app-wide night mode is set).
        Themes.applyNightMode(prefs.theme());
        // Launcher alias must match the user's Settings > Icons
        // choice (Stock default). No-op when already correct;
        // heals drift after app updates. Modules/data untouched.
        AppIcons.reconcile(this);
        // ANR prewarm: shared LibVLC creation + fontconfig
        // database build off the main thread, so first video
        // playback does not stall 18.7 s in freetype (26 Dec
        // 2026 log). Version-stamped: re-runs once after an
        // app update, no-op when the stamp is current.
        // F: Remote Mode has no playback — do not warm libVLC
        // (or build its font cache) for a TV remote.
        if (!prefs.remoteMode()) SharedLibVlc.prewarmAsync(this);
    }

    private void deleteTree(File f) {
        // L28: unlink a symlink itself, never walk its target.
        if (!SecUtil.isSymlink(f)) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteTree(k);
        }
        f.delete();
    }
}
