package neel.nex.player;

import android.app.Activity;
import android.view.View;
import android.widget.ImageButton;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Cast icon in every page header: Home, Browser
 *  (Videos / Network / folders), Modules, Settings and the
 *  normal player top bar. Shown only while the Cast enabler
 *  module is installed and its "cast-home" feature is on —
 *  dormant otherwise, exactly like routing. 7.5.2 (Neel):
 *  his exact supplied files in both states — black while
 *  normal/disconnected, orangish while a session is active
 *  (selecting/connecting included), cross-fading on change,
 *  never tinted or redrawn (CastIconChunk; thick white on
 *  dark/player surfaces, thick black on light, orangish
 *  connected, no backing disc). The module's cast.png
 *  asset is still part of the enabler contract, but the
 *  host no longer reads it for display. Tap opens
 *  Displays (pick / switch / DISCONNECT). */
final class CastHeader {
    private CastHeader() {}

    private static final class Slot {
        final WeakReference<Activity> activity;
        final WeakReference<ImageButton> button;
        final boolean onPlayer;
        Slot(Activity a, ImageButton b, boolean onPlayer) {
            activity = new WeakReference<>(a);
            button = new WeakReference<>(b);
            this.onPlayer = onPlayer;
        }
    }

    private static final List<Slot> SLOTS = new ArrayList<>();

    /** Wire a header button. Call in onCreate; refresh()
     *  again in onResume (install / feature toggle / theme).
     *  onPlayer = black player chrome (white glyph). */
    static void attach(Activity activity, ImageButton button,
                       boolean onPlayer) {
        if (activity == null || button == null) return;
        synchronized (SLOTS) {
            // Prune here too, not only in refreshAll: with Cast
            // never used refreshAll may never run, and one dead
            // slot per opened screen would pile up for the life
            // of the process.
            Iterator<Slot> it = SLOTS.iterator();
            while (it.hasNext()) {
                Slot s = it.next();
                Activity sa = s.activity.get();
                if (sa == null || s.button.get() == null
                        || sa.isFinishing() || sa.isDestroyed())
                    it.remove();
            }
            boolean known = false;
            for (Slot s : SLOTS)
                if (s.button.get() == button) known = true;
            if (!known) SLOTS.add(new Slot(activity, button,
                    onPlayer));
        }
        int pad = Math.round(6 * activity.getResources()
                .getDisplayMetrics().density);
        button.setPadding(pad, pad, pad, pad);
        button.setScaleType(
                android.widget.ImageView.ScaleType.FIT_CENTER);
        button.setOnClickListener(
                v -> CastHostState.openDisplays(activity));
        refresh(activity, button, onPlayer);
    }

    static void refresh(Activity activity, ImageButton button,
                        boolean onPlayer) {
        if (activity == null || button == null) return;
        ModuleLoader.Loaded enabler =
                CastHostState.enabledEnabler(activity);
        if (enabler == null) {
            button.setVisibility(View.GONE);
            return;
        }
        boolean connected = connected();
        CastIconChunk.refreshRegistered(connected);
        int surface = onPlayer ? 0xFF000000
                : Themes.color(activity, R.attr.nexBg);
        Object prev = button.getTag(R.id.btnCast);
        button.setTag(R.id.btnCast, connected);
        if (prev instanceof Boolean
                && ((Boolean) prev) != connected
                && button.getVisibility() == View.VISIBLE) {
            // Fade like the module toggle: dip, swap the
            // thick black/white/orangish file, fade back.
            button.animate().cancel();
            button.animate().alpha(0.25f).setDuration(140)
                    .withEndAction(() -> {
                        CastIconChunk.apply(button, connected,
                                surface);
                        button.animate().alpha(1f)
                                .setDuration(220).start();
                    }).start();
        } else {
            CastIconChunk.apply(button, connected, surface);
        }
        button.setContentDescription(connected
                ? activity.getString(R.string.cast_casting_to_tap, CastHostState.get().deviceName())
                : activity.getString(R.string.cast_to_tv));
        button.setVisibility(View.VISIBLE);
    }

    /** A renderer is selected (or being selected): active. */
    static boolean connected() {
        return CastHostState.get().hasSession();
    }

    /** Re-render every live header (select / disconnect /
     *  state change). Dead slots are pruned. Main thread. */
    static void refreshAll() {
        List<Slot> copy;
        synchronized (SLOTS) { copy = new ArrayList<>(SLOTS); }
        for (Slot s : copy) {
            Activity a = s.activity.get();
            ImageButton b = s.button.get();
            if (a == null || b == null || a.isFinishing()
                    || a.isDestroyed()) {
                synchronized (SLOTS) { SLOTS.remove(s); }
                continue;
            }
            refresh(a, b, s.onPlayer);
        }
    }

}
