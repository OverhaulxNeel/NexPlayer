package neel.nex.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;

/** Unit and guard tests for external streaming support (LAMPA, TorrServe,
 *  HLS/DASH, RTSP/RTMP, MX Player / VLC external-player protocol). */
public class ExternalStreamIntentTest {

    private static String read(String rel) throws Exception {
        File f = new File(rel);
        if (!f.isFile()) f = new File("app/" + rel);
        return new String(Files.readAllBytes(f.toPath()),
                StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    @Test public void allowedAndRejectedSchemes() {
        for (String ok : new String[]{"content", "file", "http", "https",
                "HTTP", "HTTPS", "rtsp", "rtmp", "rtmps", "mms", "mmsh",
                "rtp", "udp"}) {
            assertTrue(ok, ExternalStreamIntent.isAllowedScheme(ok));
        }
        for (String bad : new String[]{null, "", "smb", "javascript",
                "data", "intent", "mailto", "tel"}) {
            assertFalse(String.valueOf(bad),
                    ExternalStreamIntent.isAllowedScheme(bad));
        }
    }

    @Test public void networkUriValidation() {
        assertTrue(ExternalStreamIntent.isValidNetworkUri(
                "http://127.0.0.1:8090/stream/Movie.mkv?link=abc&index=1&play",
                "http", "127.0.0.1"));
        assertTrue(ExternalStreamIntent.isValidNetworkUri(
                "https://cdn.example.com/live/index.m3u8",
                "https", "cdn.example.com"));
        assertTrue(ExternalStreamIntent.isValidNetworkUri(
                "rtsp://192.168.1.10:554/stream1",
                "rtsp", "192.168.1.10"));
        assertFalse(ExternalStreamIntent.isValidNetworkUri(
                "http:///no-host/a.mp4", "http", ""));
        assertFalse(ExternalStreamIntent.isValidNetworkUri(
                "http://127.0.0.1:8090/stream\r\n:sout=bad", "http", "127.0.0.1"));
        assertFalse(ExternalStreamIntent.isValidNetworkUri(
                "smb://192.168.1.1/share/a.mkv", "smb", "192.168.1.1"));
    }

    @Test public void classifyLampaTorrServeAndStreamingMedia() {
        // LAMPA / TorrServe typical call: http + video/*, no extension
        assertEquals(Boolean.FALSE, ExternalStreamIntent.classify(
                "http", "video/*", "play"));
        // TorrServe with */* and no extension
        assertEquals(Boolean.FALSE, ExternalStreamIntent.classify(
                "http", "*/*", "stream"));
        // HLS / DASH MIME types
        assertEquals(Boolean.FALSE, ExternalStreamIntent.classify(
                "https", "application/vnd.apple.mpegurl", "master"));
        assertEquals(Boolean.FALSE, ExternalStreamIntent.classify(
                "https", "application/x-mpegURL", "index"));
        assertEquals(Boolean.FALSE, ExternalStreamIntent.classify(
                "https", "audio/x-mpegurl", "playlist"));
        assertEquals(Boolean.FALSE, ExternalStreamIntent.classify(
                "https", "application/dash+xml", "manifest"));
        // Direct extensions with no MIME
        assertEquals(Boolean.FALSE, ExternalStreamIntent.classify(
                "https", null, "master.m3u8"));
        assertEquals(Boolean.FALSE, ExternalStreamIntent.classify(
                "http", null, "Movie.2026.2160p.mkv"));
        assertEquals(Boolean.FALSE, ExternalStreamIntent.classify(
                "http", null, "stream.mpd?token=xyz"));
        // Direct streaming schemes
        assertEquals(Boolean.FALSE, ExternalStreamIntent.classify(
                "rtsp", null, "live"));
        assertEquals(Boolean.FALSE, ExternalStreamIntent.classify(
                "rtmp", null, "channel1"));
        // Audio stream
        assertEquals(Boolean.TRUE, ExternalStreamIntent.classify(
                "https", "audio/mpeg", "radio"));
        assertEquals(Boolean.TRUE, ExternalStreamIntent.classify(
                "http", null, "track.flac"));
        // Regular web page must NOT be accepted
        assertNull(ExternalStreamIntent.classify(
                "https", "text/html", "index.html"));
        assertNull(ExternalStreamIntent.classify(
                "https", null, "article.html"));
        // Disallowed scheme
        assertNull(ExternalStreamIntent.classify(
                "smb", "video/*", "movie.mkv"));
    }

    @Test public void headerAndTitleSanitization() {
        String[] hdrs = ExternalStreamIntent.extractSafeHeaders(new String[]{
                "User-Agent", "Lampa/1.0\r\nX-Injected: bad",
                "Referer", "https://lampa.mx/watch\nfoo",
                "X-Custom", "ignored",
                "Cookie", "secret=1"
        });
        assertEquals("Lampa/1.0X-Injected: bad", hdrs[0]);
        assertEquals("https://lampa.mx/watchfoo", hdrs[1]);

        // Non-HTTP referer rejected
        assertEquals("", ExternalStreamIntent.sanitizeReferer("file:///etc/passwd"));
        assertEquals("", ExternalStreamIntent.sanitizeReferer("smb://nas/share"));

        // Bidi + control chars stripped from title
        assertEquals("Dune Part Two", ExternalStreamIntent.sanitizeTitle(
                "Dune\u202E\tPart\nTwo"));
    }

    @Test public void singleUseUriMatchedHandoff() {
        String uri = "http://127.0.0.1:8090/stream/Dune.mkv?link=abc&index=1&play";
        ExternalStreamIntent.Parsed p = new ExternalStreamIntent.Parsed(
                uri, "Dune", 123456L, true, "Lampa", "https://lampa.mx/",
                new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), -1);
        ExternalStreamIntent.stash(uri, p);
        // Wrong URI clears and returns null
        assertNull(ExternalStreamIntent.take("http://other/file.mkv"));
        // Already consumed
        assertNull(ExternalStreamIntent.take(uri));

        ExternalStreamIntent.stash(uri, p);
        ExternalStreamIntent.Parsed got = ExternalStreamIntent.take(uri);
        assertNotNull(got);
        assertEquals("Dune", got.title);
        assertEquals(123456L, got.positionMs);
        // Single-use: second take returns null
        assertNull(ExternalStreamIntent.take(uri));
    }

    @Test public void manifestAndPlayerStreamingWiring() throws Exception {
        String m = read("src/main/AndroidManifest.xml");
        assertTrue(m.contains("android:scheme=\"http\" android:mimeType=\"video/*\""));
        assertTrue(m.contains("android:scheme=\"https\" android:mimeType=\"video/*\""));
        assertTrue(m.contains("application/vnd.apple.mpegurl"));
        assertTrue(m.contains("application/x-mpegurl"));
        assertTrue(m.contains("application/dash+xml"));
        assertTrue(m.contains("android:scheme=\"rtsp\""));
        assertTrue(m.contains("android:scheme=\"rtmp\""));
        assertTrue(m.contains(".*\\\\.m3u8"));

        String openWith = read("src/main/java/neel/nex/player/OpenWithActivity.java");
        assertTrue(openWith.contains("FLAG_ACTIVITY_FORWARD_RESULT"));
        assertTrue(openWith.contains("ExternalStreamIntent.stash"));
        assertFalse(openWith.contains("putExtra"));

        String player = read("src/main/java/neel/nex/player/PlayerActivity.java");
        assertTrue(player.contains("ExternalStreamIntent.take"));
        assertTrue(player.contains("setExternalPlaybackResult()"));
        assertTrue(player.contains("playNextExternalEpisode()"));

        String start = read("src/main/java/neel/nex/player/PlayerStartChunk.java");
        assertTrue(start.contains(":http-reconnect"));
        assertTrue(start.contains(":http-user-agent="));
        assertTrue(start.contains(":http-referrer="));
        assertTrue(start.contains("externalPlaybackCompleted = true"));
    }
}
