package neel.nex.player;

import android.app.Activity;
import android.content.Intent;
import android.view.View;
import android.widget.ImageButton;

/** AB/AC/AD: Remote icon in the empty top-right area (above
 *  the star on Browser) on every Regular page. Only while
 *  Remote toggle enabled, never Remote Mode (Remote is
 *  the main page there), never while a profile runs.
 *  Theme tint; white on player. Hidden = INVISIBLE,
 *  reserving the slot so toggling never shifts the
 *  title or header icons. */
final class RemoteHeaderChunk {
    private RemoteHeaderChunk() {}

    static boolean shown(Activity a) {
        Prefs prefs = new Prefs(a);
        return !prefs.remoteMode() && prefs.remoteTabShown()
                && !ProfileLock.on();
    }

    static void attach(Activity a, ImageButton b,
                       boolean onPlayer) {
        if (a == null || b == null) return;
        float d = a.getResources().getDisplayMetrics().density;
        // AD: 18dp glyph (25% under 24dp), 36x44 tap slot.
        b.setPadding(Math.round(9 * d), Math.round(13 * d),
                Math.round(9 * d), Math.round(13 * d));
        b.setScaleType(
                android.widget.ImageView.ScaleType.FIT_CENTER);
        b.setImageResource(R.drawable.ic_remote);
        b.setContentDescription(a.getString(R.string.remote_title));
        b.setOnClickListener(v -> a.startActivity(
                new Intent(a, RemoteActivity.class)));
        refresh(a, b, onPlayer);
    }

    static void refresh(Activity a, ImageButton b,
                        boolean onPlayer) {
        if (a == null || b == null) return;
        if (!shown(a)) {
            b.setVisibility(View.INVISIBLE);
            return;
        }
        b.setColorFilter(onPlayer ? 0xFFFFFFFF
                : Themes.color(a, R.attr.nexText));
        b.setVisibility(View.VISIBLE);
    }
}
