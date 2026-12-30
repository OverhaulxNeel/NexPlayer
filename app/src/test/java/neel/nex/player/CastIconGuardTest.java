package neel.nex.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;

import org.junit.Test;

/** 7.5.2 Cast icons: Neel's thickened files on every host
 *  surface, white on dark / black on light normal,
 *  orangish active, no tint, no redraw, NO backing disc,
 *  old vector/mask display paths gone. */
public class CastIconGuardTest {
    private static File repoFile(String rel) {
        File f = new File(rel);
        return f.exists() ? f : new File("../" + rel);
    }

    private static String read(String rel) throws Exception {
        return new String(Files.readAllBytes(
                repoFile(rel).toPath()), StandardCharsets.UTF_8);
    }

    private static String host(String name) throws Exception {
        return read("app/src/main/java/neel/nex/player/" + name);
    }

    private static String sha256(String rel) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(Files.readAllBytes(repoFile(rel).toPath()));
        StringBuilder out = new StringBuilder();
        for (byte b : digest) out.append(String.format("%02x", b));
        return out.toString();
    }

    @Test public void exactSuppliedFiles() throws Exception {
        assertEquals("3e4b28c88af583f54da8afc8ee4dcba1d66fdc1"
                        + "cd0887ea5c327aff64c51780a",
                sha256("app/src/main/res/drawable-nodpi/"
                        + "ic_cast_normal.png"));
        assertEquals("77734ec08ebeaf60330977d8d92b6042f0cebac"
                        + "6dc95d6843cd07eca401835f8",
                sha256("app/src/main/res/drawable-nodpi/"
                        + "ic_cast_normal_white.png"));
        assertEquals("919f52cd116bc5d43f06548184a5e00c61a33662"
                        + "7aab00e56c97d97d1e875869",
                sha256("app/src/main/res/drawable-nodpi/"
                        + "ic_cast_connected.png"));
        assertFalse(repoFile("app/src/main/res/drawable/"
                + "ic_cast_outline.xml").exists());
        assertFalse(repoFile("app/src/main/res/drawable/"
                + "ic_cast_filled.xml").exists());
    }

    @Test public void stateBoundary() {
        assertEquals(R.drawable.ic_cast_normal,
                CastIconChunk.resource(false));
        assertEquals(R.drawable.ic_cast_connected,
                CastIconChunk.resource(true));
        // Surface picks the normal glyph; connected is
        // orangish on every surface.
        assertEquals(R.drawable.ic_cast_normal,
                CastIconChunk.resource(false, 0xFFFFFFFF));
        assertEquals(R.drawable.ic_cast_normal_white,
                CastIconChunk.resource(false, 0xFF000000));
        assertEquals(R.drawable.ic_cast_normal_white,
                CastIconChunk.resource(false, 0xFF18191A));
        assertEquals(R.drawable.ic_cast_connected,
                CastIconChunk.resource(true, 0xFF000000));
        assertEquals(R.drawable.ic_cast_connected,
                CastIconChunk.resource(true, 0xFFFFFFFF));
        assertFalse(CastIconChunk.activeStage("idle"));
        assertFalse(CastIconChunk.activeStage("discovering"));
        assertTrue(CastIconChunk.activeStage("selected"));
        assertTrue(CastIconChunk.activeStage("loading"));
        assertTrue(CastIconChunk.activeStage("playing"));
        assertTrue(CastIconChunk.activeStage("paused"));
    }

    @Test public void everySurfaceUsesExactFiles()
            throws Exception {
        String chunk = host("CastIconChunk.java");
        assertTrue(chunk.contains(
                "ImageViewCompat.setImageTintList(view, null)"));
        assertTrue(chunk.contains("view.setColorFilter(null)"));
        // Thick white on dark / black on light by surface
        // luminance, orangish connected, NO backing disc.
        assertTrue(chunk.contains("ThemeEngine.luminance"));
        assertTrue(chunk.contains(
                "R.drawable.ic_cast_normal_white"));
        assertFalse(chunk.contains("needBacking"));
        assertFalse(chunk.contains("GradientDrawable"));
        assertFalse(chunk.contains("setBackground"));
        assertFalse(chunk.contains("0xFFFFFFFF : null"));
        assertTrue(chunk.contains("R.drawable.ic_cast_normal"));
        assertTrue(chunk.contains(
                "R.drawable.ic_cast_connected"));

        String header = host("CastHeader.java");
        assertTrue(header.contains("CastIconChunk.apply"));
        assertFalse(header.contains("cast.png\")"));
        assertFalse(header.contains("setColorFilter"));

        assertTrue(host("CastUi.java")
                .contains("CastIconChunk.apply"));
        assertTrue(host("CastScreen.java")
                .contains("mod.hasSession()"));
        assertTrue(host("PlayerCastUi.java")
                .contains("CastIconChunk.apply"));
        assertTrue(host("PlayerCastMode.java")
                .contains("CastIconChunk.applyStage"));
        assertTrue(host("ItemMenu.java")
                .contains("CastIconChunk.resource(connected,"));
        // Send-to-TV sheet surface is nexCard (sheet_bg).
        assertTrue(host("ItemMenu.java")
                .contains("R.attr.nexCard"));
        // Cast page last error: selectable + Copy, hidden
        // when filesDir/cast-last-error.txt is absent.
        String screen = host("CastScreen.java");
        assertTrue(screen.contains("cast-last-error.txt"));
        assertTrue(screen.contains("setTextIsSelectable(true)"));
        assertTrue(screen.contains("R.string.cast_copy_last_error"));
        assertTrue(read("app/src/main/res/values/strings_extra.xml")
                .contains(">Copy last error<"));
        // Controller: long-press copies the error, dim
        // timer cancelled while an error is shown.
        String mode = host("PlayerCastMode.java");
        assertTrue(mode.contains("CastErrorUiChunk.bindErrorCopy"));
        assertTrue(mode.contains("CastErrorUiChunk.errorShown(state)"));
        assertTrue(host("ModuleRowView.java")
                .contains("isCastEnabler"));
        assertTrue(host("ModuleRowView.java")
                .contains("CastIconChunk.register"));

        String svc = host("CastPlaybackService.java");
        assertEquals(3, svc.split("ic_cast_connected", -1).length - 1);
        assertFalse(svc.contains("ic_cast_normal"));

        for (String layout : new String[]{
                "activity_browser.xml", "activity_modules.xml",
                "activity_settings.xml", "activity_player.xml"}) {
            String xml = read("app/src/main/res/layout/" + layout);
            assertTrue(layout, xml.contains(
                    "@drawable/ic_cast_normal"));
            assertTrue(layout, xml.contains("app:tint=\"@null\""));
            assertFalse(layout, xml.contains("ic_cast_outline"));
        }
    }
}
