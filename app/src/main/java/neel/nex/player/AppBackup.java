package neel.nex.player;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import neel.nex.player.modules.host.ModuleHost;

/** 7.6: what goes into a backup and how it comes back. A restore adds
 *  and updates; it never deletes. The file is not trusted: only listed
 *  settings and known fields are read from it, each checked. Vault files,
 *  the profile PIN, custom libVLC options, module themes and the app icon
 *  are never in a backup. */
final class AppBackup {
    static final String PERMISSION = "app-backup";
    private static final int MAX_KEY = 4096, MAX_VALUE = 1000;
    private static final String DEFAULTS = "defaults";

    /** Settings a backup holds. A Boolean/Integer here gives the type;
     *  a String is the pattern its value must match. */
    static final Map<String, Object> SETTINGS = new LinkedHashMap<>();
    static {
        String word = "[A-Za-z0-9_-]{1,32}";
        SETTINGS.put(Prefs.KEY_THEME, "white|dark|dimm|system");
        SETTINGS.put(Prefs.KEY_APP_LANGUAGE, "system|en|ru");
        SETTINGS.put(Prefs.KEY_HW, "full|decoding|auto|disabled");
        SETTINGS.put(Prefs.KEY_AUDIO, "audiotrack|opensles");
        SETTINGS.put(Prefs.KEY_NET_CACHING, "[0-9]{1,5}");
        SETTINGS.put(Prefs.KEY_AUDIO_LANG, word);
        SETTINGS.put(Prefs.KEY_SUB_LANG, word);
        SETTINGS.put(Prefs.KEY_ORIENTATION, "landscape|automatic|portrait");
        SETTINGS.put(Prefs.KEY_SUB_SIZE, "small|medium|large");
        SETTINGS.put(Prefs.KEY_SMB_SIGNING, "off|on|smart");
        SETTINGS.put(Prefs.KEY_SEEK_STEP, 0);
        SETTINGS.put("folder_sort", 0);
        for (String k : new String[]{Prefs.KEY_PREFER_SMB1, Prefs.KEY_HISTORY_ENABLED,
                Prefs.KEY_HOME_RECENT, Prefs.KEY_VIDEOS_TAB, Prefs.KEY_MODULES_TAB,
                Prefs.KEY_REMOTE_TAB, Prefs.KEY_REMOTE_NOTIF, Prefs.KEY_SHOW_NOMEDIA,
                Prefs.KEY_HIDDEN_PRIVATE, Prefs.KEY_SUB_BOLD}) SETTINGS.put(k, true);
    }

    private AppBackup() {}

    /** The checked value, or null when it can't be used. */
    static Object setting(String key, Object v) {
        Object rule = SETTINGS.get(key);
        if (rule instanceof Boolean) return v instanceof Boolean ? v : null;
        if (rule instanceof Integer) return v instanceof Integer && (Integer) v >= 0
                && (Integer) v <= 120 ? v : null;
        return rule != null && v instanceof String && ((String) v).matches((String) rule) ? v : null;
    }

    /** The settings to save. One never changed isn't stored by Android,
     *  so it goes on the "defaults" list, or restoring would leave this
     *  phone's changed value in place. */
    static JSONObject settingsOut(Map<String, ?> all) throws JSONException {
        JSONObject o = new JSONObject();
        JSONArray defaults = new JSONArray();
        for (String k : SETTINGS.keySet()) {
            Object v = setting(k, all.get(k));
            if (v != null) o.put(k, v);
            else if (!all.containsKey(k)) defaults.put(k);
        }
        return o.put(DEFAULTS, defaults);
    }

    /** What restoring changes: the new value, or null for "back to the
     *  default". A setting the backup doesn't mention isn't in here. */
    static Map<String, Object> settingsIn(JSONObject in) {
        Set<String> defaults = new HashSet<>();
        JSONArray a = in.optJSONArray(DEFAULTS);
        for (int i = 0; a != null && i < a.length(); i++) defaults.add(a.optString(i));
        Map<String, Object> out = new LinkedHashMap<>();
        for (String k : SETTINGS.keySet()) {
            Object v = setting(k, in.opt(k));
            if (v != null || !in.has(k) && defaults.contains(k)) out.put(k, v);
        }
        return out;
    }

    // ---- making one ----
    static byte[] create(Context c, Set<String> parts, String moduleData, char[] password)
            throws BackupFile.Problem {
        if (ProfileLock.on()) throw new BackupFile.Problem("End the running profile first.");
        boolean logins = parts.contains(ModuleHost.BACKUP_LOGINS);
        if (logins && (password == null || password.length < BackupFile.MIN_PASSWORD))
            throw new BackupFile.Problem("Saved logins need a password of at least "
                    + BackupFile.MIN_PASSWORD + " characters.");
        try {
            Prefs prefs = new Prefs(c);
            JSONObject p = new JSONObject();
            if (parts.contains(ModuleHost.BACKUP_SETTINGS)) {
                p.put(ModuleHost.BACKUP_SETTINGS, settingsOut(prefs.sp.getAll()));
            }
            if (parts.contains(ModuleHost.BACKUP_FAVORITES))
                p.put(ModuleHost.BACKUP_FAVORITES, new JSONArray(prefs.favorites()));
            if (parts.contains(ModuleHost.BACKUP_HISTORY)) {
                p.put(ModuleHost.BACKUP_HISTORY, new JSONObject()
                        .put("videos", new HistoryStore(c).loadCopy())
                        .put("tracks", new TrackPrefs(c).loadCopy())
                        .put("folder_audio", new FolderAudioPrefs(c).loadCopy())
                        .put("folder_subs", new FolderSubtitlePrefs(c).loadCopy()));
            }
            if (parts.contains(ModuleHost.BACKUP_SERVERS)) {
                p.put(ModuleHost.BACKUP_SERVERS, new JSONObject()
                        .put("known", new JSONArray(prefs.cachedServers()))
                        .put("shares", new JSONArray(shares(prefs)))
                        .put("preferred", prefs.preferredServer()));
            }
            if (logins) {
                JSONArray a = new JSONArray();
                for (Prefs.SavedServer s : prefs.savedServers()) {
                    if (s.host.isEmpty() || s.user.isEmpty() || s.pass.isEmpty()) continue;
                    a.put(new JSONObject().put("host", s.host).put("share", s.share)
                            .put("user", s.user).put("pass", s.pass));
                }
                p.put(ModuleHost.BACKUP_LOGINS, a);
            }
            if (parts.contains(ModuleHost.BACKUP_PROFILES))
                p.put(ModuleHost.BACKUP_PROFILES,
                        new JSONArray(ProfileRules.listToJson(ProfileLock.list(c))));
            JSONObject all = new JSONObject().put("created", System.currentTimeMillis())
                    .put("app", BuildConfig.VERSION_NAME).put("parts", p);
            if (moduleData != null) all.put("modules", moduleData);
            return BackupFile.write(all.toString(), password);
        } catch (JSONException e) {
            throw new BackupFile.Problem("The backup couldn't be made.");
        }
    }

    private static Set<String> shares(Prefs prefs) {
        return new HashSet<>(Prefs.safeStringSet(prefs.sp, Prefs.KEY_SAVED_SHARES, new HashSet<>()));
    }

    // ---- reading one ----
    static ModuleHost.BackupInfo open(byte[] data, char[] password) {
        boolean locked = BackupFile.locked(data);
        try {
            JSONObject o = parse(data, password);
            JSONObject p = o.optJSONObject("parts");
            Set<String> parts = new LinkedHashSet<>();
            for (Iterator<String> it = p.keys(); it.hasNext(); ) parts.add(it.next());
            return new ModuleHost.BackupInfo(o.optLong("created", 0), o.optString("app", ""),
                    locked, parts, o.has("modules") ? o.optString("modules") : null, null);
        } catch (BackupFile.Problem e) {
            return new ModuleHost.BackupInfo(0, "", locked, null, null, e.getMessage());
        }
    }

    private static JSONObject parse(byte[] data, char[] password) throws BackupFile.Problem {
        try {
            JSONObject o = new JSONObject(BackupFile.read(data, password));
            if (o.optJSONObject("parts") == null) throw new BackupFile.Problem("That backup is damaged.");
            return o;
        } catch (JSONException e) {
            throw new BackupFile.Problem("That backup is damaged.");
        }
    }

    static void restore(Context c, byte[] data, char[] password, Set<String> want)
            throws BackupFile.Problem {
        if (ProfileLock.on()) throw new BackupFile.Problem("End the running profile first.");
        JSONObject parts = parse(data, password).optJSONObject("parts");
        Prefs prefs = new Prefs(c);
        long now = System.currentTimeMillis();
        try {
            JSONObject settings = part(parts, want, ModuleHost.BACKUP_SETTINGS);
            if (settings != null) {
                SharedPreferences.Editor e = prefs.sp.edit();
                for (Map.Entry<String, Object> s : settingsIn(settings).entrySet()) {
                    String k = s.getKey();
                    Object v = s.getValue();
                    // A theme from a module stays: leaving it needs more
                    // than this one value (ThemeEngine).
                    if (k.equals(Prefs.KEY_THEME)
                            && Themes.MODULE.equals(prefs.theme())) continue;
                    if (v == null) e.remove(k);
                    else if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
                    else if (v instanceof Integer) e.putInt(k, (Integer) v);
                    else e.putString(k, (String) v);
                }
                e.commit();
            }
            if (want.contains(ModuleHost.BACKUP_FAVORITES))
                prefs.setFavorites(mergeList(prefs.favorites(),
                        parts.optJSONArray(ModuleHost.BACKUP_FAVORITES)));
            JSONObject history = part(parts, want, ModuleHost.BACKUP_HISTORY);
            if (history != null) {
                HistoryStore h = new HistoryStore(c);
                h.replaceAll(mergeNewest(h.loadCopy(), history.optJSONObject("videos"), now, true));
                h.flush();
                TrackPrefs t = new TrackPrefs(c);
                t.replaceAll(mergeNewest(t.loadCopy(), history.optJSONObject("tracks"), now, false));
                FolderAudioPrefs a = new FolderAudioPrefs(c);
                a.replaceAll(mergeMissing(a.loadCopy(), history.optJSONObject("folder_audio")));
                FolderSubtitlePrefs s = new FolderSubtitlePrefs(c);
                s.replaceAll(mergeMissing(s.loadCopy(), history.optJSONObject("folder_subs")));
            }
            JSONObject servers = part(parts, want, ModuleHost.BACKUP_SERVERS);
            if (servers != null) {
                prefs.setCachedServers(new HashSet<>(mergeList(
                        new ArrayList<>(prefs.cachedServers()), servers.optJSONArray("known"))));
                // Or an old scan date would hide the restored servers.
                prefs.setCachedServersAt(0);
                // One share per server: a server that has one keeps it.
                for (String e : mergeList(new ArrayList<>(), servers.optJSONArray("shares"))) {
                    String[] f = e.split("\\|", -1);
                    if (f.length == 2 && !hasShare(prefs, f[0])) prefs.setShareName(f[0], f[1]);
                }
                String first = servers.optString("preferred", "");
                if (prefs.preferredServer().isEmpty() && first.length() < 256)
                    prefs.setPreferredServer(first);
            }
            if (want.contains(ModuleHost.BACKUP_LOGINS))
                prefs.importLogins(logins(parts.optJSONArray(ModuleHost.BACKUP_LOGINS)));
            if (want.contains(ModuleHost.BACKUP_PROFILES)) {
                JSONArray a = parts.optJSONArray(ModuleHost.BACKUP_PROFILES);
                for (ProfileRules r : ProfileRules.listFromJson(a == null ? "[]" : a.toString()))
                    if (ProfileLock.byId(c, r.id) == null) ProfileLock.save(c, r);
            }
        } catch (JSONException e) {
            throw new BackupFile.Problem("Part of the backup couldn't be restored.");
        }
    }

    private static boolean hasShare(Prefs prefs, String host) {
        for (String e : shares(prefs)) if (e.startsWith(host + "|")) return true;
        return false;
    }

    private static JSONObject part(JSONObject parts, Set<String> want, String name) {
        return want.contains(name) ? parts.optJSONObject(name) : null;
    }

    // ---- merging (pure) ----
    /** What is there first, then the backup's entries it doesn't have. */
    static List<String> mergeList(List<String> have, JSONArray in) {
        Set<String> out = new LinkedHashSet<>(have);
        for (int i = 0; in != null && i < in.length(); i++) {
            String s = in.optString(i, "");
            if (!s.isEmpty() && s.length() <= MAX_KEY) out.add(s);
        }
        return new ArrayList<>(out);
    }

    /** Per file the newer entry wins. Only known fields are copied, and
     *  a time in the future counts as now, or it would win for ever. */
    static JSONObject mergeNewest(JSONObject have, JSONObject in, long now, boolean videos)
            throws JSONException {
        if (in == null) return have;
        for (Iterator<String> it = in.keys(); it.hasNext(); ) {
            String k = it.next();
            JSONObject e = in.optJSONObject(k), old = have.optJSONObject(k);
            if (e == null || k.isEmpty() || k.length() > MAX_KEY) continue;
            long at = Math.max(0, Math.min(now, e.optLong("updated", 0)));
            if (old != null && old.optLong("updated", 0) >= at) continue;
            JSONObject o = new JSONObject().put("updated", at);
            if (videos) {
                o.put("pos", Math.max(0, e.optLong("pos", 0)))
                        .put("dur", Math.max(0, e.optLong("dur", 0)))
                        .put("watched", e.optBoolean("watched", false));
            } else {
                for (String f : new String[]{"audio", "sub"}) {
                    Object v = e.opt(f);
                    if (v instanceof String && ((String) v).length() <= MAX_VALUE) o.put(f, v);
                }
            }
            have.put(k, o);
        }
        return have;
    }

    static JSONObject mergeMissing(JSONObject have, JSONObject in) throws JSONException {
        if (in == null) return have;
        for (Iterator<String> it = in.keys(); it.hasNext(); ) {
            String k = it.next();
            Object v = in.opt(k);
            if (!have.has(k) && k.length() <= MAX_KEY && v instanceof String
                    && ((String) v).length() <= MAX_VALUE) have.put(k, v);
        }
        return have;
    }

    static List<Prefs.SavedServer> logins(JSONArray a) {
        List<Prefs.SavedServer> out = new ArrayList<>();
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Prefs.SavedServer s = new Prefs.SavedServer(o.optString("host"), o.optString("share"),
                    o.optString("user"), o.optString("pass"));
            if (!s.host.isEmpty() && s.host.length() < 256 && !s.user.isEmpty() && !s.pass.isEmpty())
                out.add(s);
        }
        return out;
    }
}
