package neel.nex.player;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

import neel.nex.player.modules.host.NxPackage;

/** Install-consent text, shared by ModulesActivity and
 *  NxInstallActivity (H6/C1, H5, M13). The official/community
 *  verdict is a fixed host string rendered above every
 *  module-supplied field; module text is sanitised again here
 *  even though NxPackage already caps/strips it, so an old
 *  installed module's fields in an update diff cannot spoof
 *  either. Wording is honest about the trust model: declared
 *  permissions are what the module says, not a sandbox. */
final class ModuleConsent {
    private ModuleConsent() {}

    static String verdict(Context ctx, boolean official) {
        if (ctx == null) return verdict(official);
        return ctx.getString(official
                ? R.string.module_consent_official
                : R.string.module_consent_community);
    }

    static String verdict(boolean official) {
        return official
                ? "Official module — signature verified."
                : "Community module — NOT verified by NexPlayer.";
    }

    static String body(Context ctx, NxPackage.Parsed p, NxPackage.Parsed old,
            boolean official, boolean corruptRepair) {
        if (ctx == null) return body(p, old, official, corruptRepair);
        NxPackage.Manifest m = p.manifest;
        StringBuilder sb = new StringBuilder();
        sb.append(ctx.getString(R.string.module_consent_version,
                clean(m.name, 64), clean(m.version, 32), m.versionCode));
        sb.append('\n').append(ctx.getString(R.string.module_consent_author,
                clean(m.author, 64)));
        sb.append('\n').append(ctx.getString(R.string.module_consent_id, m.id));
        if (corruptRepair && old == null)
            sb.append('\n').append(ctx.getString(R.string.module_consent_corrupt));
        if (old != null) {
            sb.append('\n').append(ctx.getString(R.string.module_consent_replaces,
                    clean(old.manifest.version, 32), old.manifest.versionCode, m.versionCode));
            if (m.versionCode == old.manifest.versionCode)
                sb.append(ctx.getString(R.string.module_consent_same_ver));
            if (m.versionCode < old.manifest.versionCode)
                sb.append('\n').append(ctx.getString(R.string.module_consent_downgrade));
            if (!p.fingerprint.equals(old.fingerprint))
                sb.append('\n').append(ctx.getString(R.string.module_consent_diff_key));
            List<String> addedPerms = minus(m.permissions, old.manifest.permissions);
            List<String> removedPerms = minus(old.manifest.permissions, m.permissions);
            if (!addedPerms.isEmpty())
                sb.append('\n').append(ctx.getString(R.string.module_consent_added_perms, join(addedPerms)));
            if (!removedPerms.isEmpty())
                sb.append('\n').append(ctx.getString(R.string.module_consent_removed_perms, join(removedPerms)));
            List<String> addedFeatures = new ArrayList<>();
            for (NxPackage.Feature f : m.features) {
                boolean known = false;
                for (NxPackage.Feature o : old.manifest.features)
                    if (o.id.equals(f.id)) { known = true; break; }
                if (!known) addedFeatures.add(clean(f.name, 64));
            }
            if (!addedFeatures.isEmpty())
                sb.append('\n').append(ctx.getString(R.string.module_consent_added_features, join(addedFeatures)));
        }
        sb.append("\n\n").append(ctx.getString(R.string.module_consent_no_sandbox));
        sb.append('\n').append(ctx.getString(R.string.module_consent_declared,
                m.permissions.isEmpty() ? ctx.getString(R.string.module_consent_none_declared)
                        : ModulePermissions.lines(ctx, m.permissions)));
        List<String> sensitive = new ArrayList<>();
        for (String perm : m.permissions)
            if (NxPackage.SENSITIVE_PERMISSIONS.contains(perm))
                sensitive.add(perm);
        if (!sensitive.isEmpty())
            sb.append('\n').append(ctx.getString(official
                    ? R.string.module_consent_sensitive_official
                    : R.string.module_consent_sensitive_community, join(sensitive)));
        sb.append('\n').append(ctx.getString(R.string.module_consent_fingerprint, p.fingerprint));
        if (!p.v2)
            sb.append('\n').append(ctx.getString(R.string.module_consent_legacy_v1));
        String desc = NxPackage.sanitizeForDisplay(m.description, 512);
        if (!desc.isEmpty()) sb.append("\n\n").append(desc);
        return sb.toString();
    }

    static String body(NxPackage.Parsed p, NxPackage.Parsed old,
            boolean official) {
        return body(p, old, official, false);
    }

    static String body(NxPackage.Parsed p, NxPackage.Parsed old,
            boolean official, boolean corruptRepair) {
        NxPackage.Manifest m = p.manifest;
        StringBuilder sb = new StringBuilder();
        sb.append(clean(m.name, 64)).append(" v").append(clean(m.version, 32))
                .append(" (code ").append(m.versionCode).append(")");
        sb.append("\nAuthor: ").append(clean(m.author, 64));
        sb.append("\nModule id: ").append(m.id);
        if (corruptRepair && old == null)
            sb.append("\nThe installed copy is unreadable (corrupt). "
                    + "Installing this file repairs it; the module's "
                    + "saved data is kept.");
        if (old != null) {
            sb.append("\nReplaces installed v")
                    .append(clean(old.manifest.version, 32))
                    .append(" (code ").append(old.manifest.versionCode)
                    .append(") → code ").append(m.versionCode);
            if (m.versionCode == old.manifest.versionCode)
                sb.append(" — same version, reinstall");
            if (m.versionCode < old.manifest.versionCode)
                sb.append("\nThis is OLDER than installed — "
                        + "install will be REFUSED (downgrade). "
                        + "Delete the module first to go back.");
            if (!p.fingerprint.equals(old.fingerprint))
                sb.append("\nSigned by a DIFFERENT author key "
                        + "than installed — install will be "
                        + "REFUSED.");
            List<String> addedPerms = minus(m.permissions, old.manifest.permissions);
            List<String> removedPerms = minus(old.manifest.permissions, m.permissions);
            if (!addedPerms.isEmpty())
                sb.append("\nNew declared use: ").append(join(addedPerms));
            if (!removedPerms.isEmpty())
                sb.append("\nNo longer declared: ").append(join(removedPerms));
            List<String> addedFeatures = new ArrayList<>();
            for (NxPackage.Feature f : m.features) {
                boolean known = false;
                for (NxPackage.Feature o : old.manifest.features)
                    if (o.id.equals(f.id)) { known = true; break; }
                if (!known) addedFeatures.add(clean(f.name, 64));
            }
            if (!addedFeatures.isEmpty())
                sb.append("\nNew features (start OFF, switch on in the "
                        + "module page): ").append(join(addedFeatures));
        }
        sb.append("\n\nIt runs code inside NexPlayer with the same access "
                + "as NexPlayer itself (your files, network and saved "
                + "logins). There is no sandbox.");
        sb.append("\nDeclared use (what it says it uses — not enforced): ")
                .append(m.permissions.isEmpty() ? "none declared"
                        : ModulePermissions.lines(m.permissions));
        List<String> sensitive = new ArrayList<>();
        for (String perm : m.permissions)
            if (NxPackage.SENSITIVE_PERMISSIONS.contains(perm))
                sensitive.add(perm);
        if (!sensitive.isEmpty())
            sb.append(official
                    ? "\nSensitive host access (official only): " + join(sensitive)
                    : "\nSensitive host access declared (" + join(sensitive)
                            + ") — NexPlayer will NOT grant this to a "
                            + "community module.");
        sb.append("\nAuthor key fingerprint:\n").append(p.fingerprint);
        if (!p.v2)
            sb.append("\nSigned with legacy signature v1.");
        String desc = NxPackage.sanitizeForDisplay(m.description, 512);
        if (!desc.isEmpty()) sb.append("\n\n").append(desc);
        return sb.toString();
    }

    private static String clean(String v, int max) {
        return NxPackage.sanitizeForDisplay(v, max);
    }

    private static List<String> minus(List<String> a, List<String> b) {
        List<String> out = new ArrayList<>();
        for (String v : a) if (!b.contains(v)) out.add(v);
        return out;
    }

    private static String join(List<String> values) {
        return String.join(", ", values);
    }
}
