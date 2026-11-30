package com.dicorad.export;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.media3.common.MediaItem;

import com.dicorad.settings.ModPrefs;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class TrackTracker {
    public static volatile String trackTitle;
    public static volatile String trackArtist;
    public static volatile String trackUrn;
    public static volatile String trackId;
    public static volatile String permalinkUrl;
    public static volatile String clientId;
    public static volatile String streamUrl;
    public static volatile String streamCodec;
    public static volatile String streamBitrate;

    public static final ConcurrentHashMap<String, String> trackData = new ConcurrentHashMap<String, String>();

    public static volatile String lastValidTrackData;

    private static volatile String lastMetaUrn;
    private static volatile String lastRealPlayingId;

    private static final String TAG = "DicoradMod";
    private static final String DL_TAG = "DICORAD_DL";

    public static void setMeta(String title, String artist, String urn, String id, String permalink) {
        title = nvl(title);
        artist = nvl(artist);
        id = nvl(id);
        permalink = nvl(permalink);

        String normalized = normalizeTrackId(urn);
        if (!hasId(normalized)) {
            trackTitle = title;
            trackArtist = artist;
            trackId = id;
            permalinkUrl = permalink;
            return;
        }

        lastMetaUrn = normalized;
        String metaUrn = "soundcloud:tracks:" + normalized;
        String payload = title + "\u0001" + artist + "\u0001" + normalized + "\u0001" + permalink;
        String artistTitleKey = artistTitleKey(artist, title);

        putEntry(normalized, payload);
        putEntry(normalized + "\u0001meta", payload);
        if (artistTitleKey.length() > 1) {
            putEntry(artistTitleKey, payload);
        }
        lastValidTrackData = payload;

        trackTitle = title;
        trackArtist = artist;
        trackUrn = metaUrn;
        trackId = normalized;
        permalinkUrl = permalink;
    }

    public static void setStreamInfo(String codec, String bitrate) {
        if (codec != null && codec.length() > 0) {
            streamCodec = codec;
        }
        if (bitrate != null && bitrate.length() > 0) {
            streamBitrate = bitrate;
        }
    }

    public static String getBadgeText() {
        String codec = streamCodec;
        String bitrate = streamBitrate;
        if (codec != null && codec.length() > 0) {
            return "[ " + codec + " // " + bitrate + " ]";
        }
        if (streamUrl != null && streamUrl.length() > 0) {
            String lowered = streamUrl.toLowerCase();
            if (lowered.contains(".m3u8")) {
                return "[ HLS // LIVE ]";
            }
            if (lowered.contains("mp3")) {
                return "[ MP3 // 128K ]";
            }
        }
        return "[ MP3 // 128K ]";
    }

    public static void setStreamUrl(String url) {
        if (url == null || url.length() == 0) {
            return;
        }
        if (hasId(lastMetaUrn)) {
            setStreamUrlForTrack(lastMetaUrn, url);
            return;
        }
        if (hasId(trackUrn)) {
            setStreamUrlForTrack(trackUrn, url);
            return;
        }
        streamUrl = url;
    }

    public static void setClientId(String value) {
        if (value != null && value.length() > 0) {
            clientId = value;
        }
    }

    public static boolean hasTrack() {
        return notEmpty(trackTitle) || notEmpty(streamUrl);
    }

    public static void setStreamUrlForTrack(String urnOrId, String url) {
        if (!notEmpty(url)) {
            return;
        }
        String id = normalizeTrackId(urnOrId);
        String payload = hasId(id) ? getEntry(id) : null;

        if (hasId(id)) {
            boolean overLimit = trackData.size() > 10;
            // Drop stale entries (including the >10 overflow) before caching the new stream.
            trackData.clear();
            if (notEmpty(payload)) {
                putEntry(id, payload);
                putEntry(id + "\u0001meta", payload);
                String[] parts = payload.split("\u0001", -1);
                String artist = parts.length > 1 ? parts[1] : "";
                String title = parts.length > 0 ? parts[0] : "";
                String key = artistTitleKey(artist, title);
                if (key.length() > 1) {
                    putEntry(key, payload);
                }
            }
            payload = getEntry(id);
        }

        if (!hasId(id)) {
            streamUrl = url;
            lastValidTrackData = nvl(trackTitle) + "\u0001" + nvl(trackArtist)
                    + "\u0001" + nvl(trackId) + "\u0001" + url;
            return;
        }

        putEntry(id + "\u0001url", url);
        if (notEmpty(payload)) {
            String[] parts = payload.split("\u0001", -1);
            String artist = parts.length > 1 ? parts[1] : "";
            String title = parts.length > 0 ? parts[0] : "";
            String key = artistTitleKey(artist, title);
            if (key.length() > 1) {
                putEntry(key + "\u0001url", url);
            }
        }

        if (!notEmpty(trackUrn) || trackUrn.equals("soundcloud:tracks:" + id)) {
            streamUrl = url;
        }
        if (notEmpty(payload)) {
            lastValidTrackData = payload;
        } else {
            lastValidTrackData = nvl(trackTitle) + "\u0001" + nvl(trackArtist)
                    + "\u0001" + id + "\u0001" + url;
        }
    }

    public static void selectCurrentTrack(String idOrUrn) {
        String id = normalizeTrackId(idOrUrn);
        if (!hasId(id)) {
            return;
        }
        trackUrn = "soundcloud:tracks:" + id;
        trackId = id;

        String payload = getEntry(id);
        if (!notEmpty(payload)) {
            payload = getEntry(id + "\u0001meta");
        }
        if (!notEmpty(payload)) {
            payload = getEntry(artistTitleKey(trackArtist, trackTitle));
        }
        if (notEmpty(payload)) {
            applyPayload(payload, id);
        }

        String url = getEntry(id + "\u0001url");
        if (!notEmpty(url)) {
            url = getEntry(artistTitleKey(trackArtist, trackTitle) + "\u0001url");
        }
        if (notEmpty(url)) {
            streamUrl = url;
        }
    }

    public static String normalizeTrackId(String value) {
        if (value == null) {
            return null;
        }
        int q = value.indexOf('?');
        if (q >= 0) {
            value = value.substring(0, q);
        }
        int hash = value.indexOf('#');
        if (hash >= 0) {
            value = value.substring(0, hash);
        }
        int colon = value.lastIndexOf(':');
        int slash = value.lastIndexOf('/');
        int cut = colon;
        if (slash > cut) {
            cut = slash;
        }
        if (cut >= 0) {
            value = value.substring(cut + 1);
        }
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isDigit(c)) {
                digits.append(c);
            }
        }
        if (digits.length() > 0) {
            return digits.toString();
        }
        return null;
    }

    public static void setPlayingItemId(String idOrUrn) {
        String id = normalizeTrackId(idOrUrn);
        if (!hasId(id)) {
            return;
        }
        lastRealPlayingId = id;
        Log.i(TAG, "playing item id=" + id);
    }

    public static void onMediaItemTransition(MediaItem item, int reason) {
        if (reason != 1 && reason != 3) {
            return;
        }
        try {
            Object local = field(item, "b");
            Object uri = field(local, "a");
            if (uri == null) {
                return;
            }
            String urn = findCurrentUrnByUri(String.valueOf(uri));
            if (hasId(urn)) {
                lastRealPlayingId = urn;
                selectCurrentTrack(urn);
                Log.i(TAG, "transition id=" + urn);
            }
        } catch (Throwable ignored) {
            // nothing to do
        }
    }

    public static boolean hasTrackData() {
        String id = getDiagnosticId();
        if (hasId(id)) {
            if (notEmpty(getEntry(id)) || notEmpty(getEntry(id + "\u0001meta"))
                    || notEmpty(getEntry(id + "\u0001url"))) {
                return true;
            }
        }
        if (notEmpty(getEntry(artistTitleKey(trackArtist, trackTitle)))
                || notEmpty(getEntry(artistTitleKey(trackArtist, trackTitle) + "\u0001url"))) {
            return true;
        }
        return notEmpty(lastValidTrackData);
    }

    public static String getDiagnosticId() {
        if (hasId(lastRealPlayingId)) {
            return lastRealPlayingId;
        }
        if (hasId(trackId)) {
            return trackId;
        }
        return null;
    }

    public static void dumpTrackDataKeys() {
        Log.i(TAG, "trackData keys: " + keysString());
    }

    private static String normalizeUrl(String value) {
        if (value == null) {
            return null;
        }
        int q = value.indexOf('?');
        if (q >= 0) {
            return value.substring(0, q);
        }
        return value;
    }

    private static String findCurrentUrnByUri(String value) {
        if (value == null) {
            return null;
        }
        String target = normalizeUrl(value);
        if (target == null || trackData.isEmpty()) {
            return null;
        }
        for (Map.Entry<String, String> entry : trackData.entrySet()) {
            String key = entry.getKey();
            if (key == null || !key.endsWith("\u0001url")) {
                continue;
            }
            String cached = normalizeUrl(entry.getValue());
            if (target.equals(cached)) {
                return key.substring(0, key.length() - 4);
            }
        }
        return null;
    }

    public static boolean selectByCurrentUri(Object item) {
        try {
            Object local = field(item, "b");
            Object uri = field(local, "a");
            if (uri == null) {
                return false;
            }
            String raw = String.valueOf(uri);
            Log.i(DL_TAG, "uri=" + raw);

            int marker = raw.indexOf("soundcloud:tracks:");
            if (marker >= 0) {
                int start = marker + 18;
                int end = start;
                while (end < raw.length() && Character.isDigit(raw.charAt(end))) {
                    end++;
                }
                if (end > start) {
                    String parsedId = raw.substring(start, end);
                    int clientAt = raw.indexOf("client_id=");
                    if (clientAt >= 0) {
                        int clientStart = clientAt + 10;
                        int clientEnd = clientStart;
                        while (clientEnd < raw.length()
                                && raw.charAt(clientEnd) != '&' && raw.charAt(clientEnd) != '#') {
                            clientEnd++;
                        }
                        if (clientEnd > clientStart) {
                            setClientId(raw.substring(clientStart, clientEnd));
                        }
                    }
                    // Keep the signed HLS URL: api-v2 /tracks/<id>/stream returns 404 here.
                    setStreamUrlForTrack(parsedId, raw);
                    trackUrn = "soundcloud:tracks:" + parsedId;
                    trackId = parsedId;
                    lastRealPlayingId = parsedId;
                    selectCurrentTrack(parsedId);
                    Log.i(DL_TAG, "matched urn=" + parsedId);
                    return true;
                }
            }

            String urn = findCurrentUrnByUri(raw);
            if (!hasId(urn)) {
                Log.i(DL_TAG, "no uri match");
                return false;
            }
            trackUrn = urn;
            trackId = urn;
            selectCurrentTrack(urn);
            Log.i(DL_TAG, "matched urn=" + urn);
            return true;
        } catch (Throwable error) {
            Log.i(DL_TAG, "uri selection failed: " + error);
            return false;
        }
    }

    public static void captureFromActivePlayer() {
        resolveActiveTrack(applicationContext());
    }

    public static void resolveActiveTrack(Context context) {
        tryFromPlayerTitle(context);
        tryFromMediaController(context);
        tryFromActivePlayer();

        String seed = getDiagnosticId();
        if (!hasId(seed)) {
            seed = null;
        }
        String payload = seed != null ? getEntry(seed) : null;
        if (!notEmpty(payload) && seed != null) {
            payload = getEntry(seed + "\u0001meta");
        }
        if (!notEmpty(payload)) {
            payload = getEntry(artistTitleKey(trackArtist, trackTitle));
        }
        if (applyPayload(payload, seed)) {
            tryFromPlayerTitle(context);
            return;
        }

        String artistTitle = artistTitleKey(trackArtist, trackTitle);
        String searchedKey = (seed == null ? "unknown" : seed)
                + " / " + (artistTitle.length() > 1 ? artistTitle : "unknown");
        String fallbackMessage = "Fallback! Искали: [" + searchedKey + "] | В кэше: " + trackData.keySet();
        Log.d(TAG, fallbackMessage);

        if (applyPayload(lastValidTrackData, seed)) {
            tryFromPlayerTitle(context);
            return;
        }

        String keys = keysString();
        Log.i(TAG, "no map data for id=" + (seed == null ? "unknown" : seed));
        Log.i(TAG, "trackData keys: " + keys);
    }

    private static void tryFromMediaController(Context context) {
        if (context == null) {
            return;
        }
        try {
            Object manager = context.getSystemService("media_session");
            if (manager == null) {
                return;
            }
            Method method = manager.getClass().getMethod("getActiveSessions");
            Object result = method.invoke(manager);
            if (!(result instanceof List)) {
                return;
            }
            for (Object controller : (List<?>) result) {
                Object metadata = callNoArg(controller, "getMetadata");
                if (metadata == null) {
                    continue;
                }
                String id = metadataString(metadata, "android.media.metadata.MEDIA_ID");
                String title = metadataString(metadata, "android.media.metadata.TITLE");
                String artist = metadataString(metadata, "android.media.metadata.ARTIST");
                if (!hasId(id) && !notEmpty(title)) {
                    continue;
                }
                String normalized = normalizeTrackId(id);
                if (hasId(normalized)) {
                    lastRealPlayingId = normalized;
                    trackId = normalized;
                    trackUrn = "soundcloud:tracks:" + normalized;
                } else if (notEmpty(id)) {
                    trackId = id;
                }
                if (notEmpty(title)) {
                    trackTitle = title;
                }
                if (notEmpty(artist)) {
                    trackArtist = artist;
                }
                Log.i(DL_TAG, "media controller metadata: id=" + id + " title=" + title + " artist=" + artist);
                return;
            }
        } catch (Throwable error) {
            Log.i(DL_TAG, "media controller unavailable: " + error);
        }
    }

    private static void tryFromActivePlayer() {
        try {
            Object player = ModPrefs.getActivePlayer();
            if (player == null) {
                return;
            }
            Object item = callNoArg(player, "w");
            if (item == null) {
                item = callNoArg(player, "getCurrentMediaItem");
            }
            if (item == null) {
                return;
            }

            try {
                String mediaId = asString(field(item, "a"));
                String normalized = normalizeTrackId(mediaId);
                if (hasId(normalized)) {
                    trackUrn = "soundcloud:tracks:" + normalized;
                    trackId = normalized;
                    lastRealPlayingId = normalized;
                    selectCurrentTrack(normalized);
                }
            } catch (Throwable ignored) {
                // media id is optional
            }

            try {
                if (selectByCurrentUri(item)) {
                    return;
                }
            } catch (Throwable ignored) {
                // uri match is optional
            }

            try {
                Object metadata = field(item, "d");
                String title = asString(field(metadata, "a"));
                String artist = asString(field(metadata, "b"));
                if (notEmpty(title)) {
                    trackTitle = title;
                }
                if (notEmpty(artist)) {
                    trackArtist = artist;
                }
            } catch (Throwable ignored) {
                // media metadata is optional
            }

            Log.i(DL_TAG, "captured urn=" + trackUrn + " title=" + trackTitle);
        } catch (Throwable error) {
            Log.i(DL_TAG, "capture fail: " + error);
        }
    }

    private static void tryFromPlayerTitle(Context context) {
        Context resolved = context;
        while (!(resolved instanceof Activity) && resolved instanceof ContextWrapper) {
            Context base = ((ContextWrapper) resolved).getBaseContext();
            if (base == null || base == resolved) {
                break;
            }
            resolved = base;
        }
        if (!(resolved instanceof Activity)) {
            return;
        }
        try {
            View decor = ((Activity) resolved).getWindow().getDecorView();
            if (decor == null) {
                return;
            }
            scanForTitle(decor.getRootView());
        } catch (Throwable error) {
            Log.i(DL_TAG, "title scan failed: " + error);
        }
    }

    private static void scanForTitle(View view) {
        if (view == null) {
            return;
        }
        if (view instanceof TextView) {
            String text = asString(((TextView) view).getText());
            if (notEmpty(text) && text.length() > 1
                    && !text.contains("EXPORT") && !text.contains("TELEGRAM")
                    && !text.contains("DOWNLOADS")) {
                String entryName = null;
                try {
                    int id = view.getId();
                    if (id != 0 && view.getContext() != null) {
                        entryName = view.getContext().getResources().getResourceEntryName(id);
                    }
                } catch (Throwable ignored) {
                    // not an app resource id
                }
                if ("track_page_title".equals(entryName) || "footer_title".equals(entryName)) {
                    trackTitle = text;
                } else if ("track_page_user".equals(entryName) || "footer_user".equals(entryName)) {
                    trackArtist = text;
                } else if (text.contains(" - ")) {
                    String[] parts = text.split(" - ", 2);
                    if (parts.length == 2) {
                        trackArtist = parts[0];
                        trackTitle = parts[1];
                    }
                } else if (!notEmpty(trackTitle)) {
                    trackTitle = text;
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                scanForTitle(group.getChildAt(i));
            }
        }
    }

    private static boolean applyPayload(String payload, String fallbackId) {
        if (!notEmpty(payload)) {
            return false;
        }
        try {
            String[] parts = payload.split("\u0001", -1);
            if (parts.length > 0 && notEmpty(parts[0])) {
                trackTitle = parts[0];
            }
            if (parts.length > 1 && notEmpty(parts[1])) {
                trackArtist = parts[1];
            }
            String id = parts.length > 2 ? parts[2] : null;
            if (!hasId(id)) {
                id = fallbackId;
            }
            if (hasId(id)) {
                trackId = id;
                trackUrn = "soundcloud:tracks:" + id;
                lastRealPlayingId = id;
            }
            if (parts.length > 3) {
                permalinkUrl = parts[3];
            }
            String url = hasId(id) ? getEntry(id + "\u0001url") : null;
            if (!notEmpty(url)) {
                url = getEntry(artistTitleKey(trackArtist, trackTitle) + "\u0001url");
            }
            if (notEmpty(url)) {
                streamUrl = url;
            }
            return true;
        } catch (Throwable error) {
            Log.i(TAG, "apply payload failed: " + error);
            return false;
        }
    }

    private static String artistTitleKey(String artist, String title) {
        return (nvl(artist) + "|" + nvl(title)).toLowerCase().trim();
    }

    private static String keysString() {
        StringBuilder builder = new StringBuilder();
        if (trackData == null || trackData.isEmpty()) {
            return "(empty)";
        }
        for (String key : trackData.keySet()) {
            builder.append(key).append(" | ");
        }
        return builder.toString();
    }

    private static void putEntry(String key, String value) {
        if (key == null || value == null || trackData == null) {
            return;
        }
        trackData.put(key, value);
    }

    private static String getEntry(String key) {
        if (key == null || trackData == null) {
            return null;
        }
        return trackData.get(key);
    }

    private static String nvl(String value) {
        return value == null ? "" : value;
    }

    private static boolean notEmpty(String value) {
        return value != null && value.length() > 0;
    }

    private static boolean hasId(String value) {
        return notEmpty(value) && !value.equalsIgnoreCase("unknown");
    }

    private static String asString(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof CharSequence) {
            return value.toString();
        }
        return String.valueOf(value);
    }

    private static Object field(Object target, String name) {
        if (target == null) {
            return null;
        }
        try {
            Field f = target.getClass().getField(name);
            return f.get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object callNoArg(Object target, String... names) {
        if (target == null) {
            return null;
        }
        for (String name : names) {
            try {
                Method method = target.getClass().getMethod(name);
                return method.invoke(target);
            } catch (Throwable ignored) {
                // try next name
            }
        }
        return null;
    }

    private static String metadataString(Object metadata, String key) {
        if (metadata == null) {
            return null;
        }
        String[] names = {"getText", "getString", "b"};
        for (String name : names) {
            try {
                Method method = metadata.getClass().getMethod(name, String.class);
                Object value = method.invoke(metadata, key);
                if (value != null) {
                    return value.toString();
                }
            } catch (Throwable ignored) {
                // try next method
            }
        }
        return null;
    }

    private static Context applicationContext() {
        try {
            Class<?> clazz = Class.forName("android.app.ActivityThread");
            Object app = clazz.getMethod("currentApplication").invoke(null);
            return app instanceof Context ? (Context) app : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
