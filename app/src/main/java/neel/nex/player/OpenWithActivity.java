package neel.nex.player;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

/** H2: the ONLY exported player entry point. Other apps (file
 *  managers, galleries, LAMPA, TorrServe, IPTV/streaming apps) hand
 *  NexPlayer a local or network media URI here via ACTION_VIEW.
 *  This trampoline validates the scheme, routes by MIME type /
 *  extension, and forwards ONLY the data URI + type + read grant
 *  (and FLAG_ACTIVITY_FORWARD_RESULT so callers like LAMPA receive
 *  playback position/duration on exit) to the non-exported
 *  PlayerActivity / AudioPlayerActivity. Internal extras (smb_user,
 *  smb_pass, vault, folder…) supplied by another app are never
 *  forwarded; safe external stream metadata goes through
 *  ExternalStreamIntent's allowlisted handoff. */
public class OpenWithActivity extends Activity {

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        route(getIntent());
        finish();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        route(intent);
        finish();
    }

    private void route(Intent in) {
        // F Remote Mode has no media playback: refuse the
        // hand-off honestly instead of opening a hidden player.
        if (RemoteMode.isRemote(this)) {
            Toast.makeText(this, R.string.remote_mode_blocked,
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (ProfileLock.on()) {
            Toast.makeText(this, R.string.profile_blocked, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            if (in == null || !Intent.ACTION_VIEW.equals(in.getAction())
                    || in.getData() == null) {
                refuse();
                return;
            }
            Uri data = in.getData();
            String scheme = data.getScheme();
            boolean isLocal = "content".equals(scheme) || "file".equals(scheme);
            boolean isNet = ExternalStreamIntent.isNetworkScheme(scheme);
            if (!isLocal && !isNet) {
                refuse();
                return;
            }
            if (isNet && !ExternalStreamIntent.isValidNetworkUri(
                    data.toString(), scheme, data.getHost())) {
                refuse();
                return;
            }
            Boolean audio = isAudio(in, data);
            if (audio == null) {
                refuse();
                return;
            }
            Intent out = new Intent(this, audio
                    ? AudioPlayerActivity.class : PlayerActivity.class);
            out.setAction(Intent.ACTION_VIEW);
            out.setDataAndType(data, in.getType());
            if ("content".equals(scheme)) {
                out.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if ((in.getFlags()
                        & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0) {
                    out.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                }
            }
            if (!audio) {
                // Forward startActivityForResult back to callers like LAMPA/TorrServe.
                out.addFlags(Intent.FLAG_ACTIVITY_FORWARD_RESULT);
                ExternalStreamIntent.stash(data.toString(),
                        ExternalStreamIntent.parse(in, data));
            }
            // Deliberately NO extras, NO ClipData copied from `in`.
            startActivity(out);
            // Video only: jump-cut, no trampoline exit
            // animation over the rotating player window.
            if (!audio) overridePendingTransition(0, 0);
        } catch (Exception e) {
            NexLog.survived("open-with trampoline", e);
            refuse();
        }
    }

    /** TRUE audio, FALSE video, null = cannot tell / not media. */
    private Boolean isAudio(Intent in, Uri data) {
        String scheme = data.getScheme();
        String type = in.getType();
        if ("content".equals(scheme)
                && (type == null || type.isEmpty() || "*/*".equals(type))) {
            try { type = getContentResolver().getType(data); }
            catch (Exception ignored) {}
        }
        String seg = data.getLastPathSegment();
        if (seg == null) seg = data.getPath();
        return ExternalStreamIntent.classify(scheme, type, seg);
    }

    private void refuse() {
        try {
            Toast.makeText(this, R.string.open_with_unsupported,
                    Toast.LENGTH_SHORT).show();
        } catch (Exception ignored) {}
    }
}
