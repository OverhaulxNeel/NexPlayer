package neel.nex.player;

import android.Manifest;
import android.app.StatusBarManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Icon;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

/** Chunk of SettingsActivity — F Remote Mode's minimal
 *  Settings (switch to Regular, theme via the shared
 *  segmented control, TV Remote options, verbose logs,
 *  About), split out like SettingsAdvancedChunk so neither
 *  file grows past the chunk limit. The regular Settings
 *  rows do not exist in this mode; their settings and data
 *  are hidden, never deleted. */
abstract class SettingsRemoteChunk extends SettingsAdvancedChunk {
    protected static final int REQ_REMOTE_NOTIF = 3001;

    /** Shared with SettingsActivity (segmented theme & app language). */
    protected abstract void wireTheme();
    protected abstract void wireAppLanguage();
    protected abstract android.view.View valueRow(int id, int label, int note, Runnable onTap);
    protected abstract void switchRow(int id, int label, int note, boolean on,
            SettingsActivity.Toggle toggle);
    protected abstract void setValue(int rowId, CharSequence value);

    // ------------------------------------------------- F Remote Mode

    /** Minimal Remote-Mode Settings wiring. Every row is a
     *  real, existing behaviour — no fake toggles: wake and
     *  pairing live on the Remote page, the notification row
     *  asks for / opens the system notification setting, and
     *  the tile row asks Android to add the QS tile. */
    protected void wireRemoteSettings() {
        valueRow(R.id.rowSwitchRegular, R.string.remote_mode_switch_regular,
                R.string.remote_mode_switch_regular_note, new Runnable() {
            @Override public void run() {
                RemoteMode.confirmSwitch(SettingsRemoteChunk.this, false);
            }
        });
        setValue(R.id.rowSwitchRegular,
                getString(R.string.remote_mode_row_value_remote));
        wireTheme();
        wireAppLanguage();
        valueRow(R.id.rowRemotePaired, R.string.remote_mode_paired,
                R.string.remote_mode_paired_note, new Runnable() {
            @Override public void run() { openRemotePage(); }
        });
        valueRow(R.id.rowRemoteWake, R.string.remote_mode_wake,
                R.string.remote_mode_wake_note, new Runnable() {
            @Override public void run() { openRemotePage(); }
        });
        setValue(R.id.rowRemoteWake, "");
        wireRemoteNotifToggle(R.id.rowRemoteNotif);
        valueRow(R.id.rowRemoteTile, R.string.remote_mode_tile,
                R.string.remote_mode_tile_note, new Runnable() {
            @Override public void run() { onRemoteTileTap(); }
        });
        setValue(R.id.rowRemoteTile, getString(R.string.remote_mode_tile_add));
        // Same verbose-log switch as Advanced, same Prefs key.
        switchRow(R.id.rowVerboseRemote, R.string.settings_verbose,
                R.string.remote_mode_verbose_note, prefs.verboseLogs(), new SettingsActivity.Toggle() {
            @Override public void set(boolean on) {
                prefs.setVerboseLogs(on);
                if (on) DebugLog.ensureSeed(SettingsRemoteChunk.this);
                if (!on) Prefs.deleteVlcLog(SettingsRemoteChunk.this);
            }
        });
        valueRow(R.id.rowAboutRemote, R.string.settings_about_row,
                R.string.remote_mode_about_note, new Runnable() {
            @Override public void run() {
                startActivity(new Intent(SettingsRemoteChunk.this, AboutActivity.class));
            }
        });
        refreshRemote();
    }

    private void openRemotePage() {
        BottomNav.go(this, BottomNav.SETTINGS, BottomNav.REMOTE);
    }

    /** Q: same Remote notification toggle, same Prefs key,
     *  in Regular and Remote Mode Settings. On = permission/
     *  channel route + show for last TV; off = cancel now and
     *  RemoteNotifyChunk never posts. */
    protected void wireRemoteNotifToggle(int rowId) {
        switchRow(rowId, R.string.remote_mode_notif,
                R.string.remote_mode_notif_note,
                prefs.remoteNotifEnabled(),
                new SettingsActivity.Toggle() {
            @Override public void set(boolean on) {
                prefs.setRemoteNotifEnabled(on);
                if (!on) {
                    RemoteNotifyChunk.cancel(
                            SettingsRemoteChunk.this);
                    return;
                }
                onRemoteNotifEnabled();
            }
        });
    }

    private void onRemoteNotifEnabled() {
        android.app.NotificationManager nm =
                (android.app.NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) RemoteNotifyChunk.ensureChannel(this, nm);
        if (Build.VERSION.SDK_INT >= 33 && !remoteNotifAllowed()) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQ_REMOTE_NOTIF);
            return;
        }
        if (!remoteNotifAllowed()) { onRemoteNotifTap(); return; }
        RemoteStoreChunk.Tv tv = RemoteNotifyChunk.lastTv(this);
        if (tv != null) RemoteNotifyChunk.show(this, tv, true);
    }

    private boolean remoteNotifAllowed() {
        if (Build.VERSION.SDK_INT >= 33) {
            return ContextCompat.checkSelfPermission(this,
                    Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        }
        android.app.NotificationManager nm = (android.app.NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        return nm == null || nm.areNotificationsEnabled();
    }

    /** Opt-in only: the notification permission is asked for
     *  here, on tap, never on entering Remote Mode. Already
     *  allowed (or pre-33) opens the system setting instead. */
    private void onRemoteNotifTap() {
        if (Build.VERSION.SDK_INT >= 33 && !remoteNotifAllowed()) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQ_REMOTE_NOTIF);
            return;
        }
        try {
            Intent i = new Intent(
                    android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            i.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,
                    getPackageName());
            startActivity(i);
        } catch (Exception ignored) {}
    }

    @Override public void onRequestPermissionsResult(int requestCode,
            @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_REMOTE_NOTIF && prefs != null
                && prefs.remoteNotifEnabled()
                && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            RemoteStoreChunk.Tv tv = RemoteNotifyChunk.lastTv(this);
            if (tv != null) RemoteNotifyChunk.show(this, tv, true);
        }
        if (requestCode == REQ_REMOTE_NOTIF && prefs != null
                && prefs.remoteMode()) refreshRemote();
    }

    /** Ask Android to add the existing Remote QS tile
     *  (API 33+); older versions get the manual steps. The
     *  tile itself works in both modes. */
    private void onRemoteTileTap() {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                StatusBarManager sbm = (StatusBarManager)
                        getSystemService(STATUS_BAR_SERVICE);
                if (sbm != null) {
                    sbm.requestAddTileService(
                            new ComponentName(this, RemoteTileService.class),
                            getString(R.string.remote_title),
                            Icon.createWithResource(this, R.drawable.ic_remote),
                            getMainExecutor(),
                            result -> { });
                    return;
                }
            } catch (Exception ignored) {}
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.remote_mode_tile_manual_title)
                .setMessage(R.string.remote_mode_tile_manual_msg)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    protected void refreshRemote() {
        setValue(R.id.rowAppLanguage,
                getString(AppLanguage.labelRes(AppLanguage.current(this))));
        int paired = RemoteStoreChunk.list(this).size();
        setValue(R.id.rowRemotePaired, paired == 0
                ? getString(R.string.remote_mode_paired_none)
                : String.valueOf(paired));
        setValue(R.id.rowAboutRemote, BuildConfig.VERSION_NAME);
    }

}
