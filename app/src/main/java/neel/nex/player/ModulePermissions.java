package neel.nex.player;

import android.content.Context;

import java.util.List;

/** What a module may do, in plain words, for both install screens.
 *  A name this app doesn't know is shown as written, never dropped. */
final class ModulePermissions {
    private ModulePermissions() {}

    static String label(Context ctx, String permission) {
        if (ctx == null) return label(permission);
        switch (permission) {
            case "player-events": return ctx.getString(R.string.module_perm_player_events);
            case "player-controls": return ctx.getString(R.string.module_perm_player_controls);
            case "media-info": return ctx.getString(R.string.module_perm_media_info);
            case "app-update": return ctx.getString(R.string.module_perm_app_update);
            case "lan-media": return ctx.getString(R.string.module_perm_lan_media);
            case "lan-server": return ctx.getString(R.string.module_perm_lan_server);
            case "network-state": return ctx.getString(R.string.module_perm_network_state);
            case "smb-login": return ctx.getString(R.string.module_perm_smb_login);
            case "profile-lock": return ctx.getString(R.string.module_perm_profile_lock);
            case "app-backup": return ctx.getString(R.string.module_perm_app_backup);
            case "cast": return ctx.getString(R.string.module_perm_cast);
            case "home-actions": return ctx.getString(R.string.module_perm_home_actions);
            case "item-menu": return ctx.getString(R.string.module_perm_item_menu);
            case "foreground-service": return ctx.getString(R.string.module_perm_foreground_service);
            case "folder-picker": return ctx.getString(R.string.module_perm_folder_picker);
            case "file-picker": return ctx.getString(R.string.module_perm_file_picker);
            case "play-for-me": return ctx.getString(R.string.module_perm_play_for_me);
            case "private-storage": return ctx.getString(R.string.module_perm_private_storage);
            case "biometric": return ctx.getString(R.string.module_perm_biometric);
            case "item-actions": return ctx.getString(R.string.module_perm_item_menu);
            case "listing": return ctx.getString(R.string.module_perm_listing);
            case "theme": return ctx.getString(R.string.module_perm_theme);
            default: return permission;
        }
    }

    static String lines(Context ctx, List<String> permissions) {
        StringBuilder sb = new StringBuilder();
        for (String p : permissions) sb.append("\n• ").append(label(ctx, p));
        return sb.toString();
    }

    static String label(String permission) {
        switch (permission) {
            case "player-events": return "See which videos you play, and when";
            case "player-controls": return "Control the video player";
            case "media-info": return "Read details of your video files";
            case "app-update": return "Offer NexPlayer updates to install";
            case "lan-media": return "Find and browse media servers on your Wi-Fi";
            case "lan-server": return "Share files from this phone on your Wi-Fi";
            case "network-state": return "See your Wi-Fi network details";
            case "smb-login": return "Read your saved server passwords (official modules only)";
            case "profile-lock": return "Lock NexPlayer to a profile, with a PIN (official modules only)";
            case "app-backup": return "Back up and restore your settings, history and saved server logins (official modules only)";
            case "cast": return "Find TVs on your Wi-Fi and play videos on them";
            case "home-actions": return "Add a button on Home";
            case "item-menu": return "Add actions to a file's menu";
            case "foreground-service": return "Keep working in the background, with a notification";
            case "folder-picker": return "Ask you to choose a folder";
            case "file-picker": return "Ask you to choose files";
            case "play-for-me": return "Play its own videos in NexPlayer";
            case "private-storage": return "Keep its own files inside NexPlayer";
            case "biometric": return "Ask for your fingerprint or face";
            case "item-actions": return "Add actions to a file's menu";
            case "listing": return "Change what file lists show";
            case "theme": return "Change how NexPlayer looks";
            default: return permission;
        }
    }

    static String lines(List<String> permissions) {
        StringBuilder sb = new StringBuilder();
        for (String p : permissions) sb.append("\n• ").append(label(p));
        return sb.toString();
    }
}
