package io.github.maurdekye.reelsaver;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

/** Shared links and public Reddit-hosted, on-demand DASH tracks. */
final class Reddit {
    private static final Pattern LINK = Pattern.compile(
            "(?i)\\bhttps?://(?:(?:(?:www|old|new|m)\\.)?reddit\\.com|(?:v\\.)?redd\\.it)/[^\\s<>\"']+");
    private static final Pattern POST = Pattern.compile(
            "(?i)^/(?:(?:r|user)/[a-z0-9_-]+/)?(?:comments/([a-z0-9]+)(?:/.*)?|s/[a-z0-9]+/?)$");
    private static final Pattern VIDEO = Pattern.compile("^/([A-Za-z0-9_-]+)(?:/.*)?$");
    private static final String CDN = "https://v.redd.it/";

    static String sharedLink(String text) throws IOException {
        if (text == null) return null;
        Matcher link = LINK.matcher(text);
        if (!link.find()) return null;
        String url = link.group().replaceFirst("[?#].*$", "").replaceFirst("[.,!:)\\]}]+$", "");
        url = url.replaceFirst("(?i)^http:", "https:");
        URI uri = URI.create(url);
        String id = videoId(uri);
        if (id != null) return CDN + id;
        if (isRedditHost(uri)
                && uri.getRawPath().matches("/video/[A-Za-z0-9_-]+/?")) {
            return CDN + uri.getRawPath().split("/")[2];
        }
        if ("redd.it".equalsIgnoreCase(uri.getHost()) && uri.getPath().matches("/[a-zA-Z0-9]+/?")) {
            return "https://www.reddit.com/comments" + uri.getPath();
        }
        if (isPost(uri)) return "https://www.reddit.com" + uri.getRawPath();
        throw new IOException("Share a Reddit video post or a v.redd.it link.");
    }

    private static boolean isRedditHost(URI uri) {
        return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                && uri.getHost().matches("(?i)(?:(?:www|old|new|m)\\.)?reddit\\.com")
                && uri.getRawUserInfo() == null && uri.getPort() == -1;
    }

    static boolean isPost(URI uri) {
        return isRedditHost(uri) && POST.matcher(uri.getRawPath()).matches();
    }

    static String videoId(URI uri) {
        if (!"https".equalsIgnoreCase(uri.getScheme()) || !"v.redd.it".equalsIgnoreCase(uri.getHost())
                || uri.getRawUserInfo() != null || uri.getPort() != -1) return null;
        Matcher match = VIDEO.matcher(uri.getRawPath());
        return match.matches() ? match.group(1) : null;
    }

    static final class Tracks {
        URI video;
        URI audio;
    }

    static Tracks resolve(String id) throws IOException {
        URI base = URI.create(CDN + id + "/");
        ByteArrayOutputStream xml = new ByteArrayOutputStream();
        fetch(base.resolve("DASHPlaylist.mpd"), xml, 1024 * 1024);
        return parse(base, xml.toString(StandardCharsets.UTF_8.name()));
    }

    static Tracks parse(URI base, String xml) throws IOException {
        if (xml.contains("<!DOCTYPE")) throw new IOException("Unexpected Reddit playlist.");
        NodeList representations;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            representations = factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)))
                    .getElementsByTagNameNS("*", "Representation");
        } catch (SAXException | ParserConfigurationException e) {
            throw new IOException("Reddit did not return a playable video playlist.", e);
        }

        Tracks tracks = new Tracks();
        long pixels = 0;
        long videoRate = -1;
        long audioRate = -1;
        boolean hasAudio = false;
        for (int i = 0; i < representations.getLength(); i++) {
            Element rep = (Element) representations.item(i);
            String type = attribute(rep, "mimeType");
            boolean audio = type.startsWith("audio/") || "audio".equals(attribute(rep, "contentType"));
            hasAudio |= audio;
            if (!type.isEmpty() && !type.endsWith("/mp4")) continue;
            NodeList files = rep.getElementsByTagNameNS("*", "BaseURL");
            if (files.getLength() != 1) continue;
            URI file;
            try {
                file = base.resolve(files.item(0).getTextContent().trim());
            } catch (IllegalArgumentException e) {
                continue;
            }
            if (!videoId(base).equals(videoId(file))) continue;
            long rate = number(rep, "bandwidth");
            if (audio && rate > audioRate) {
                tracks.audio = file;
                audioRate = rate;
            } else if (type.startsWith("video/") || "video".equals(attribute(rep, "contentType"))) {
                long size = number(rep, "width") * number(rep, "height");
                if (size > pixels || (size == pixels && rate > videoRate)) {
                    tracks.video = file;
                    pixels = size;
                    videoRate = rate;
                }
            }
        }
        if (tracks.video == null || (hasAudio && tracks.audio == null)) {
            throw new IOException("Reddit did not provide downloadable MP4 tracks for this post.");
        }
        return tracks;
    }

    private static String attribute(Element rep, String key) {
        String value = rep.getAttribute(key);
        return value.isEmpty() ? ((Element) rep.getParentNode()).getAttribute(key) : value;
    }

    private static long number(Element rep, String key) {
        try {
            return Integer.parseInt(attribute(rep, key));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    static void fetch(URI uri, OutputStream out, long limit) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(20_000);
        connection.setReadTimeout(45_000);
        connection.setRequestProperty("Accept-Encoding", "identity");
        try {
            int status = connection.getResponseCode();
            if (status != 200) {
                throw new IOException("Reddit video unavailable (HTTP " + status
                        + "). It may have been removed or require sign-in.");
            }
            long total = 0;
            try (InputStream in = connection.getInputStream()) {
                byte[] buffer = new byte[65536];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    total += n;
                    if (total > limit) throw new IOException("Reddit returned too much data.");
                    out.write(buffer, 0, n);
                }
            }
            long length = connection.getContentLengthLong();
            if (total == 0 || (length >= 0 && length != total)) {
                throw new IOException("Incomplete Reddit download. Please try again.");
            }
        } finally {
            connection.disconnect();
        }
    }

    private Reddit() {}
}
