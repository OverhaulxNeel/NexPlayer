package neel.nex.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Guard tests for the audit fixes H1/H2/M1/M4 + redaction,
 *  bidi, hidden-path and JSON-cap lows. Source-grep style where
 *  the behaviour needs a device (manifest, update dialog). */
public class SecurityGuardTest {

    private static String read(String path) throws Exception {
        // Unit tests run with the module dir as working directory;
        // fall back to repo-root-relative.
        File f = new File(path);
        if (!f.isFile()) f = new File("app/" + path);
        return new String(Files.readAllBytes(f.toPath()),
                StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    /** M18/C5: main FileProvider narrow; broad share paths only on
     *  the share provider; share skips symlinks, grants via
     *  ClipData, previous grants revoked. */
    @Test public void fileProviderSplitAndShareGrants() throws Exception {
        String main = read("src/main/res/xml/file_paths.xml");
        assertFalse(main.contains("<external-path"));
        assertFalse(main.contains("<root-path"));
        assertTrue(main.contains("apk-install"));
        assertTrue(main.contains("updates"));
        String share = read("src/main/res/xml/share_paths.xml");
        assertTrue(share.contains("<external-path"));
        assertTrue(share.contains("<root-path"));
        String manifest = read("src/main/AndroidManifest.xml");
        assertTrue(manifest.contains("${applicationId}.fileprovider.share"));
        assertTrue(manifest.contains("@xml/share_paths"));
        String menu = read("src/main/java/neel/nex/player/ItemMenu.java");
        assertTrue(menu.contains("SHARE_PROVIDER_AUTHORITY"));
        assertTrue(menu.contains("isSymbolicLink"));
        assertTrue(menu.contains("setClipData"));
        assertTrue(menu.contains("revokeUriPermission"));
        String about = read("src/main/java/neel/nex/player/AboutActivity.java");
        assertTrue(about.contains("setClipData"));
        assertTrue(about.contains("revokeUriPermission"));
    }

    /** M19/B-09: APK cap/space/signer-note pure helpers + the
     *  cancel/identity wiring in source. */
    @Test public void apkCapSpaceAndSignerNote() throws Exception {
        assertTrue(ApkInstaller.apkSizeAllowed(0));
        assertTrue(ApkInstaller.apkSizeAllowed(ApkInstaller.MAX_APK_BYTES));
        assertFalse(ApkInstaller.apkSizeAllowed(ApkInstaller.MAX_APK_BYTES + 1));
        assertTrue(ApkInstaller.spaceOk(0, 100_000_000L, true)); // unknown: cap bounds
        assertFalse(ApkInstaller.spaceOk(50_000_000L, 100_000_000L, false));
        assertFalse(ApkInstaller.spaceOk(150_000_000L, 100_000_000L, true));
        assertTrue(ApkInstaller.spaceOk(300_000_000L, 100_000_000L, true));
        assertTrue(ApkInstaller.signerNote(true, true, true).contains("same key"));
        assertTrue(ApkInstaller.signerNote(true, true, false).contains("DIFFERENT"));
        assertTrue(ApkInstaller.signerNote(false, false, false).contains("New app"));
        String src = read("src/main/java/neel/nex/player/ApkInstaller.java");
        assertTrue(src.contains("setCancelable(true)"));
        assertTrue(src.contains("download cancelled"));
        assertTrue(src.contains("got > MAX_APK_BYTES"));
        assertTrue(src.contains("identityText(activity, info, staging)"));
        assertTrue(src.contains("R.string.apk_install_this_title"));
        assertTrue(read("src/main/res/values/strings_extra.xml")
                .contains(">Install this APK?<"));
        // Public copy only after the identity confirm.
        assertTrue(src.indexOf("R.string.apk_install_this_title")
                < src.indexOf("publishToDownloads(activity, fStaging)"));
    }

    /** Host version monotonicity: same-signer downgrade/equal
     *  refused in verifyUpdateApk, strictly newer passes. */
    @Test public void updateVersionMonotonicity() throws Exception {
        assertEquals(null, SecUtil.versionRefusal(128, 127));
        assertTrue(SecUtil.versionRefusal(127, 127).contains("not newer"));
        assertTrue(SecUtil.versionRefusal(126, 127).contains("not newer"));
        String sec = read("src/main/java/neel/nex/player/SecUtil.java");
        String body = sec.substring(sec.indexOf("static String verifyUpdateApk"));
        body = body.substring(0, body.indexOf("\n    /** Monotonicity"));
        assertTrue(body.contains("versionRefusal("));
        assertTrue(body.contains("certHashes(archive)"));
    }

    @Test public void h1NoArgClientDoesNotForceSmb1() throws Exception {
        String src = read("src/main/java/neel/nex/player/SmbClient.java");
        assertTrue(src.contains("public SmbClient() {"));
        assertFalse(src.contains("public SmbClient() {\n        this(true);"));
        // Playback only adds --smb-force-v1 behind the flag.
        String player = read("src/main/java/neel/nex/player/PlayerEngineChunk.java");
        assertTrue(player.contains("if (forceV1) options.add(\"--smb-force-v1\")"));
    }

    @Test public void h2PlayersNotExportedTrampolineIs() throws Exception {
        String m = read("src/main/AndroidManifest.xml");
        assertTrue(m.contains(".OpenWithActivity"));
        int player = m.indexOf(".PlayerActivity\"");
        assertTrue(m.substring(player, player + 200)
                .contains("android:exported=\"false\""));
        int audio = m.indexOf(".AudioPlayerActivity\"");
        assertTrue(m.substring(audio, audio + 200)
                .contains("android:exported=\"false\""));
        String tramp = read("src/main/java/neel/nex/player/OpenWithActivity.java");
        assertFalse(tramp.contains("putExtra"));
        assertTrue(tramp.contains("\"content\".equals(scheme)"));
    }

    /** Review fix: TVs without the "Install unknown apps" screen get
     *  a reason that says what to do, not a generic failure. */
    @Test public void installAppUpdateExplainsMissingSettingsScreen() throws Exception {
        String bridge = read("src/main/java/neel/nex/player/HostBridge.java");
        String body = bridge.substring(bridge.indexOf("public String installAppUpdate("));
        body = body.substring(0, body.indexOf("\n    @Override"));
        assertTrue(body.contains("ActivityNotFoundException"));
        assertTrue(body.contains("Install unknown apps"));
    }

    @Test public void installAppUpdateVerifiesSigner() throws Exception {
        String bridge = read("src/main/java/neel/nex/player/HostBridge.java");
        int at = bridge.indexOf("public String installAppUpdate(");
        assertTrue(at >= 0);
        String body = bridge.substring(at);
        int gate = body.indexOf("UpdateInstallGate.check");
        int verify = body.indexOf("SecUtil.verifyUpdateApk");
        int view = body.indexOf("ACTION_VIEW");
        assertTrue(gate >= 0 && verify > gate && view > verify);
    }

    @Test public void m1UpdateVerifiesPackageAndSignature() throws Exception {
        // 5.1: the update dialog is the Updates module now; the host's
        // installAppUpdate is the only install path for it (see
        // installAppUpdateVerifiesSigner).
        String sec = read("src/main/java/neel/nex/player/SecUtil.java");
        assertTrue(sec.contains("getPackageArchiveInfo"));
        assertTrue(sec.contains("ctx.getPackageName().equals(archive.packageName)"));
        assertTrue(sec.contains("certHashes"));
    }

    @Test public void m4EncodedTraversalCannotEscape() {
        assertFalse(FolderTree.isSafeName("%2e%2e"));
        assertFalse(FolderTree.isSafeName("a%2fb"));
        assertFalse(FolderTree.isSafeRel("Show/%2e%2e/x"));
        assertEquals("%2E%2E", FileOps.encodeSegment(".."));
        assertEquals("a%2520b", FileOps.encodeSegment("a%20b"));
        assertTrue(FileOps.isStrictlyInside(
                "smb://h/share/Movies/x.mkv", "smb://h/share"));
        assertFalse(FileOps.isStrictlyInside(
                "smb://h/share2/x.mkv", "smb://h/share"));
        assertFalse(FileOps.isStrictlyInside(
                "smb://h/share/../secret", "smb://h/share"));
        assertFalse(FileOps.isStrictlyInside(
                "smb://h/share/%2e%2e/secret", "smb://h/share"));
        String joined = FileCopier.joinName("smb://h/share/", "%2e%2e");
        assertFalse(FileOps.isStrictlyInside(joined, "smb://h/share")
                && joined.contains("/../"));
    }

    @Test public void redactionStripsCredentials() {
        String out = SecUtil.redact(
                "smb://fakeuser:fakesecret@nas/share --smb-pwd=fakehunter password: x");
        assertFalse(out.contains("fakeuser"));
        assertFalse(out.contains("fakesecret"));
        assertFalse(out.contains("fakehunter"));
        assertTrue(out.contains("smb://[redacted]@nas/share"));
    }

    @Test public void redactionStripsBareEncodedUserinfo() {
        // libVLC demux shape: no scheme, percent-encoded password
        // characters inside location='...'. Fake values only.
        String out = SecUtil.redact(
                "libvlc debug: creating demux: access='smb' demux='any' "
                        + "location='fakeuser:fake%3Apass%25word@192.0.2.10/share/Show.S01E01.mkv' "
                        + "file='(null)'");
        assertFalse(out.contains("fakeuser"));
        assertFalse(out.contains("fake%3Apass"));
        assertFalse(out.contains("pass%25word"));
        assertTrue(out.contains("location='[redacted]@192.0.2.10/share/Show.S01E01.mkv'"));
    }

    @Test public void redactionStripsEveryUserinfoForm() {
        String out = SecUtil.redact(
                "a fakeuser%3Afakepass%40nas.example/share "
                        + "b fakeuser@nas.example/share "
                        + "c --smb-user=fakeuser --smb-pwd='fake pass' "
                        + "d Authorization: Basic Zm9vOmJhcg== "
                        + "e smb://fakeuser:fake%40pass@nas.example:445/share");
        assertFalse(out.contains("fakeuser"));
        assertFalse(out.contains("fakepass"));
        assertFalse(out.contains("fake pass"));
        assertFalse(out.contains("Zm9vOmJhcg"));
        assertFalse(out.contains("fake%40pass"));
        assertTrue(out.contains("[redacted]@nas.example/share"));
        assertTrue(out.contains("[redacted]@nas.example:445/share"));
    }

    @Test public void redactionSpaceJsonMediaOptionAndLiteralAt() {
        // Password with spaces: consumed to end of line.
        String a = SecUtil.redact("login password: fake pass phrase here");
        assertFalse(a.contains("fake"));
        assertFalse(a.contains("phrase"));
        // Per-media option form libVLC prints.
        String b = SecUtil.redact("opts :smb-user=fakeuser :smb-pwd=fakepass end");
        assertFalse(b.contains("fakeuser"));
        assertFalse(b.contains("fakepass"));
        // JSON pairs, quoted key and spaced value.
        String c = SecUtil.redact(
                "{\"host\":\"nas\",\"password\":\"fake pass\",\"smb-user\": \"fakeuser\"}");
        assertFalse(c.contains("fake pass"));
        assertFalse(c.contains("fakeuser"));
        assertTrue(c.contains("\"host\":\"nas\""));
        // Literal '@' inside the password: no fragment leaks.
        String d = SecUtil.redact("smb://fakeuser:fake@pass@nas/share/f.mkv");
        assertFalse(d.contains("fakeuser"));
        assertFalse(d.contains("fake@pass"));
        assertTrue(d.contains("smb://[redacted]@nas/share/f.mkv"));
        String e = SecUtil.redact("location='fakeuser:fake@pass@nas/share/f.mkv'");
        assertFalse(e.contains("fake@pass"));
    }

    @Test public void fileOpsReservedAndByteLength() {
        assertTrue(FileOps.isReservedName("CON"));
        assertTrue(FileOps.isReservedName("con.txt"));
        assertTrue(FileOps.isReservedName("COM1.mkv"));
        assertTrue(FileOps.isReservedName("lpt9"));
        assertFalse(FileOps.isReservedName("COM10.mkv"));
        assertFalse(FileOps.isReservedName("Console.mkv"));
        assertTrue(FileOps.validateName("CON.mkv", true) != null);
        // Locally a reserved name is legal and stays allowed.
        assertEquals(null, FileOps.validateName("CON.mkv", false));
        // 100 three-byte chars = 300 bytes > 255 component limit,
        // though length() is only 100.
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 100; i++) sb.append('\u09ac');
        assertTrue(FileOps.validateName(sb.toString(), false) != null);
        assertEquals(null, FileOps.validateName("Movie (2024).mkv", true));
    }

    @Test public void bidiRejectedAndSanitized() {
        assertTrue(SecUtil.hasBidiControls("movie\u202Emkv.exe"));
        assertEquals("moviemkv.exe",
                SecUtil.sanitizeDisplay("movie\u202Emkv.exe"));
        assertTrue(FileOps.validateName("a\u2066b", true) != null);
    }

    @Test public void hiddenEncodedDotSegmentsDetected() {
        assertTrue(HiddenPaths.isHidden("smb://h/share/%2ehidden/x.mkv"));
        assertTrue(HiddenPaths.isHidden("smb://h/share/a%2f.hidden/x.mkv"));
        assertTrue(HiddenPaths.isHidden("/storage/.hidden/x.mkv"));
        assertFalse(HiddenPaths.isHidden("smb://h/share/Movies/x.mkv"));
    }

    @Test public void verboseLogNeedsFileLoggingSwitch() throws Exception {
        // --logfile alone never creates vlc.log; --file-logging is
        // the switch, and --verbose=-1 makes the higher-ranked
        // Android logcat logger refuse so the file logger is
        // selected (--log-verbose=3 sets its verbosity). Both
        // engines must pass the whole set, never --verbose=2.
        for (String path : new String[]{
                "src/main/java/neel/nex/player/PlayerEngineChunk.java",
                "src/main/java/neel/nex/player/AudioEngineChunk.java"}) {
            String src = read(path);
            assertTrue(src.contains("options.add(\"--verbose=-1\")"));
            assertTrue(src.contains("options.add(\"--file-logging\")"));
            assertTrue(src.contains("options.add(\"--logmode=text\")"));
            assertTrue(src.contains("options.add(\"--log-verbose=3\")"));
            assertTrue(src.contains("\"--logfile=\""));
            assertFalse(src.contains("--verbose=2"));
        }
    }

    @Test public void advancedDialogRippleNotSquareClipped() throws Exception {
        // Rows extend into the dialog padding; without
        // clipToPadding=false the parent square-clips the rounded
        // ripple at the content edge.
        String layout = read("src/main/res/layout/dialog_advanced.xml");
        assertTrue(layout.contains("android:clipToPadding=\"false\""));
        assertTrue(layout.contains("android:clipChildren=\"false\""));
        assertTrue(layout.contains("@drawable/ripple_r12"));
        assertFalse(layout.contains("selectableItemBackground"));
    }

    @Test public void signingModeDefaultIsSmart() throws Exception {
        // Default mode is Smart Signing everywhere it is decided:
        // the pure logic, the Prefs default, the no-arg client.
        assertEquals(SmbSigning.SMART, SmbSigning.DEFAULT);
        assertEquals(SmbSigning.SMART, SmbSigning.normalize(null));
        assertEquals(SmbSigning.SMART, SmbSigning.normalize("bogus"));
        String prefs = read("src/main/java/neel/nex/player/PrefsSettingsChunk.java");
        assertTrue(prefs.contains("KEY_SMB_SIGNING, SmbSigning.DEFAULT"));
        String client = read("src/main/java/neel/nex/player/SmbClient.java");
        assertTrue(client.contains("this(false, SmbSigning.DEFAULT, null)"));
        // No hardcoded signing literal anywhere in the JCIFS setup:
        // the mode decides, via SmbSigning.
        assertFalse(client.contains(
                "\"jcifs.smb.client.signingPreferred\", \"true\""));
        assertFalse(client.contains(
                "\"jcifs.smb.client.signingPreferred\", \"false\""));
        assertTrue(client.contains("SmbSigning.jcifsSigned(this.signingMode)"));
        String uri = read("src/main/java/neel/nex/player/SmbUriChunk.java");
        assertTrue(uri.contains("newWorkerContext(refreshSigningMode())"));
        assertTrue(uri.contains("SmbSigning.copySigned(SmbSigning.normalize(mode))"));
        // Live effect: an existing client rebuilds its base
        // context when the browse decision changes, and the
        // sequential JCIFS copy uses a copy-signing context.
        assertTrue(client.contains("refreshBaseContext()"));
        String scan = read("src/main/java/neel/nex/player/SmbScanChunk.java");
        assertTrue(scan.contains("return refreshBaseContext();"));
        String transfer = read(
                "src/main/java/neel/nex/player/FileCopierTransferChunk.java");
        assertTrue(transfer.contains("smb.newWorkerContext(signingMode)"));
        assertTrue(transfer.contains("openFileInContext(src.uri"));
        assertFalse(transfer.contains(
                "SmbSigning.jcifsSigned(smb.signingMode())"));
        // Persisted before the UI shows it selected.
        assertTrue(prefs.contains("SmbSigning.normalize(v)).commit()"));
    }

    @Test public void signingModeMatrix() {
        // Off: unsigned everywhere. On: signed everywhere incl.
        // copy. Smart: signed browse/login, unsigned bulk copy.
        assertFalse(SmbSigning.jcifsSigned(SmbSigning.OFF));
        assertFalse(SmbSigning.copySigned(SmbSigning.OFF));
        assertTrue(SmbSigning.jcifsSigned(SmbSigning.ON));
        assertTrue(SmbSigning.copySigned(SmbSigning.ON));
        assertTrue(SmbSigning.jcifsSigned(SmbSigning.SMART));
        assertFalse(SmbSigning.copySigned(SmbSigning.SMART));
    }

    @Test public void smbjSigningConfigsAndNegotiationFallback() throws Exception {
        String smbj = read("src/main/java/neel/nex/player/SmbjCopy.java");
        // Signed config: full dialect set + signing on.
        assertTrue(smbj.contains("SMB2Dialect.SMB_3_1_1"));
        assertTrue(smbj.contains("SMB2Dialect.SMB_3_0_2"));
        assertTrue(smbj.contains(".withSigningEnabled(true)"));
        // Unsigned fast path: SMB 2.1 only + signing off.
        assertTrue(smbj.contains("CONFIG_UNSIGNED"));
        assertTrue(smbj.contains(".withSigningEnabled(false)"));
        // M6/A2: Sign On is fail-closed — no unsigned retry,
        // WORKGROUP only on a proven logon failure; log lines
        // state mode + dialect + signing.
        assertFalse(smbj.contains("retrying UNSIGNED"));
        assertTrue(smbj.contains("isProvenLogonFailure"));
        assertTrue(smbj.contains("\"smbj connect mode=\""));
        assertTrue(smbj.contains("signing=\" + c.signingLabel()"));
    }

    @Test public void signingSelectorInAdvancedDialog() throws Exception {
        String layout = read("src/main/res/layout/dialog_advanced.xml");
        assertTrue(layout.contains("@+id/signOff"));
        assertTrue(layout.contains("@+id/signOn"));
        assertTrue(layout.contains("@+id/signSmart"));
        assertTrue(layout.contains("@+id/signNote"));
        // Mirrors the theme segmented control's look.
        assertTrue(layout.contains("@drawable/seg_track"));
        assertTrue(layout.contains("@drawable/ripple_r9"));
        String strings = read("src/main/res/values/strings.xml");
        assertTrue(strings.contains(">Sign Off<"));
        assertTrue(strings.contains(">Sign On<"));
        assertTrue(strings.contains(">Smart Sign<"));
        assertFalse(strings.contains(">Smart Signing<"));
        // Labels auto-shrink instead of ellipsizing at large font scales.
        assertTrue(layout.contains("app:autoSizeTextType=\"uniform\""));
        assertTrue(layout.contains("app:autoSizeMinTextSize=\"10sp\""));
        String chunk = read(
                "src/main/java/neel/nex/player/SettingsAdvancedChunk.java");
        assertTrue(chunk.contains("prefs.setSmbSigningMode(value)"));
        assertTrue(chunk.contains("R.drawable.seg_on"));
    }

    @Test public void customOptionsWarningShown() throws Exception {
        String layout = read("src/main/res/layout/dialog_advanced.xml");
        assertTrue(layout.contains("@string/settings_custom_vlc_warning"));
        String strings = read("src/main/res/values/strings.xml");
        assertTrue(strings.contains("settings_custom_vlc_warning"));
        assertTrue(strings.contains("We are not responsible for your loss."));
    }

    @Test public void lockIconAutoHidesAndTapReshows() throws Exception {
        String dialogs = read(
                "src/main/java/neel/nex/player/PlayerDialogsChunk.java");
        assertTrue(dialogs.contains("showLockTemporarily()"));
        assertTrue(dialogs.contains("postDelayed(hideLockRunnable, 2500)"));
        assertTrue(dialogs.contains("removeCallbacks(hideLockRunnable)"));
        String state = read(
                "src/main/java/neel/nex/player/PlayerStateChunk.java");
        assertTrue(state.contains("hideLockRunnable"));
        String activity = read(
                "src/main/java/neel/nex/player/PlayerActivity.java");
        // Locked tap re-shows the icon temporarily, never controls.
        assertTrue(activity.contains("if (locked) showLockTemporarily();"));
    }

    @Test public void singleFingerDragNeverSeeks() throws Exception {
        String activity = read(
                "src/main/java/neel/nex/player/PlayerActivity.java");
        // Drag past touch slop poisons tap/double-tap seek briefly.
        assertTrue(activity.contains("touchDragged"));
        assertTrue(activity.contains("dragEndedAt[0] < 500"));
        assertTrue(activity.contains("onFling"));
        // 5.0.2: NO single-finger pan path exists — no pan state,
        // no pointer-up re-anchor handing the gesture to the
        // remaining finger, no 1-pointer pan mutation.
        assertFalse(activity.contains("lastPan"));
        assertFalse(activity.contains("ACTION_POINTER_UP"));
        assertFalse(activity.contains("ACTION_POINTER_DOWN"));
        assertFalse(activity.contains(
                "touchDragged[0] && !locked && userZoom > 1.01f"));
        // Pan is mutated only inside the scale (two-finger)
        // listener: every userPan assignment in the activity sits
        // between the pinch listener start and the gesture
        // detector start.
        int pinchStart = activity.indexOf("final ScaleGestureDetector pinch");
        int gesturesStart = activity.indexOf("final GestureDetector gestures");
        assertTrue(pinchStart >= 0 && gesturesStart > pinchStart);
        for (String mut : new String[]{"userPanX +=", "userPanY +=",
                "userPanX =", "userPanY ="}) {
            int at = activity.indexOf(mut);
            while (at >= 0) {
                assertTrue(mut + " outside scale listener at " + at,
                        at > pinchStart && at < gesturesStart);
                at = activity.indexOf(mut, at + 1);
            }
        }
        // Two-finger pan+zoom: focal tracking + focal-anchored
        // zoom, prev focal reset at begin/end, locked = no-op.
        assertTrue(activity.contains("onScaleBegin"));
        assertTrue(activity.contains("d.getFocusX()"));
        assertTrue(activity.contains("userPanX += dx"));
        assertTrue(activity.contains("userPanY += dy"));
        assertTrue(activity.contains("hasPrevFocus[0] = false"));
        assertTrue(activity.contains("if (locked) return true;"));
        // Single tap / double-tap / lock behaviour preserved.
        assertTrue(activity.contains("onSingleTapConfirmed"));
        assertTrue(activity.contains("else toggleControls();"));
        assertTrue(activity.contains("onDoubleTap"));
    }

    @Test public void panClampUsesPictureRectNotLayout() throws Exception {
        String dialogs = read(
                "src/main/java/neel/nex/player/PlayerDialogsChunk.java");
        // Clamp from the displayed picture size (source aspect +
        // Fit/Fill/16:9), per axis, locked at 0 when the zoomed
        // picture is smaller than the screen on that axis.
        assertTrue(dialogs.contains("AspectMath.pictureSize(w, h, src, aspectIndex)"));
        assertTrue(dialogs.contains("Math.max(0f, (pic[0] * z - w) / 2f)"));
        assertTrue(dialogs.contains("Math.max(0f, (pic[1] * z - h) / 2f)"));
        // The old full-layout clamp (black-bar exposure) is gone.
        assertFalse(dialogs.contains("w * (z - 1f) / 2f"));
        assertFalse(dialogs.contains("h * (z - 1f) / 2f"));
        // Source aspect comes from the playing video track.
        assertTrue(dialogs.contains("IMedia.VideoTrack"));
        assertTrue(dialogs.contains("sourceAspect()"));
        // Geometry itself: 2.39:1 Fit on a 2400x1080 screen at
        // 118% — pan room is (pic*z-screen)/2 per axis, and at
        // 101% the vertical axis is still locked (pic < screen).
        float[] pic = AspectMath.pictureSize(2400f, 1080f, 2.39f,
                AspectMath.MODE_FIT);
        assertEquals(216f, Math.max(0f, (pic[0] * 1.18f - 2400f) / 2f), 1f);
        assertTrue(Math.max(0f, (pic[1] * 1.18f - 1080f) / 2f) > 0f);
        assertEquals(0f, Math.max(0f, (pic[1] * 1.01f - 1080f) / 2f), 0f);
    }

    @Test public void subtitleCounterScaleTargetsSubtitleSurfaceOnly()
            throws Exception {
        String dialogs = read(
                "src/main/java/neel/nex/player/PlayerDialogsChunk.java");
        String controls = read(
                "src/main/java/neel/nex/player/PlayerControlsChunk.java");
        String settings = read(
                "src/main/java/neel/nex/player/SettingsActivity.java");
        // Recursive second-SurfaceView targeting (subtitle
        // grandchild), never the video surface, never direct
        // children only (that was a silent no-op).
        assertTrue(dialogs.contains("findSubtitleSurface(videoLayout)"));
        assertTrue(controls.contains("findSubtitleSurface(g.getChildAt(i), seen)"));
        assertTrue(controls.contains("seen[0] == 2"));
        assertFalse(dialogs.contains("videoLayout.getChildAt(i)"));
        // Inverse pan + phone Fill vertical offset correction.
        assertTrue(dialogs.contains("subtitleFillDy"));
        assertTrue(dialogs.contains("(subtitleFillDy - userPanY) * inv"));
        // Choice dialog: list owns selection.
        assertTrue(settings.contains("setItemsCanFocus(false)"));
    }

    @Test public void smb1RetryNeverDowngradesWhenToggleOff() throws Exception {
        // Downward SMB2/3 -> SMB1 retry gated on Prefer SMB 1;
        // upward SMB1 -> SMB2/3 retry (forceSmb1 true) always allowed.
        String gate = "(forceSmb1 || (prefs != null && prefs.preferSmb1()))";
        String video = read(
                "src/main/java/neel/nex/player/PlayerStartChunk.java");
        assertTrue(video.contains(gate));
        String audio = read("src/main/java/neel/nex/player/AudioEngineChunk.java");
        assertTrue(audio.contains(gate));
    }

    @Test public void saveServerDoesNotRecordNetworkIdentity() throws Exception {
        // Saving a login must not trust the current network.
        // Record-on-proof: user taps only ARM the record; it is
        // written when an armed listing succeeds with a login.
        // An automatic resume re-listing was never armed, so its
        // success records nothing; a failed listing disarms.
        String prefs = read(
                "src/main/java/neel/nex/player/PrefsServersChunk.java");
        assertFalse(prefs.contains("recordNetworkIdentity"));
        assertFalse(prefs.contains("armIdentityRecord"));
        String signIn = read(
                "src/main/java/neel/nex/player/BrowserSignInChunk.java");
        assertFalse(signIn.contains("recordNetworkIdentity"));
        assertTrue(signIn.contains("recordIdentityIfArmed"));
        assertTrue(signIn.contains("disarmIdentityRecord"));
        for (String tapSite : new String[]{
                "src/main/java/neel/nex/player/SmbSetupCredsChunk.java",
                "src/main/java/neel/nex/player/HomeContinueChunk.java",
                "src/main/java/neel/nex/player/HomeOpenChunk.java"}) {
            String src = read(tapSite);
            assertTrue(tapSite, src.contains("armIdentityRecord"));
            assertFalse(tapSite, src.contains("recordNetworkIdentity"));
        }
    }

    @Test public void moduleCredsGatedByHomeNetwork() throws Exception {
        // Module credential paths obey the same home-network gate
        // as Home Continue: a module read / smb-login handout is
        // automatic credential use, never on a foreign network.
        String details = read(
                "src/main/java/neel/nex/player/MediaDetailsReader.java");
        int gate = details.indexOf("SecUtil.trustedForAutoAuth(");
        int creds = details.indexOf("prefs.credsFor(");
        assertTrue(gate >= 0 && creds > gate);
        String bridge = read("src/main/java/neel/nex/player/HostBridge.java");
        String body = bridge.substring(
                bridge.indexOf("public SmbLogin smbLogin("));
        int bGate = body.indexOf("SecUtil.trustedForAutoAuth(context, host)");
        int bCreds = body.indexOf("credsFor(host)");
        assertTrue(bGate >= 0 && bCreds > bGate);
    }

    @Test public void legacyPasswordUriRetryOnlyBeforePlaying()
            throws Exception {
        // The password-in-URI fallback is for a start-up failure
        // only: never after Playing, and never when the play URI
        // carries no userinfo to fall back to.
        String player = read(
                "src/main/java/neel/nex/player/PlayerStartChunk.java");
        assertTrue(player.contains(
                "if (!smbLegacyUriRetry && !reachedPlaying"));
        assertTrue(player.contains("reachedPlaying = true;"));
        // M9: playUri arrives bare; userinfo is rebuilt only
        // for this retry, and '@' usernames never retry.
        assertTrue(player.contains("smbUser.indexOf('@') < 0"));
        assertTrue(player.contains(
                "SmbClient.playUri(playUri, smbUser, smbPass)"));
        // The audio service has the identical retry and the
        // identical gate: pre-Playing only, userinfo required.
        String audio = read(
                "src/main/java/neel/nex/player/AudioEngineChunk.java");
        assertTrue(audio.contains(
                "if (!smbLegacyUriRetry && !reachedPlaying"));
        assertTrue(audio.contains("reachedPlaying = true;"));
        assertTrue(audio.contains("smbUser.indexOf('@') < 0"));
        String queue = read(
                "src/main/java/neel/nex/player/AudioQueueChunk.java");
        assertTrue(queue.contains(
                "if (!smbLegacyUriRetry) reachedPlaying = false;"));
    }

    @Test public void guestFirstClearedForCredentialedListing()
            throws Exception {
        // A stale guest-first flag must not survive into a
        // credentialed listing, where it would suppress the
        // proven-auth-failure wipe of a bad saved login.
        String misc = read(
                "src/main/java/neel/nex/player/BrowserMiscChunk.java");
        assertTrue(misc.contains(
                "smbUser = saved[0]; smbPass = saved[1];\n"
                        + "                // A credentialed listing"));
        String signIn = read(
                "src/main/java/neel/nex/player/BrowserSignInChunk.java");
        assertTrue(signIn.contains(
                "if (smbUser != null && !smbUser.isEmpty()) guestFirstAttempt = false;"));
    }

    @Test public void jsonSizeCap() {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < JsonBackupChunk.MAX_JSON_CHARS; i++) b.append('1');
        assertFalse(JsonBackupChunk.isJsonArray(b.toString()));
        assertTrue(JsonBackupChunk.isJsonArray("[1]"));
    }
}
