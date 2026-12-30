package neel.nex.player;

import android.app.Activity;
import android.content.ClipboardManager;
import android.content.Context;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import neel.nex.player.modules.host.ModuleHost;

/** Cast controller error affordances: error visibility for
 *  the dim timer, and long-press copy of the full error. */
final class CastErrorUiChunk {
    private CastErrorUiChunk() {}

    /** An error is on the controller right now (error /
     *  device-lost stage, or a snapshot carrying error
     *  text): dim stays cancelled until it clears. */
    static boolean errorShown(ModuleHost.CastState state) {
        return state != null
                && ("error".equals(state.stage)
                        || "device-lost".equals(state.stage)
                        || (state.error != null
                                && !state.error.isEmpty()));
    }

    /** Long-press the state line copies the full error
     *  (the line itself only shows its first line). */
    static void bindErrorCopy(Activity activity, TextView line,
                              Supplier<String> error) {
        if (line == null) return;
        line.setOnLongClickListener(v -> {
            String err = error.get();
            if (err == null || err.isEmpty()) return false;
            ClipboardManager clipboard = (ClipboardManager)
                    activity.getSystemService(
                            Context.CLIPBOARD_SERVICE);
            if (clipboard == null) return false;
            clipboard.setPrimaryClip(SecUtil.sensitiveClip(
                    "Cast error", err));
            Toast.makeText(activity, R.string.cast_error_copied,
                    Toast.LENGTH_SHORT).show();
            return true;
        });
    }

    /** First .vtt subtitle of the passed sidecars, else "". */
    static String castSubtitle(List<String> subtitles) {
        if (subtitles == null) return "";
        for (String sub : subtitles)
            if (sub != null && sub.toLowerCase(Locale.ROOT)
                    .endsWith(".vtt")) return sub;
        return "";
    }
}
