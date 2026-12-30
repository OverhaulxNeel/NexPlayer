package neel.nex.player;

import android.os.Build;
import android.net.Uri;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;

import androidx.core.view.WindowInsetsCompat;

import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.util.VLCVideoLayout;

import java.util.List;

/**
 * Video player powered by prebuilt libVLC (VLC 3.6.x).
 * Defaults from spec: Hardware Acceleration = Full, Audio Output =
 * AudioTrack since v7 (was OpenSL ES — see Prefs.audioOut).
 * Subtitles work exactly like VLC: embedded tracks + external .srt/.ass/.vtt
 * next to the video, passed in by BrowserActivity (EXTRA_SUBTITLES).
 *
 * v7 PLAYBACK-QUALITY FIXES (root causes, from the v6 test recording +
 * the libVLC 3.6.5 AAR, verified by decompiling it):
 *  1. REDUNDANT SUBTITLE SURFACE — v6 added its own full-screen
 *     translucent subtitle SurfaceView AND called
 *     getVLCVout().setSubtitlesView() on it. But MediaPlayer.attachViews
 *     takes a DisplayManager as its 2nd argument, not a subtitle view:
 *     VideoHelper (bytecode-verified) creates its OWN video AND subtitle
 *     SurfaceViews inside the VLCVideoLayout and calls
 *     IVLCVout.setVideoView + setSubtitlesView itself. Two full-screen
 *     translucent SurfaceViews forced SurfaceFlinger into GPU composition
 *     instead of the hardware overlay plane for the video -> dropped /
 *     stuck frames and a softer picture than stock VLC on the same file.
 *     FIX: the standalone subtitleView is DELETED (layout + code) and
 *     the setSubtitlesView call is gone; attachViews(..., true, false)
 *     lets VideoHelper own both surfaces inside VLCVideoLayout, exactly
 *     like stock VLC. (Bytecode check, VideoHelper.init: attachViews'
 *     3rd boolean (A) gates the subtitle-surface inflation; its 4th
 *     boolean (B) is NEGATED on the way into init, and init inflates a
 *     video SurfaceView when !B is true and a TextureView when !B is
 *     false — so B=false means SurfaceView (hardware overlay plane),
 *     B=true would mean TextureView (GPU composition). v6 already
 *     passed (true, false), i.e. SurfaceView + VideoHelper subtitle
 *     surface; the v6 bug was ONLY the extra standalone subtitleView
 *     and the setSubtitlesView call on top of it. A first v7 draft
 *     wrongly "fixed" this to (true, true) — TextureView — and was
 *     corrected back to (true, false) before delivery.) No other
 *     surface/view sits over the video.
 *  2. PLAY/PAUSE BACK TO BOTTOM CENTRE — small circle in the middle of
 *     the bottom icon row, like vlc_85. The centre placement was a
 *     workaround for the subtitle overlap; VideoHelper's own subtitle
 *     surface renders subtitles at the bottom of the video frame above
 *     the seek bar, as in VLC, so nothing collides any more.
 *  3. UI-THREAD BLOCK AT PLAYBACK START — v6's attachExternalSubtitles
 *     did a full SMB folder listing synchronously on the UI thread in
 *     onCreate before play() — seconds of network I/O blocking the main
 *     thread at the exact moment playback should start (the black 0:00
 *     screen in the v6 recording). FIX: BrowserActivity already lists
 *     the folder before opening the player, so it passes matching
 *     subtitle file URIs via EXTRA_SUBTITLES and the player attaches
 *     ONLY those as slaves before play. No extras -> no external
 *     subtitles (embedded tracks still work). PlayerActivity NEVER does
 *     a network folder listing any more.
 *  4. CACHING — was --network-caching=1500; router USB-disk SMB reads
 *     are bursty and 1500 ms underruns -> stalls/skips. Now
 *     --network-caching=5000 and --file-caching=3000. VlcSmb browsing
 *     is raised to 3000 ms too.
 *  5. AUDIO OUTPUT — was --aout=opensles (spec default), but stock VLC
 *     Android's default is AudioTrack and OpenSL ES is deprecated on
 *     modern Android; its clock jitter can make libVLC drop video
 *     frames to stay in sync. Prefs.audioOut() now defaults to
 *     "audiotrack" (fresh installs only; a saved choice is untouched),
 *     and Settings shows AudioTrack checked by default. OpenSL ES stays
 *     selectable. Deliberate deviation from spec point 7, recorded here.
 *  6. VIDEO STOPS ON INTERRUPT — onPause() pauses promptly and
 *     NOTHING auto-resumes it (4.1.2 Fix 4): backgroundPaused is set,
 *     the exact position is captured and the frozen frame is retained
 *     (PixelCopy overlay) so returning from Home/lock/recents shows
 *     the paused scene immediately, with a muted same-position
 *     preview redraw underneath. Playback restarts only when the
 *     user presses Play. (This supersedes the old autoPaused
 *     auto-resume.)
 *  7. TRACK-SWITCH WATCHDOG REMOVED — the v6 +150 ms seek nudge caused
 *     a visible frame skip. Only the transient-Paused auto-resume
 *     within the 300 ms switch window remains, and only when the user
 *     did not pause deliberately. No watchdog or seek runs during
 *     normal playback.
 *  8. KEPT: --avcodec-hw=any (Full acceleration), setVideoScale() only
 *     for aspect (never updateVideoSurfaces), 3 s auto-hide, tap to
 *     toggle, immersive fullscreen, no toasts.
 *  9. 4.1.3 START/RESUME JITTER — playback used to start the default
 *     track at 0:00, then switch tracks (unconditionally, even to
 *     the already-current track: decoder restart) and seek to the
 *     resume point on the first Playing event. Now :start-time and
 *     :audio-language/:sub-language media options preselect the
 *     resume point and preferred tracks before play; the post-start
 *     check switches only a track that is not already current
 *     (exact remembered name still wins), and a remembered audio
 *     pick starts muted until that check unmutes it, so no
 *     wrong-track blip is audible. See addTrackPreselectOptions
 *     for why exact-name preselection is not possible pre-play.
 *
 * v7 PLAYER UI — stock VLC faithfully (vlc_85.jpg), NexPlayer blue seek
 * bar instead of VLC orange: filename centred at top (2 lines); bottom
 * row [CC] [audio] [aspect + live Fit/Fill/16:9 label] ... centre small
 * play/pause circle ... [fullscreen-exit] [...] menu. "..." menu is a
 * dark scrollable popup with ONLY working entries (no dead Equalizer /
 * Play as audio / Pop-Up / Bookmarks / A-B repeat / chapter entries —
 * not feasible with the libVLC Java API, so they are omitted, not
 * faked). Audio & Subtitles is ONE panel with TWO COLUMNS, like VLC.
 * Double-tap seek shows "-10s (16:14)" / "+10s (16:34)" — target time
 * included. Video never moves, controls overlay with gradient scrims,
 * auto-hide after 3 s, tap to toggle, immersive fullscreen, no toasts.
 */
/** Chunk of PlayerActivity — split for size only; behavior identical to the
 *  original single file. See PlayerActivity for the assembled class. */
abstract class PlayerStartChunk extends PlayerEngineChunk {
    /** True once this start attempt has actually reached Playing.
     *  Gates the legacy password-in-URI retry: that fallback only
     *  makes sense for a start-up (auth) failure, never for an
     *  error after playback was already running. */
    private boolean reachedPlaying;
    /** Initial-buffering watchdog: a start that never reaches
     *  Playing (half-open SMB, sleeping disk, dead DLNA) used
     *  to sit on a black screen forever with no error. Safe
     *  shape only: armed at play(), cancelled by Playing /
     *  Paused / End / Error / background / user pause, fires
     *  once after a generous bound, and then only pauses +
     *  shows the normal playback error — no seek, no retry,
     *  no position save (a save at 0 would erase resume).
     *  Mid-playback rebuffering is never touched: once
     *  Playing was reached, this never arms again for the
     *  item. Generation-guarded against engine rebuilds. */
    private static final long BUFFERING_WATCHDOG_MS = 90_000L;
    private int bufferingWatchdogGeneration;
    private Runnable bufferingWatchdog;

    protected void armBufferingWatchdog() {
        cancelBufferingWatchdog();
        if (reachedPlaying || castMode != null) return;
        final int generation = ++bufferingWatchdogGeneration;
        final MediaPlayer mine = player;
        bufferingWatchdog = new Runnable() {
            @Override public void run() {
                if (generation != bufferingWatchdogGeneration) return;
                bufferingWatchdog = null;
                if (reachedPlaying || player == null || player != mine
                        || castMode != null || backgrounded || backgroundPaused
                        || userPaused || seekPreview
                        || isFinishing() || isDestroyed()) return;
                try { player.pause(); } catch (Exception ignored) {}
                abandonVideoAudioFocus();
                setPlayIcon(false);
                showErrorDialog(getString(R.string.player_error_playback));
            }
        };
        handler.postDelayed(bufferingWatchdog, BUFFERING_WATCHDOG_MS);
    }

    protected void cancelBufferingWatchdog() {
        bufferingWatchdogGeneration++;
        if (bufferingWatchdog != null) {
            handler.removeCallbacks(bufferingWatchdog);
            bufferingWatchdog = null;
        }
    }
    // ---- 5.1: module player events (PlayerEventHub) ----
    private PlayerEventHub.Session moduleSession;
    private String moduleSessionUri;
    private boolean moduleSessionStopped;

    /** Playing: start a session for a new file (or a replay after the
     *  previous one ended); the hub ignores repeats. */
    protected void moduleEventsPlaying() {
        if (playUri == null) return;
        if (moduleSession == null || moduleSessionStopped || !playUri.equals(moduleSessionUri)) {
            if (moduleSession != null && !moduleSessionStopped) moduleSession.stop(moduleTime(), false);
            clearAlarms();
            moduleSession = PlayerEventHub.DEFAULT.newSession();
            moduleSessionUri = playUri;
            moduleSessionStopped = false;
        }
        long len = 0;
        try { len = player != null ? player.getLength() : 0; } catch (Exception ignored) {}
        moduleSession.start(PlayerEventHub.screenFor(this,
                prefs != null && prefs.modulesTabShown()), playUri, title, len);
        kickAlarms();
    }

    protected void moduleEventsPosition() {
        if (moduleSession != null && !moduleSessionStopped)
            moduleSession.position(moduleTime(), android.os.SystemClock.elapsedRealtime());
    }

    protected void moduleEventsStop(boolean completed) {
        clearAlarms();
        if (moduleSession == null || moduleSessionStopped) return;
        moduleSession.stop(moduleTime(), completed);
        moduleSessionStopped = true;
    }

    private long moduleTime() {
        try { return player != null ? Math.max(0, player.getTime()) : 0; }
        catch (Exception e) { return 0; }
    }

    // ---- 5.2: module position alarms (PositionAlarms) ----
    final PositionAlarms alarms = new PositionAlarms();
    private final android.os.Handler alarmHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean alarmTicking;
    private final Runnable alarmTick = new Runnable() {
        @Override public void run() {
            alarmTicking = false;
            boolean playing;
            try { playing = player != null && FrameStep.playingForModules(player.isPlaying(), seekPreview); }
            catch (Exception e) { playing = false; }
            if (!alarms.armed() || !playing) {
                // Paused-seek preview: keep watching, playback resumes soon.
                if (alarms.armed() && seekPreview) kickAlarms();
                return;
            }
            long pos;
            try { pos = player.getTime(); } catch (Exception e) { return; }
            for (PositionAlarms.Fired f : alarms.tick(pos)) {
                try { f.cb.onReached((android.app.Activity) PlayerStartChunk.this, pos); }
                catch (Throwable t) {
                    try { NexLog.survived("NexModules", "position alarm failed in " + f.moduleId, t); }
                    catch (Throwable ignored) {}
                }
            }
            kickAlarms();
        }
    };

    /** Starts the 20 ms ticker if an alarm is armed and it isn't
     *  running; it stops itself when nothing is armed or not playing. */
    void kickAlarms() {
        if (alarmTicking || !alarms.armed()) return;
        alarmTicking = true;
        alarmHandler.postDelayed(alarmTick, PositionAlarms.TICK_MS);
    }

    /** New file, stop, destroy: every alarm goes. */
    protected void clearAlarms() {
        alarms.clearAll();
        alarmHandler.removeCallbacks(alarmTick);
        alarmTicking = false;
    }
    // Cross-chunk declarations (implemented in a later chunk).
    protected abstract boolean addTrackPreselectOptions(Media media);
    protected abstract void applyPreferredTracks();
    protected abstract void attachPassedSubtitles(Media media, List<String> subtitles);
    protected abstract void cancelSeekPreview(boolean pausePlayer);
    protected abstract long clampPausedTarget(long targetMs);
    protected abstract void observeVideoSurface();
    protected abstract void restoreStartupVolume();
    protected abstract void safeSetTime(long targetMs);
    protected abstract void showErrorDialog(String message);
    protected abstract Uri toUri(String uri);
    // Cross-chunk declarations (implemented in a later chunk).
    protected abstract void clearReturnFrame();
    protected abstract void setPlayIcon(boolean playing);
    protected boolean startPlayback(boolean forceV1, boolean deferIfBackgrounded) {
        if (isFinishing() || isDestroyed()) return false;
        if (backgrounded) {
            // Never start (or restart) playback in the background.
            // A new item the user just opened may start on return;
            // an error retry waits for a manual Play press instead.
            if (deferIfBackgrounded) {
                pendingStart = true;
            } else {
                pendingErrorRetry = true;
                backgroundPaused = true;
                setPlayIcon(false);
            }
            return false;
        }
        pendingStart = false;
        pendingErrorRetry = false;
        backgroundPaused = false;
        // A fresh attempt that has not used the legacy URI retry
        // has not played yet. (The legacy retry itself re-enters
        // here with smbLegacyUriRetry set; reachedPlaying is
        // already false on that path by construction.)
        if (!smbLegacyUriRetry) reachedPlaying = false;
        returnPositionMs = -1;
        clearReturnFrame();
        handler.removeCallbacks(trackSwitchResume);
        trackSwitching = false;
        if (playUri == null || playUri.isEmpty()) {
            showErrorDialog(getString(R.string.player_error_no_video));
            return false;
        }
        // 5.4.9 VLC-style routing: a renderer selected through
        // the generic cast bridge turns normal play into cast
        // playback (no local engine is created). Vault never
        // casts. If the selection went away while this player
        // was open (Displays DISCONNECT), fall through local.
        if (PlayerCastMode.shouldRoute(this, vaultPlayback)) {
            // Latch portrait before the controller builds,
            // whichever path routed here (open, next
            // episode, Displays pick).
            castPortraitLatch = true;
            applyOrientation();
            CastStageLog.append(this, "route-cast");
            return startCastPlayback();
        }
        // 5.4.13 disconnect-to-local sequencing (docs §24
        // residual seam): a cast player may still be
        // releasing asynchronously (Disconnect / DISCONNECT
        // / module removal). Creating the local LibVLC over
        // that sout teardown is the same instance-overlap
        // crash class, so wait it out off-main once per
        // release, then re-enter. Bounded: after 5 s local
        // playback starts anyway rather than hanging.
        Object castRelease = CastBridge.pendingReleaseToken();
        if (castRelease != null
                && castRelease != castReleaseWaited) {
            castReleaseWaited = castRelease;
            final boolean fv1 = forceV1;
            final boolean defer = deferIfBackgrounded;
            new Thread(() -> {
                CastBridge.awaitRelease(castRelease, 5000);
                handler.post(() -> {
                    if (!isFinishing() && !isDestroyed())
                        startPlayback(fv1, defer);
                });
            }, "cast-release-wait").start();
            return true;
        }
        if (castMode != null) {
            castMode.close();
            castMode = null;
            restoreLocalControls();
        }
        cancelSeekPreview(true);
        handler.removeCallbacks(coalescedSeek);
        pendingSeekTarget = -1;
        pendingSeekPreview = false;
        if (player != null) {
            // Stop BEFORE detach on this synchronous rebuild
            // path: detaching first left native teardown
            // probing OpenGL on a dead window (22x "cannot
            // create EGL window surface" in the 13:58 log).
            // Stop already ran synchronously here, so this
            // adds no new blocking. onDestroy keeps its
            // detach-sync/stop-background order (ANR safety).
            try { player.setEventListener(null); } catch (Exception ignored) {}
            try { player.stop(); } catch (Exception ignored) {}
            try { player.detachViews(); } catch (Exception ignored) {}
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
        closeExternalPfd();
        if (libVLC != null) {
            try { libVLC.release(); } catch (Exception ignored) {}
            libVLC = null;
        }
        // v9: safe construction — full option set first, minimal
        // known-good v7 set as the fallback. Only if BOTH fail is the
        // error shown, with the ACTUAL exception message.
        libVLC = createLibVLC(forceV1);
        if (libVLC == null) {
            showErrorDialog(getString(R.string.player_error_engine,
                    libVlcError == null ? getString(R.string.player_error_unknown) : libVlcError));
            return false;
        }
        try {
            player = new MediaPlayer(libVLC);
        } catch (Exception e) {
            // Native player construction must not crash the
            // start page; surface it as the engine error.
            NexLog.survived("create media player", e);
            player = null;
            forceHidePortraitCover();
            showErrorDialog(getString(R.string.player_error_engine,
                    e.getMessage() == null
                            ? getString(R.string.player_error_unknown)
                            : e.getMessage()));
            return false;
        }
        if (videoLayout != null) videoLayout.setKeepScreenOn(true);
        // attachViews(videoLayout, DisplayManager, subtitles, textureView).
        // The 2nd arg is a DisplayManager, NOT a subtitle view — VideoHelper
        // creates its OWN video and subtitle SurfaceViews inside the
        // VLCVideoLayout and wires them via IVLCVout itself. (true, false)
        // = subtitle surface + SurfaceView video (hardware overlay plane),
        // exactly like stock VLC; (true, true) would be TextureView (GPU
        // composition) — do NOT use it. Do NOT add another surface or call
        // setSubtitlesView — that was the v6 redundant-surface bug.
        try {
            player.attachViews(videoLayout, null, true, false);
        } catch (Exception e) {
            // Attach can throw when the layout/surface is being
            // torn down or recreated mid-rotation; that is an
            // engine error for the user, not a crash.
            NexLog.survived("attach video views", e);
            forceHidePortraitCover();
            showErrorDialog(getString(R.string.player_error_engine,
                    e.getMessage() == null
                            ? getString(R.string.player_error_unknown)
                            : e.getMessage()));
            return false;
        }
        invalidateAspectApply();
        observeVideoSurface();
        try {
            resetUserZoom();
            applyAspectMode();
        } catch (Exception ignored) {}

        player.setEventListener(new MediaPlayer.EventListener() {
            @Override public void onEvent(MediaPlayer.Event event) {
                switch (event.type) {
                    case MediaPlayer.Event.Playing:
                        reachedPlaying = true;
                        cancelBufferingWatchdog();
                        // First real frames: the start cover may
                        // lift (held cold-start cover: two frames
                        // + fade; otherwise geometry-guarded).
                        liftStartCoverOnPlaying();
                        // 4.1: the paused-seek preview plays for 0.2 s —
                        // keep showing Play, and keep the seek target.
                        if (seekPreview) break;
                        moduleEventsPlaying();
                        // Playback (re)started while backgrounded, or
                        // after a background pause without the user
                        // pressing Play (track-switch resume, repeat,
                        // stray native restart): pause it again at
                        // once. Manual Play clears backgroundPaused
                        // BEFORE calling play(), so it passes here.
                        if ((backgrounded || backgroundPaused) && player != null) {
                            backgroundPaused = true;
                            if (returnPositionMs < 0) {
                                try { returnPositionMs = player.getTime(); }
                                catch (Exception ignored) {}
                            }
                            try { player.pause(); } catch (Exception ignored) {}
                            setPlayIcon(false);
                            break;
                        }
                        clearReturnFrame();
                        returnPositionMs = -1;
                        pausedSeekTarget = -1;
                        setPlayIcon(true);
                        // 4.1.3: resume position + track language were
                        // preselected via media options BEFORE play
                        // (:start-time / :audio-language /
                        // :sub-language), so playback begins at the
                        // resume point on the right tracks — no
                        // post-start seek, no decoder restart. This
                        // once-per-playback check only switches a
                        // track if the exact remembered track is not
                        // already current, and only seeks if the core
                        // plainly ignored :start-time.
                        if (!prefTracksApplied) applyPreferredTracks();
                        if (!seekedToResume) {
                            // No :start-time was set (should not
                            // happen — startPlayback always resolves
                            // the resume position): old behaviour.
                            seekedToResume = true;
                            long resume = history.resumePosition(historyKey);
                            if (resume > 0) safeSetTime(resume);
                        } else if (pendingResumeMs > 3000) {
                            long t = -1;
                            try { t = player.getTime(); } catch (Exception ignored) {}
                            // Started at ~0 despite :start-time.
                            // The first Playing position read can
                            // be stale (26 Dec log: duplicate
                            // resume seek -> "no reference clock"
                            // mediacodec errors), so re-check
                            // after buffering settles and seek
                            // only if still at ~0 and the user
                            // has not seeked meanwhile. A keyframe
                            // landing seconds before target is NOT
                            // this (t well past 1.5 s), left alone.
                            if (t >= 0 && t < 1500) {
                                final long resumeTarget = pendingResumeMs;
                                final long seekStamp = lastSeekAtMs;
                                handler.postDelayed(new Runnable() {
                                    @Override public void run() {
                                        if (player == null || backgrounded
                                                || isFinishing()
                                                || isDestroyed()
                                                || lastSeekAtMs != seekStamp)
                                            return;
                                        long now = -1;
                                        try { now = player.getTime(); }
                                        catch (Exception ignored) {}
                                        if (now >= 0 && now < 1500)
                                            safeSetTime(resumeTarget);
                                    }
                                }, 1200);
                            }
                        }
                        pendingResumeMs = 0;
                        // Unmute only now: exact tracks + position
                        // are settled, so the first audible frames
                        // are the right track at the right place.
                        restoreStartupVolume();
                        break;
                    case MediaPlayer.Event.Paused:
                        cancelBufferingWatchdog();
                        setPlayIcon(false);
                        // v7: libVLC can briefly report Paused right after
                        // an audio/subtitle track change even though the
                        // user never pressed pause. If a track switch is
                        // in progress and the user did not pause
                        // themselves, resume once after 300 ms. That is
                        // the ONLY auto-resume here — the v6 watchdog's
                        // +150 ms seek nudge is deleted (it caused a
                        // visible frame skip), and nothing runs during
                        // normal playback.
                        if (trackSwitching && !userPaused && !backgroundPaused
                                && !backgrounded && !isFinishing() && player != null) {
                            handler.removeCallbacks(trackSwitchResume);
                            handler.postDelayed(trackSwitchResume, 300);
                        } else {
                            trackSwitching = false;
                        }
                        break;
                    case MediaPlayer.Event.Stopped:
                        setPlayIcon(false);
                        break;
                    case MediaPlayer.Event.EndReached:
                        cancelBufferingWatchdog();
                        abandonVideoAudioFocus();
                        // A paused-seek preview must never finish the
                        // player or trigger repeat-one (seeking to
                        // the last moment used to do both). End the
                        // preview paused, volume restored, on the
                        // seek target instead.
                        if (seekPreview) {
                            cancelSeekPreview(true);
                            if (pausedSeekTarget >= 0) safeSetTime(clampPausedTarget(pausedSeekTarget));
                            setPlayIcon(false);
                            break;
                        }
                        moduleEventsStop(true);
                        // Ended while backgrounded / background-paused
                        // / finishing: never finish, repeat or advance
                        // unseen. Stay paused at the end; Play is the
                        // user's call.
                        if (backgrounded || backgroundPaused || isFinishing() || isDestroyed()) {
                            savePosition();
                            if (!isFinishing() && !isDestroyed()) {
                                backgroundPaused = true;
                                clearReturnFrame();
                                try {
                                    long len = player != null ? player.getLength() : -1;
                                    if (len > 0) returnPositionMs = len;
                                } catch (Exception ignored) {}
                                setPlayIcon(false);
                                updateProgressUi();
                            }
                            break;
                        }
                        clearReturnFrame();
                        returnPositionMs = -1;
                        savePosition();
                        // 4.5.2: hidden playback records no watched
                        // entry; remember the genuine end in memory
                        // only, so Up next still offers from the
                        // folder listing.
                        if (!repeatOne && (ProfileLock.on()
                                || prefs != null && prefs.hiddenFoldersPrivate()
                                && HiddenPaths.isHidden(historyKey))) {
                            PlaybackLauncher.endedPrivateUri = historyKey;
                        }
                        if (repeatOne && player != null && !backgrounded && !backgroundPaused) {
                            // Repeat one: replay the same file from the start.
                            try {
                                safeSetTime(0);
                                requestVideoAudioFocus();
                                player.play();
                            } catch (Exception ignored) { finish(); }
                        } else {
                            externalPlaybackCompleted = true;
                            finish();
                        }
                        break;
                    case MediaPlayer.Event.EncounteredError:
                        cancelBufferingWatchdog();
                        // v8/v9: one retry with the OTHER SMB mode before
                        // giving up. SMB1 -> SMB2/3 (upward) is always
                        // allowed; SMB2/3 -> SMB1 (downward, unsigned,
                        // credentials) only when Prefer SMB 1 is ON —
                        // never a silent downgrade. SMB URIs, once.
                        // v9: startPlayback() itself rebuilds the engine
                        // with the safe construction (full set, then
                        // minimal set), so this retry reuses it.
                        if (isFinishing() || isDestroyed()) break;
                        clearReturnFrame();
                        if (!smbLegacyUriRetry && !reachedPlaying
                                && playUri != null
                                && playUri.startsWith("smb://")
                                && smbUser != null && !smbUser.isEmpty()
                                && smbUser.indexOf('@') < 0) {
                            // Bare-URI + credential options failed
                            // BEFORE playback ever started: one
                            // retry with the legacy password-in-URI
                            // form before giving up. An error after
                            // Playing (codec, network drop, …) must
                            // never restart with the password in the
                            // URI — libVLC logs that form on every
                            // open — and a playUri carrying no
                            // userinfo (e.g. a username containing
                            // '@', see SmbUriChunk.playUri) must not
                            // retry either: the retry drops the
                            // credential options, so it would be a
                            // guest attempt, not a legacy one.
                            smbLegacyUriRetry = true;
                            seekedToResume = false;
                            prefTracksApplied = false;
                            startPlayback(forceSmb1, false);
                        } else if (!smbRetryDone && playUri != null && playUri.startsWith("smb://")
                                && (forceSmb1 || (prefs != null && prefs.preferSmb1()))) {
                            smbRetryDone = true;
                            forceSmb1 = !forceSmb1;
                            seekedToResume = false;
                            prefTracksApplied = false;
                            // Backgrounded: startPlayback defers this
                            // to a manual Play press (no surprise
                            // restart, no dialog in the background).
                            startPlayback(forceSmb1, false);
                        } else if (backgrounded) {
                            abandonVideoAudioFocus();
                            pendingErrorMessage = getString(R.string.player_error_playback);
                            backgroundPaused = true;
                            setPlayIcon(false);
                        } else {
                            abandonVideoAudioFocus();
                            showErrorDialog(getString(R.string.player_error_playback));
                        }
                        break;
                    case MediaPlayer.Event.TimeChanged:
                    case MediaPlayer.Event.LengthChanged:
                        // Keep the bar/labels honest between updater
                        // ticks (and right after a seek lands).
                        updateProgressUi();
                        if (event.type == MediaPlayer.Event.TimeChanged) moduleEventsPosition();
                        break;
                }
            }
        });

        // 26 Dec 2026: bare SMB URI + :smb-user/:smb-pwd media
        // options added below (the browse/cast method, device-
        // proven), plus the global --smb-user/--smb-pwd engine
        // options. Password-in-URI userinfo is deprecated in
        // libVLC 3.7.8 and logged on every open; it survives
        // only as the one pre-Playing EncounteredError fallback
        // retry (smbLegacyUriRetry), so a server that somehow needs
        // it still plays. playUri itself is unchanged (history
        // key, retry checks).
        String mediaUriText = playUri;
        if (playUri != null && playUri.startsWith("smb://")) {
            // M9: playUri arrives bare; the legacy userinfo
            // form is rebuilt here, only for the one retry.
            mediaUriText = smbLegacyUriRetry
                    ? SmbClient.playUri(playUri, smbUser, smbPass)
                    : SmbClient.stripCredentials(playUri);
        }
        Uri mediaUri = toUri(mediaUriText);
        Media media;
        try {
            media = createMedia(mediaUri);
        } catch (Exception e) {
            NexLog.survived("create media", e);
            media = null;
        }
        if (media == null) {
            forceHidePortraitCover();
            showErrorDialog(getString(R.string.player_error_playback));
            return false;
        }
        // v1.0 FINAL — per-media hardware decoding, exactly like VLC's
        // VLCOptions.setMediaOptions(): Full/Decoding ->
        // setHWDecoderEnabled(true, true); Disabled -> (false, false);
        // "auto" -> NO call (VLC leaves the defaults). Decoding-only
        // also adds VLC's exact media options :no-mediacodec-dr and
        // :no-omxil-dr. Media.setHWDecoderEnabled exists in the
        // libvlc 3.6.5 Java API (verified with javap on the AAR's
        // classes.jar), and "mediacodec-dr"/"omxil-dr" both occur in
        // libvlc.so, so these are registered in this engine. This is
        // in ADDITION to the global --avcodec-hw option, not a
        // replacement — same as VLC, which passes both.
        try {
            String hwMode = prefs.hwAccel();
            if ("disabled".equals(hwMode)) {
                media.setHWDecoderEnabled(false, false);
            } else if ("full".equals(hwMode) || "decoding".equals(hwMode)) {
                media.setHWDecoderEnabled(true, true);
                if ("decoding".equals(hwMode)) {
                    media.addOption(":no-mediacodec-dr");
                    media.addOption(":no-omxil-dr");
                }
            }
        } catch (Exception ignored) {}
        // Bare-URI SMB credentials as per-media options (see
        // media URI construction above). Skipped on the legacy
        // userinfo retry, where the URI already carries them.
        if (!smbLegacyUriRetry && playUri != null
                && playUri.startsWith("smb://")) {
            try {
                for (String opt : SmbClient.smbCredentialOptions(smbUser, smbPass)) {
                    media.addOption(opt);
                }
            } catch (Exception ignored) {}
        }
        // HTTP(S) streaming options (LAMPA / TorrServe / HLS / DASH / IPTV):
        // auto-reconnect on transient drops, plus strictly sanitized
        // User-Agent and Referer headers when supplied by the caller.
        if (ExternalStreamIntent.isHttpUri(playUri)) {
            try {
                media.addOption(":http-reconnect");
                if (externalUserAgent != null && !externalUserAgent.isEmpty()) {
                    media.addOption(":http-user-agent=" + externalUserAgent);
                }
                if (externalReferer != null && !externalReferer.isEmpty()) {
                    media.addOption(":http-referrer=" + externalReferer);
                }
            } catch (Exception ignored) {}
        }
        // v7: attach ONLY the subtitle URIs BrowserActivity passed in
        // (it already listed the folder). No extras -> no external
        // subtitles; embedded tracks still work. NEVER list a folder
        // over the network here — that blocked the UI thread at
        // playback start in v6.
        attachPassedSubtitles(media, subtitleUris);
        // 4.1.3 start/resume jitter fix: hand libVLC the resume
        // position and the preferred track languages as MEDIA
        // OPTIONS, before play — the same :start-time form stock VLC
        // uses (PlaybackController). Playback then begins AT the
        // resume point with the right-language tracks selected by
        // the core's own es selection, instead of starting the
        // default track at 0:00 and blipping through a post-start
        // track switch + seek (decoder restart, ms of missing
        // audio). "Play from start" (seekedToResume already true)
        // and no saved position both mean: no option, start at 0.
        pendingResumeMs = 0;
        if (!seekedToResume) {
            long resume = 0;
            if (externalStartPosMs > 0) {
                resume = externalStartPosMs;
                externalStartPosMs = -1;
            } else {
                try {
                    if (history != null) resume = history.resumePosition(historyKey);
                } catch (Exception ignored) {}
            }
            seekedToResume = true;
            if (resume > 0) {
                pendingResumeMs = resume;
                // Decimal seconds; an integer-typed parse would
                // still land on the whole second, never fail.
                media.addOption(":start-time=" + String.format(
                        java.util.Locale.US, "%.3f", resume / 1000.0));
                // Show the resume time at once instead of flashing
                // 0:00 until the first progress tick.
                if (tvTimeCurrent != null) tvTimeCurrent.setText(PlayerReturnChunk.fmt(resume));
            }
        }
        boolean muteForExactAudio = addTrackPreselectOptions(media);
        try {
            player.setMedia(media);
        } catch (Exception e) {
            NexLog.survived("set media", e);
            try { media.release(); } catch (Exception ignored) {}
            forceHidePortraitCover();
            showErrorDialog(getString(R.string.player_error_playback));
            return false;
        }
        media.release();
        // A remembered audio pick can only be preselected by
        // LANGUAGE (exact track IDs/names exist only once playback
        // starts — see addTrackPreselectOptions), so when one is in
        // force, start muted and let the first Playing event unmute
        // after the exact-name check. No black screen, no delay:
        // video starts immediately, only a possible wrong-track
        // blip is silenced.
        startupMuted = false;
        if (muteForExactAudio) {
            try {
                int v = player.getVolume();
                // 5.3.1 (TV 5.0.4 fix ported): never capture 0 —
                // before the audio output primes over SMB
                // getVolume() can read a transient 0, and
                // restoring it on Playing left silent playback
                // until seek/restart. In-app volume is always 100.
                startupVolume = v > 0 ? v : 100;
                player.setVolume(0);
                startupMuted = true;
            } catch (Exception ignored) {
                startupMuted = false;
            }
        }
        requestVideoAudioFocus();
        // Speed survives an engine rebuild (error retry,
        // disconnect-to-local): a fresh MediaPlayer starts at
        // 1.0x while the label still showed the chosen rate.
        if (playbackRate != 1.0f) {
            try { player.setRate(playbackRate); } catch (Exception ignored) {}
        }
        try {
            player.play();
        } catch (Exception e) {
            NexLog.survived("start playback", e);
            forceHidePortraitCover();
            showErrorDialog(getString(R.string.player_error_playback));
            return false;
        }
        armBufferingWatchdog();
        return true;
    }

    /** Cast playback for this item: resume position and the
     *  .vtt sidecar travel with the load; local controls hide
     *  behind the cast panel (top bar/back/title stay). */
    /** Generation of the latest cast start; a local-engine
     *  teardown callback from an older start (user left,
     *  disconnected, or opened another file meanwhile)
     *  must never issue its cast load. */
    private int castStartGeneration;
    /** Cast release token already waited out (above). */
    private Object castReleaseWaited;

    protected boolean startCastPlayback() {
        CastStageLog.append(this, "cast-start-teardown");
        // Crash guard (5.4.12 sequencing): no local
        // player/vout may live while casting, and the cast
        // load must not start until the local engine is
        // fully released — two LibVLC instances overlapping
        // sout is a crash suspect. But the teardown itself
        // (stop/release/libVLC.release over SMB) blocked
        // the main thread: the dim/hang before "keeps
        // stopping". So: listener-null + detach on main,
        // stop/release on a background thread, cast load
        // from its main-thread callback. No local surface
        // attach happens while a renderer is connected,
        // and there is still no silent local fallback.
        final int generation = ++castStartGeneration;
        // 5.4.13: local surface callbacks must not stay
        // armed in cast mode. A surfaceCreated/Changed
        // during cast (rotation, return) posted the local
        // return-redraw against a torn-down local engine.
        // Disarm here; observeVideoSurface re-arms on the
        // next local attach, and the callback/redraw also
        // guard on castMode.
        if (observedSurface != null) {
            try {
                observedSurface.getHolder()
                        .removeCallback(surfaceCallback);
            } catch (Exception ignored) {}
            observedSurface = null;
        }
        handler.removeCallbacks(redrawAfterReturnRunnable());
        cancelSeekPreview(true);
        handler.removeCallbacks(coalescedSeek);
        handler.removeCallbacks(trackSwitchResume);
        trackSwitching = false;
        pendingSeekTarget = -1;
        pendingSeekPreview = false;
        final MediaPlayer localPlayer = player;
        player = null;
        final org.videolan.libvlc.LibVLC localVlc = libVLC;
        libVLC = null;
        final android.os.ParcelFileDescriptor localPfd =
                externalPfd;
        externalPfd = null;
        if (localPlayer != null) {
            try { localPlayer.setEventListener(null); }
            catch (Exception ignored) {}
            try {
                if (!localPlayer.isReleased()
                        && localPlayer.getVLCVout()
                                .areViewsAttached())
                    localPlayer.detachViews();
            } catch (Exception ignored) {}
        }
        if (isFinishing() || isDestroyed()) {
            releaseLocalEngineAsync(localPlayer, localVlc,
                    localPfd, null);
            return true;
        }
        if (castMode == null) {
            castMode = PlayerCastMode.create(this,
                    new PlayerCastMode.Callbacks() {
                @Override public void saveCastPosition(
                        long pos, long dur) {
                    if (!vaultPlayback && history != null
                            && historyKey != null) {
                        try {
                            history.savePosition(
                                    historyKey, pos, dur);
                        } catch (Exception ignored) {}
                    }
                }
                @Override public void disconnectToLocal(long pos) {
                    // Invalidate any pending teardown
                    // callback: it must not cast after the
                    // user chose local playback.
                    castStartGeneration++;
                    castMode = null;
                    restoreLocalControls();
                    // Local playback resumes at the cast
                    // position (saved above via saveNow).
                    seekedToResume = false;
                    prefTracksApplied = false;
                    startPlayback(forceSmb1, true);
                }
                @Override public void castStopped() {
                    castStartGeneration++;
                    castMode = null;
                    finish();
                }
            });
            // No bridge: still no silent local fallback —
            // the caller routed here because a renderer is
            // connected; show the error instead of playing
            // on the phone.
            if (castMode == null) {
                releaseLocalEngineAsync(localPlayer, localVlc,
                        localPfd, null);
                showErrorDialog("Couldn't start on the TV");
                return true;
            }
        }
        if (topBar != null)
            topBar.setVisibility(android.view.View.GONE);
        if (centerControls != null)
            centerControls.setVisibility(
                    android.view.View.GONE);
        if (controlsBar != null)
            controlsBar.setVisibility(android.view.View.GONE);
        if (tapOverlay != null) tapOverlay.setClickable(false);
        View subs = findViewById(R.id.btnSubtitles);
        if (subs != null) subs.setVisibility(android.view.View.GONE);
        View more = findViewById(R.id.btnMore);
        if (more != null) more.setVisibility(android.view.View.GONE);
        long resume = 0;
        if (!seekedToResume && history != null) {
            try { resume = history.resumePosition(historyKey); }
            catch (Exception ignored) {}
        }
        seekedToResume = true;
        final PlayerCastMode mode = castMode;
        final long resumeMs = resume;
        // Panel up now ("Connecting…"); load only after
        // the local engine is gone.
        long knownDur = 0;
        if (history != null) {
            try { knownDur = history.durationMs(historyKey); }
            catch (Exception ignored) {}
        }
        // Bare SMB URI for cast too: CastVlcEngine then adds
        // :smb-user/:smb-pwd media options itself (its guard
        // suppresses them when userinfo is present).
        mode.prepare(SmbClient.stripCredentials(playUri), title,
                PlayerCastMode.castSubtitle(subtitleUris),
                smbUser, smbPass, smbDomain, historyKey,
                fileSizeBytes, knownDur);
        // Notification reopen: screen only, the file is
        // already casting — never reload it.
        // Re-opening the file that is already casting shows
        // the controller; it must never reload/restart it.
        final boolean reopenOnly = castReopen
                || PlayerCastMode.isCastingSame(this, SmbClient.stripCredentials(playUri));
        castReopen = false;
        if (localPlayer == null && localVlc == null) {
            if (localPfd != null) {
                try { localPfd.close(); }
                catch (Exception ignored) {}
            }
            if (!reopenOnly) mode.beginLoad(resumeMs);
            return true;
        }
        releaseLocalEngineAsync(localPlayer, localVlc,
                localPfd, () -> {
            // Stale when the user left/disconnected/stopped
            // or a newer start superseded this one.
            if (generation != castStartGeneration
                    || castMode != mode
                    || isFinishing() || isDestroyed())
                return;
            if (!reopenOnly) mode.beginLoad(resumeMs);
        });
        return true;
    }

    /** Stop/release the captured local engine off the main
     *  thread (VLC PlayerController.release runs on IO),
     *  then run {@code after} on main. Fields were already
     *  nulled by the caller, so nothing else can touch
     *  these instances. */
    private void releaseLocalEngineAsync(
            MediaPlayer localPlayer,
            org.videolan.libvlc.LibVLC localVlc,
            android.os.ParcelFileDescriptor localPfd,
            Runnable after) {
        if (localPlayer == null && localVlc == null
                && localPfd == null) {
            if (after != null) handler.post(after);
            return;
        }
        new Thread(() -> {
            if (localPlayer != null) {
                // Local player only (not the cast player):
                // stop ends local playback promptly; this
                // is the pre-existing local teardown order,
                // just off the main thread now.
                try {
                    if (!localPlayer.isReleased())
                        localPlayer.stop();
                } catch (Exception ignored) {}
                try {
                    if (!localPlayer.isReleased())
                        localPlayer.release();
                } catch (Exception ignored) {}
            }
            if (localPfd != null) {
                try { localPfd.close(); }
                catch (Exception ignored) {}
            }
            if (localVlc != null) {
                try { localVlc.release(); }
                catch (Exception ignored) {}
            }
            if (after != null) handler.post(after);
        }, "cast-local-teardown").start();
    }

    protected void restoreLocalControls() {
        castReopen = false;
        // Explicit return to local playback: the video
        // orientation applies again from here.
        castPortraitLatch = false;
        if (topBar != null)
            topBar.setVisibility(android.view.View.VISIBLE);
        // Back to the video orientation (cast was portrait).
        applyOrientation();
        if (centerControls != null)
            centerControls.setVisibility(
                    android.view.View.VISIBLE);
        if (controlsBar != null)
            controlsBar.setVisibility(android.view.View.VISIBLE);
        if (tapOverlay != null) tapOverlay.setClickable(true);
        View subs = findViewById(R.id.btnSubtitles);
        if (subs != null)
            subs.setVisibility(android.view.View.VISIBLE);
        View more = findViewById(R.id.btnMore);
        if (more != null)
            more.setVisibility(android.view.View.VISIBLE);
    }

    /** Build the libVLC Media for this item. content:// (external
     *  Open-with) goes through a ContentResolver file descriptor —
     *  Media(Uri) would hand the core a location it cannot open.
     *  Everything else (local path, file://, smb://) keeps the
     *  exact URI path used before. */
    protected Media createMedia(Uri mediaUri) {
        if (mediaUri != null && "content".equals(mediaUri.getScheme())) {
            try {
                externalPfd = getContentResolver().openFileDescriptor(mediaUri, "r");
                if (externalPfd != null) {
                    return new Media(libVLC, externalPfd.getFileDescriptor());
                }
            } catch (Exception e) {
                NexLog.survived("open external content uri", e);
                closeExternalPfd();
            }
        }
        // 5.3: a computer name becomes its IP for libVLC (cache only).
        if (mediaUri != null && "smb".equals(mediaUri.getScheme())) {
            mediaUri = Uri.parse(SmbHostResolver.toVlc(mediaUri.toString()));
        }
        return new Media(libVLC, mediaUri);
    }

    protected void closeExternalPfd() {
        if (externalPfd != null) {
            try { externalPfd.close(); } catch (Exception ignored) {}
            externalPfd = null;
        }
    }

    // ------------------------------------------------------------ 4.1 screen fit

    protected WindowInsetsCompat lastInsets;

    /** Pad the top bar and the bottom controls by the cutout / visible
     *  system bars, and in portrait tighten the tools row so all of it
     *  fits: smaller side padding, Next episode as an icon-only pill. */
}
