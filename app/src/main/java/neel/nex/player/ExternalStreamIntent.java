package neel.nex.player;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;

import java.util.ArrayList;
import java.util.Locale;

/**
 * External streaming & player-intent helper (LAMPA, TorrServe, MX Player,
 * VLC Android, IPTV/Stremio/browsers).
 *
 * Security boundary (H2): OpenWithActivity never copies arbitrary extras
 * from an untrusted caller into the internal PlayerActivity intent.
 * Instead, this class parses ONLY strictly allowlisted, sanitized external
 * metadata (display title, start position, return_result flag, safe HTTP
 * headers User-Agent/Referer, http(s) subtitles, and network playlist
 * entries) and transfers it through a short-lived, single-use, URI-matched
 * in-process handoff slot. Internal extras (SMB logins, Vault flags, local
 * folder paths) can never be forged by an external caller.
 */
final class ExternalStreamIntent {
    private ExternalStreamIntent() {}

    static final int MAX_TITLE_CHARS = 200;
    static final int MAX_HEADER_CHARS = 512;
    static final int MAX_SUBTITLES = 16;
    static final int MAX_PLAYLIST = 500;
    private static final long HANDOFF_TTL_MS = 30_000L;

    static final String[] AUDIO_EXT = {
            "mp3", "flac", "wav", "ogg", "oga", "m4a", "aac", "opus",
            "wma", "amr", "mid", "midi", "aif", "aiff", "ape", "mpc"};
    static final String[] VIDEO_EXT = {
            "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v",
            "3gp", "3gpp", "ts", "m2ts", "mts", "vob", "mpg", "mpeg",
            "ogv", "f4v", "rm", "rmvb", "asf", "divx",
            "m3u8", "m3u", "mpd", "ism", "f4m"};

    static final class Parsed {
        final String uri;
        final String title;
        /** Requested start position in ms, or -1 if caller did not specify. */
        final long positionMs;
        final boolean returnResult;
        final String userAgent;
        final String referer;
        final ArrayList<String> subtitles;
        final ArrayList<String> playlistUris;
        final ArrayList<String> playlistTitles;
        final int playlistIndex;

        Parsed(String uri, String title, long positionMs, boolean returnResult,
               String userAgent, String referer, ArrayList<String> subtitles,
               ArrayList<String> playlistUris, ArrayList<String> playlistTitles,
               int playlistIndex) {
            this.uri = uri;
            this.title = title;
            this.positionMs = positionMs;
            this.returnResult = returnResult;
            this.userAgent = userAgent;
            this.referer = referer;
            this.subtitles = subtitles;
            this.playlistUris = playlistUris;
            this.playlistTitles = playlistTitles;
            this.playlistIndex = playlistIndex;
        }
    }

    private static final class Handoff {
        final String uri;
        final Parsed parsed;
        final long createdAtMs;
        Handoff(String uri, Parsed parsed, long createdAtMs) {
            this.uri = uri;
            this.parsed = parsed;
            this.createdAtMs = createdAtMs;
        }
    }

    private static Handoff pendingHandoff;

    static synchronized void stash(String uri, Parsed parsed) {
        if (uri == null || parsed == null) {
            pendingHandoff = null;
            return;
        }
        pendingHandoff = new Handoff(uri, parsed, System.currentTimeMillis());
    }

    static synchronized Parsed take(String uri) {
        Handoff h = pendingHandoff;
        pendingHandoff = null;
        if (h == null || uri == null) return null;
        if (System.currentTimeMillis() - h.createdAtMs > HANDOFF_TTL_MS) return null;
        return uri.equals(h.uri) ? h.parsed : null;
    }

    // ---- scheme & MIME classification (pure, unit-tested) ----

    static boolean isHttpScheme(String scheme) {
        if (scheme == null) return false;
        String s = scheme.toLowerCase(Locale.ROOT);
        return "http".equals(s) || "https".equals(s);
    }

    static boolean isDirectStreamScheme(String scheme) {
        if (scheme == null) return false;
        String s = scheme.toLowerCase(Locale.ROOT);
        return "rtsp".equals(s) || "rtmp".equals(s) || "rtmps".equals(s)
                || "mms".equals(s) || "mmsh".equals(s)
                || "rtp".equals(s) || "udp".equals(s);
    }

    static boolean isNetworkScheme(String scheme) {
        return isHttpScheme(scheme) || isDirectStreamScheme(scheme);
    }

    static boolean isAllowedScheme(String scheme) {
        if (scheme == null) return false;
        String s = scheme.toLowerCase(Locale.ROOT);
        return "content".equals(s) || "file".equals(s) || isNetworkScheme(s);
    }

    static boolean isNetworkStreamUri(String uri) {
        if (uri == null) return false;
        int idx = uri.indexOf("://");
        if (idx <= 0) return false;
        return isNetworkScheme(uri.substring(0, idx));
    }

    static boolean isHttpUri(String uri) {
        if (uri == null) return false;
        int idx = uri.indexOf("://");
        if (idx <= 0) return false;
        return isHttpScheme(uri.substring(0, idx));
    }

    static boolean hasControlChars(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7f) return true;
        }
        return false;
    }

    /** True if URI string is valid to hand to the player. */
    static boolean isValidNetworkUri(String raw, String scheme, String host) {
        if (raw == null || raw.isEmpty() || hasControlChars(raw)) return false;
        if (!isNetworkScheme(scheme)) return false;
        return host != null && !host.trim().isEmpty();
    }

    /** Pure media classifier: TRUE = audio, FALSE = video, null = unsupported. */
    static Boolean classify(String scheme, String mimeType, String lastPathSegment) {
        if (!isAllowedScheme(scheme)) return null;
        if (mimeType != null && !mimeType.isEmpty()) {
            String t = mimeType.toLowerCase(Locale.US).trim();
            int semi = t.indexOf(';');
            if (semi >= 0) t = t.substring(0, semi).trim();
            if ("audio/mpegurl".equals(t) || "audio/x-mpegurl".equals(t)) {
                return Boolean.FALSE; // HLS / M3U playlist -> video player
            }
            if (t.startsWith("audio/")) return Boolean.TRUE;
            if (t.startsWith("video/")
                    || "application/x-matroska".equals(t)
                    || "application/vnd.apple.mpegurl".equals(t)
                    || "application/x-mpegurl".equals(t)
                    || "application/mpegurl".equals(t)
                    || "application/dash+xml".equals(t)
                    || "application/mp4".equals(t)
                    || "application/ogg".equals(t)
                    || "application/vnd.rn-realmedia".equals(t)
                    || "application/vnd.ms-asf".equals(t)) {
                return Boolean.FALSE;
            }
        }
        if (isDirectStreamScheme(scheme)) return Boolean.FALSE;
        String name = lastPathSegment == null ? "" : lastPathSegment.toLowerCase(Locale.US);
        int q = name.indexOf('?');
        if (q >= 0) name = name.substring(0, q);
        int hash = name.indexOf('#');
        if (hash >= 0) name = name.substring(0, hash);
        for (String e : AUDIO_EXT) if (name.endsWith("." + e)) return Boolean.TRUE;
        for (String e : VIDEO_EXT) if (name.endsWith("." + e)) return Boolean.FALSE;
        // TorrServe / LAMPA occasionally send http(s) stream URLs with "*/*"
        // and no file extension (e.g. /stream/play?link=...).
        if (isHttpScheme(scheme) && "*/*".equals(mimeType)) {
            return Boolean.FALSE;
        }
        return null;
    }

    // ---- sanitization helpers (pure, unit-tested) ----

    static String sanitizeTitle(String raw) {
        if (raw == null) return "";
        String clean = SecUtil.sanitizeDisplay(raw);
        StringBuilder sb = new StringBuilder(Math.min(clean.length(), MAX_TITLE_CHARS));
        for (int i = 0; i < clean.length() && sb.length() < MAX_TITLE_CHARS; i++) {
            char c = clean.charAt(i);
            sb.append((c < 0x20 || c == 0x7f) ? ' ' : c);
        }
        return sb.toString().trim();
    }

    /** Sanitize an HTTP header value passed to libVLC (:http-user-agent / :http-referrer). */
    static String sanitizeHeader(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder(Math.min(raw.length(), MAX_HEADER_CHARS));
        for (int i = 0; i < raw.length() && sb.length() < MAX_HEADER_CHARS; i++) {
            char c = raw.charAt(i);
            if (c < 0x20 || c == 0x7f) continue;
            sb.append(c);
        }
        return sb.toString().trim();
    }

    static String sanitizeReferer(String raw) {
        String clean = sanitizeHeader(raw);
        return isHttpUri(clean) ? clean : "";
    }

    /** Parse alternating [key, value, key, value, ...] headers array (MX Player / LAMPA). */
    static String[] extractSafeHeaders(String[] pairs) {
        String ua = "";
        String ref = "";
        if (pairs != null) {
            for (int i = 0; i + 1 < pairs.length; i += 2) {
                String k = pairs[i];
                String v = pairs[i + 1];
                if (k == null || v == null) continue;
                String kl = k.trim().toLowerCase(Locale.US);
                if ("user-agent".equals(kl) && ua.isEmpty()) {
                    ua = sanitizeHeader(v);
                } else if (("referer".equals(kl) || "referrer".equals(kl)) && ref.isEmpty()) {
                    ref = sanitizeReferer(v);
                }
            }
        }
        return new String[]{ua, ref};
    }

    // ---- Android Intent parsing ----

    static Parsed parse(Intent in, Uri data) {
        if (in == null || data == null) return null;
        String uriStr = data.toString();
        String title = firstNonEmpty(
                safeStringExtra(in, "title"),
                safeStringExtra(in, "extra_title"),
                safeStringExtra(in, "name"));
        title = sanitizeTitle(title);

        long posMs = extractPositionMs(in);
        boolean returnResult = safeBoolExtra(in, "return_result", false);

        String ua = "";
        String ref = "";
        try {
            String[] hdrs = in.getStringArrayExtra("headers");
            String[] parsedHdrs = extractSafeHeaders(hdrs);
            ua = parsedHdrs[0];
            ref = parsedHdrs[1];
        } catch (Exception ignored) {}
        if (ua.isEmpty() || ref.isEmpty()) {
            try {
                Bundle b = in.getBundleExtra("headers");
                if (b != null) {
                    for (String k : b.keySet()) {
                        Object val = b.get(k);
                        if (!(val instanceof String)) continue;
                        String kl = k.trim().toLowerCase(Locale.US);
                        if ("user-agent".equals(kl) && ua.isEmpty()) {
                            ua = sanitizeHeader((String) val);
                        } else if (("referer".equals(kl) || "referrer".equals(kl)) && ref.isEmpty()) {
                            ref = sanitizeReferer((String) val);
                        }
                    }
                }
            } catch (Exception ignored) {}
        }
        if (ua.isEmpty()) ua = sanitizeHeader(safeStringExtra(in, "User-Agent"));
        if (ref.isEmpty()) ref = sanitizeReferer(safeStringExtra(in, "Referer"));

        ArrayList<String> subs = extractHttpSubtitles(in);
        ArrayList<String> plUris = new ArrayList<>();
        ArrayList<String> plTitles = new ArrayList<>();
        int plIdx = extractNetworkPlaylist(in, uriStr, plUris, plTitles);

        return new Parsed(uriStr, title, posMs, returnResult, ua, ref,
                subs, plUris, plTitles, plIdx);
    }

    private static long extractPositionMs(Intent in) {
        if (safeBoolExtra(in, "from_start", false)) return 0L;
        try {
            Bundle extras = in.getExtras();
            if (extras == null) return -1L;
            for (String key : new String[]{"position", "extra_position"}) {
                if (!extras.containsKey(key)) continue;
                Object v = extras.get(key);
                if (v instanceof Integer) return Math.max(0L, ((Integer) v).longValue());
                if (v instanceof Long) return Math.max(0L, (Long) v);
            }
        } catch (Exception ignored) {}
        return -1L;
    }

    private static ArrayList<String> extractHttpSubtitles(Intent in) {
        ArrayList<String> out = new ArrayList<>();
        try {
            Parcelable[] arr = in.getParcelableArrayExtra("subs");
            if (arr != null) {
                for (Parcelable p : arr) {
                    if (out.size() >= MAX_SUBTITLES) break;
                    if (p instanceof Uri) {
                        String u = p.toString();
                        if (isHttpUri(u) && !hasControlChars(u)) out.add(u);
                    }
                }
            }
        } catch (Exception ignored) {}
        try {
            String[] arr = in.getStringArrayExtra("subs");
            if (arr != null) {
                for (String u : arr) {
                    if (out.size() >= MAX_SUBTITLES) break;
                    if (isHttpUri(u) && !hasControlChars(u) && !out.contains(u)) out.add(u);
                }
            }
        } catch (Exception ignored) {}
        String single = safeStringExtra(in, "subtitles_location");
        if (out.size() < MAX_SUBTITLES && isHttpUri(single)
                && !hasControlChars(single) && !out.contains(single)) {
            out.add(single);
        }
        return out;
    }

    private static int extractNetworkPlaylist(Intent in, String currentUri,
                                              ArrayList<String> outUris,
                                              ArrayList<String> outTitles) {
        ArrayList<String> rawUris = new ArrayList<>();
        try {
            Parcelable[] arr = in.getParcelableArrayExtra("video_list");
            if (arr != null) {
                for (Parcelable p : arr) {
                    if (rawUris.size() >= MAX_PLAYLIST) break;
                    if (p instanceof Uri) rawUris.add(p.toString());
                }
            }
        } catch (Exception ignored) {}
        if (rawUris.isEmpty()) {
            try {
                ArrayList<Uri> list = in.getParcelableArrayListExtra("video_list");
                if (list != null) {
                    for (Uri u : list) {
                        if (rawUris.size() >= MAX_PLAYLIST) break;
                        if (u != null) rawUris.add(u.toString());
                    }
                }
            } catch (Exception ignored) {}
        }
        if (rawUris.isEmpty()) {
            try {
                String[] arr = in.getStringArrayExtra("video_list");
                if (arr != null) {
                    for (String u : arr) {
                        if (rawUris.size() >= MAX_PLAYLIST) break;
                        if (u != null) rawUris.add(u);
                    }
                }
            } catch (Exception ignored) {}
        }
        if (rawUris.size() < 2) return -1;

        String[] names = null;
        try { names = in.getStringArrayExtra("video_list.name"); }
        catch (Exception ignored) {}

        int match = -1;
        for (int i = 0; i < rawUris.size(); i++) {
            String u = rawUris.get(i);
            if (!isNetworkStreamUri(u) || hasControlChars(u)) continue;
            String n = (names != null && i < names.length) ? sanitizeTitle(names[i]) : "";
            if (u.equals(currentUri) && match < 0) match = outUris.size();
            outUris.add(u);
            outTitles.add(n);
        }
        if (outUris.size() < 2 || match < 0) {
            outUris.clear();
            outTitles.clear();
            return -1;
        }
        return match;
    }

    /** Build MX Player / LAMPA / VLC compatible activity result Intent. */
    static Intent buildResultIntent(String uri, long positionMs, long durationMs,
                                    boolean completed) {
        Intent res = new Intent();
        if (uri != null && !uri.isEmpty()) {
            try { res.setData(Uri.parse(uri)); } catch (Exception ignored) {}
        }
        long pos = Math.max(0L, positionMs);
        long dur = Math.max(0L, durationMs);
        int posInt = (int) Math.min(Integer.MAX_VALUE, pos);
        int durInt = (int) Math.min(Integer.MAX_VALUE, dur);
        // MX Player / LAMPA / TorrServe standard
        res.putExtra("position", posInt);
        res.putExtra("duration", durInt);
        res.putExtra("end_by", completed ? "playback_completion" : "user");
        // VLC Android standard
        res.putExtra("extra_position", pos);
        res.putExtra("extra_duration", dur);
        return res;
    }

    private static String safeStringExtra(Intent in, String key) {
        try {
            String v = in.getStringExtra(key);
            return v == null ? "" : v;
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean safeBoolExtra(Intent in, String key, boolean def) {
        try { return in.getBooleanExtra(key, def); }
        catch (Exception e) { return def; }
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) return v;
        }
        return "";
    }
}
