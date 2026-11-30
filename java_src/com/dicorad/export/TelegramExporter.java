package com.dicorad.export;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public final class TelegramExporter {
    private static final String TAG = "DicoradMod";
    private static final String SAVE_TAG = "DICORAD_SAVE";
    private static final String AUTHORITY = "com.soundcloud.android.fileprovider";
    private static final String TELEGRAM = "org.telegram.messenger";
    private static volatile Context errorContext;

    private TelegramExporter() {
    }

    public static void rememberContext(Context context) {
        if (context != null) {
            errorContext = context;
        }
    }

    public static String sanitize(String value) {
        if (value == null) {
            return "track";
        }
        String result = value.trim();
        if (result.length() == 0) {
            return "track";
        }
        result = result.replaceAll("[\\\\/:*?\"<>|]", "_");
        if (result.length() > 80) {
            result = result.substring(0, 80);
        }
        return result;
    }

    public static String buildFileName() {
        String artist = TrackTracker.trackArtist;
        String title = TrackTracker.trackTitle;
        if (artist == null || artist.length() == 0) {
            artist = "Unknown Artist";
        }
        if (title == null || title.length() == 0) {
            title = "Unknown Track";
        }
        return sanitize(artist) + " - " + sanitize(title) + ".mp3";
    }

    public static String resolveDownloadUrl() {
        String direct = TrackTracker.streamUrl;
        if (direct != null && direct.length() > 0) {
            return direct;
        }
        try {
            String urn = TrackTracker.trackUrn;
            String clientId = TrackTracker.clientId;
            if (urn == null || clientId == null || clientId.length() == 0) {
                return null;
            }
            if (urn.startsWith("soundcloud:tracks:")) {
                urn = urn.substring(18);
            }
            String id = TrackTracker.normalizeTrackId(urn);
            if (id == null || id.length() == 0) {
                return null;
            }
            return "https://api-v2.soundcloud.com/tracks/" + id + "/stream?client_id=" + clientId;
        } catch (Throwable error) {
            reportError(error);
            return null;
        }
    }

    private static void refreshMetaFromApi() {
        try {
            String id = TrackTracker.trackId;
            String client = TrackTracker.clientId;
            if (id == null || id.length() == 0 || client == null || client.length() == 0) {
                return;
            }
            String json = readUrl("https://api-v2.soundcloud.com/tracks/" + id + "?client_id=" + client);
            String title = jsonValue(json, "title");
            String artist = jsonValue(json, "username");
            if (!notEmpty(artist)) {
                artist = jsonValue(json, "artist");
            }
            if (notEmpty(title)) {
                TrackTracker.trackTitle = title;
            }
            if (notEmpty(artist)) {
                TrackTracker.trackArtist = artist;
            }
            Log.i(SAVE_TAG, "api meta=" + artist + " | " + title);
        } catch (Throwable error) {
            reportError(error);
        }
    }

    private static boolean notEmpty(String value) {
        return value != null && value.length() > 0;
    }

    private static String jsonValue(String json, String key) {
        if (json == null || key == null) {
            return null;
        }
        String needle = "\"" + key + "\":\"";
        int at = json.indexOf(needle);
        if (at < 0) {
            return null;
        }
        int i = at + needle.length();
        StringBuilder result = new StringBuilder();
        while (i < json.length()) {
            char c = json.charAt(i);
            if (c == '"') {
                break;
            }
            if (c == '\\' && i + 1 < json.length()) {
                char next = json.charAt(i + 1);
                if (next == 'u' && i + 5 < json.length()) {
                    try {
                        result.append((char) Integer.parseInt(json.substring(i + 2, i + 6), 16));
                        i += 6;
                        continue;
                    } catch (Throwable ignored) {
                        // fall through to simple escape
                    }
                }
                if (next == 'n') {
                    result.append('\n');
                } else if (next == 'r') {
                    result.append('\r');
                } else if (next == 't') {
                    result.append('\t');
                } else {
                    result.append(next);
                }
                i += 2;
                continue;
            }
            result.append(c);
            i++;
        }
        return result.toString();
    }

    public static void export(Context context) {
        rememberContext(context);
        if (context == null) {
            return;
        }
        try {
            TrackTracker.resolveActiveTrack(context);
            if (!TrackTracker.hasTrackData()) {
                return;
            }
            showToast(context, "Скачивание...");
            Thread worker = new Thread(new ExportTask(context), "dicorad-export");
            worker.start();
        } catch (Throwable error) {
            reportError(context, error);
        }
    }

    public static void saveToDownloads(Context context) {
        rememberContext(context);
        if (context == null) {
            return;
        }
        try {
            TrackTracker.resolveActiveTrack(context);
            if (!TrackTracker.hasTrackData()) {
                return;
            }
            showToast(context, "Скачивание...");
            Thread worker = new Thread(new SaveTask(context), "dicorad-download");
            worker.start();
        } catch (Throwable error) {
            reportError(context, error);
        }
    }

    public static void doExport(Context context) {
        rememberContext(context);
        if (context == null) {
            return;
        }
        try {
            TrackTracker.resolveActiveTrack(context);
            refreshMetaFromApi();
            if (!TrackTracker.hasTrackData()) {
                return;
            }
            String url = resolveDownloadUrl();
            if (url == null || url.length() == 0) {
                return;
            }
            File cacheDir = new File(context.getCacheDir(), "dicorad_export");
            if (!cacheDir.exists()) {
                cacheDir.mkdirs();
            }
            String fileName = buildFileName();
            File target = new File(cacheDir, fileName);
            if (!download(url, target)) {
                return;
            }
            shareFile(context, target, fileName);
        } catch (Throwable error) {
            reportError(context, error);
        }
    }

    public static boolean download(String url, File target) {
        Log.i(SAVE_TAG, "download start: " + url);
        if (url != null && (url.indexOf("/stream/hls") >= 0 || url.indexOf(".m3u8") >= 0)) {
            return downloadHls(url, target);
        }
        HttpURLConnection connection = null;
        InputStream input = null;
        OutputStream output = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(20000);
            connection.setRequestMethod("GET");
            connection.setInstanceFollowRedirects(true);
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                Log.i(SAVE_TAG, "download http " + code + " for " + url);
                return false;
            }
            input = connection.getInputStream();
            output = new FileOutputStream(target);
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            output.flush();
            Log.i(SAVE_TAG, "download ok bytes=" + target.length());
            return true;
        } catch (Throwable error) {
            reportError(error);
            return false;
        } finally {
            closeQuietly(output);
            closeQuietly(input);
            if (connection != null) {
                try {
                    connection.disconnect();
                } catch (Throwable ignored) {
                    // nothing to do
                }
            }
        }
    }

    private static boolean downloadHls(String playlistUrl, File target) {
        OutputStream output = null;
        try {
            String playlist = readUrl(playlistUrl);
            output = new FileOutputStream(target);
            int parts = 0;
            double totalSeconds = 0;
            String[] lines = playlist.split("\\r?\\n");
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i] == null ? "" : lines[i].trim();
                if (line.startsWith("#EXTINF:")) {
                    try {
                        String seconds = line.substring(8).trim();
                        int comma = seconds.indexOf(',');
                        if (comma > 0) {
                            seconds = seconds.substring(0, comma);
                        }
                        totalSeconds += Double.parseDouble(seconds.trim());
                    } catch (Throwable ignored) {
                        // nothing to do
                    }
                }
                String part = null;
                if (line.startsWith("#EXT-X-MAP:")) {
                    part = attribute(line, "URI=");
                } else if (line.length() > 0 && !line.startsWith("#")) {
                    part = line;
                }
                if (part == null || part.length() == 0) {
                    continue;
                }
                String resolved = new URL(new URL(playlistUrl), part).toString();
                appendUrl(resolved, output);
                parts++;
            }
            output.flush();
            closeQuietly(output);
            output = null;
            fixDurationHeader(target, (long) (totalSeconds * 1000L));
            Log.i(SAVE_TAG, "HLS parts=" + parts + " bytes=" + target.length());
            return parts > 0 && target.length() > 0;
        } catch (Throwable error) {
            reportError(error);
            return false;
        } finally {
            closeQuietly(output);
        }
    }

    private static void fixDurationHeader(File file, long durationMs) {
        java.io.RandomAccessFile raf = null;
        try {
            raf = new java.io.RandomAccessFile(file, "rw");
            long length = raf.length();
            int limit = (int) Math.min(4096L, length);
            if (limit < 8) {
                return;
            }
            byte[] head = new byte[limit];
            raf.readFully(head);
            int patched = 0;

            // MP3: drop a leading ID3 block up to the first MP3 frame sync.
            if (head[0] == 0x49 && head[1] == 0x44 && head[2] == 0x33) {
                int sync = -1;
                for (int i = 0; i + 1 < limit; i++) {
                    if ((head[i] & 0xFF) == 0xFF
                            && ((head[i + 1] & 0xFF) == 0xFB || (head[i + 1] & 0xFF) == 0xF3)) {
                        sync = i;
                        break;
                    }
                }
                if (sync > 0) {
                    byte[] buffer = new byte[65536];
                    long from = sync;
                    long to = 0;
                    while (from < length) {
                        raf.seek(from);
                        int read = raf.read(buffer, 0, (int) Math.min(buffer.length, length - from));
                        if (read <= 0) {
                            break;
                        }
                        raf.seek(to);
                        raf.write(buffer, 0, read);
                        from += read;
                        to += read;
                    }
                    raf.setLength(to);
                    length = to;
                    limit = (int) Math.min(4096L, length);
                    head = new byte[limit];
                    raf.seek(0);
                    raf.readFully(head);
                    patched++;
                }
            }

            String headText = new String(head, "ISO-8859-1");

            // MP3: zero Xing / Info duration headers left by the first chunk.
            int searchFrom = 0;
            while (searchFrom + 4 <= limit) {
                int xing = headText.indexOf("Xing", searchFrom);
                int info = headText.indexOf("Info", searchFrom);
                int hit;
                if (xing < 0) {
                    hit = info;
                } else if (info < 0) {
                    hit = xing;
                } else {
                    hit = Math.min(xing, info);
                }
                if (hit < 0 || hit + 4 > limit) {
                    break;
                }
                raf.seek(hit);
                raf.write(new byte[]{0, 0, 0, 0});
                searchFrom = hit + 4;
                patched++;
            }

            if (durationMs > 0) {
                // fMP4 HLS: the first sidx box advertises only one ~10 s segment.
                int sidx = headText.indexOf("sidx");
                if (sidx >= 4 && sidx + 48 <= limit) {
                    int declared = ((head[sidx - 4] & 0xFF) << 24)
                            | ((head[sidx - 3] & 0xFF) << 16)
                            | ((head[sidx - 2] & 0xFF) << 8)
                            | (head[sidx - 1] & 0xFF);
                    if (declared >= 8 && declared <= length) {
                        int version = head[sidx + 4] & 0xFF;
                        int timescale = ((head[sidx + 12] & 0xFF) << 24)
                                | ((head[sidx + 13] & 0xFF) << 16)
                                | ((head[sidx + 14] & 0xFF) << 8)
                                | (head[sidx + 15] & 0xFF);
                        int refCount = version == 1
                                ? ((head[sidx + 34] & 0xFF) << 8) | (head[sidx + 35] & 0xFF)
                                : ((head[sidx + 26] & 0xFF) << 8) | (head[sidx + 27] & 0xFF);
                        int durationAt = version == 1 ? sidx + 40 : sidx + 32;
                        if (timescale > 0 && refCount > 0 && durationAt + 4 <= limit) {
                            long scaled = durationMs * timescale / 1000L;
                            if (scaled > Integer.MAX_VALUE) {
                                scaled = Integer.MAX_VALUE;
                            }
                            int value = (int) scaled;
                            raf.seek(durationAt);
                            raf.write(new byte[]{(byte) (value >>> 24), (byte) (value >>> 16),
                                    (byte) (value >>> 8), (byte) value});
                            patched++;
                        }
                    }
                }

                // Init-segment movie / track / media durations are placeholders.
                long movieScale = 1000L;
                String[] boxes = {"mvhd", "tkhd", "mdhd"};
                for (int b = 0; b < boxes.length; b++) {
                    int at = headText.indexOf(boxes[b]);
                    if (at < 0 || at + 28 > limit) {
                        continue;
                    }
                    int durationAt = boxes[b].equals("tkhd") ? at + 24 : at + 20;
                    if ((head[at + 4] & 0xFF) != 0) {
                        continue;
                    }
                    long scale = movieScale;
                    if (!boxes[b].equals("tkhd")) {
                        scale = ((long) (head[at + 16] & 0xFF) << 24)
                                | ((long) (head[at + 17] & 0xFF) << 16)
                                | ((long) (head[at + 18] & 0xFF) << 8)
                                | (long) (head[at + 19] & 0xFF);
                        if (scale <= 0) {
                            continue;
                        }
                        if (boxes[b].equals("mvhd")) {
                            movieScale = scale;
                        }
                    }
                    long scaled = durationMs * scale / 1000L;
                    if (scaled > Integer.MAX_VALUE) {
                        scaled = Integer.MAX_VALUE;
                    }
                    int value = (int) scaled;
                    raf.seek(durationAt);
                    raf.write(new byte[]{(byte) (value >>> 24), (byte) (value >>> 16),
                            (byte) (value >>> 8), (byte) value});
                    patched++;
                }
            }
            if (patched > 0) {
                Log.i(SAVE_TAG, "duration header patched=" + patched + " ms=" + durationMs);
            }
        } catch (Throwable error) {
            reportError(error);
        } finally {
            closeQuietly(raf);
        }
    }

    private static String readUrl(String url) throws Exception {
        HttpURLConnection connection = null;
        InputStream input = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(20000);
            connection.setRequestMethod("GET");
            connection.setInstanceFollowRedirects(true);
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code + " for " + url);
            }
            input = connection.getInputStream();
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int read;
            while ((read = input.read(chunk)) != -1) {
                buffer.write(chunk, 0, read);
            }
            return new String(buffer.toByteArray(), "UTF-8");
        } finally {
            closeQuietly(input);
            if (connection != null) {
                try {
                    connection.disconnect();
                } catch (Throwable ignored) {
                    // nothing to do
                }
            }
        }
    }

    private static void appendUrl(String url, OutputStream output) throws Exception {
        HttpURLConnection connection = null;
        InputStream input = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(20000);
            connection.setRequestMethod("GET");
            connection.setInstanceFollowRedirects(true);
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code + " for " + url);
            }
            input = connection.getInputStream();
            byte[] chunk = new byte[8192];
            int read;
            while ((read = input.read(chunk)) != -1) {
                output.write(chunk, 0, read);
            }
        } finally {
            closeQuietly(input);
            if (connection != null) {
                try {
                    connection.disconnect();
                } catch (Throwable ignored) {
                    // nothing to do
                }
            }
        }
    }

    private static String attribute(String line, String key) {
        int at = line.indexOf(key);
        if (at < 0) {
            return null;
        }
        int start = at + key.length();
        if (start < line.length() && line.charAt(start) == '"') {
            start++;
        }
        int end = start;
        while (end < line.length() && line.charAt(end) != '"' && line.charAt(end) != ',') {
            end++;
        }
        return line.substring(start, end);
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (Throwable ignored) {
            // nothing to do
        }
    }

    private static void copyToFile(File source, OutputStream target) throws Exception {
        InputStream input = null;
        try {
            input = new FileInputStream(source);
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                target.write(buffer, 0, read);
            }
            target.flush();
        } finally {
            closeQuietly(input);
        }
    }

    public static void doSaveToDownloads(Context context) {
        rememberContext(context);
        if (context == null) {
            return;
        }
        String errors = null;
        try {
            TrackTracker.resolveActiveTrack(context);
            refreshMetaFromApi();
            if (!TrackTracker.hasTrackData()) {
                return;
            }
            String url = resolveDownloadUrl();
            if (url == null || url.length() == 0) {
                return;
            }
            File cacheDir = new File(context.getCacheDir(), "dicorad_export");
            if (!cacheDir.exists()) {
                cacheDir.mkdirs();
            }
            String fileName = buildFileName();
            File cached = new File(cacheDir, fileName);
            if (!download(url, cached)) {
                return;
            }

            if (Build.VERSION.SDK_INT >= 29) {
                ContentResolver resolver = context.getContentResolver();
                OutputStream stream = null;
                try {
                    ContentValues values = new ContentValues();
                    values.put("_display_name", fileName);
                    values.put("mime_type", "audio/mpeg");
                    values.put("relative_path", "Download/SoundCloud_Mod");
                    values.put("is_pending", Integer.valueOf(1));
                    Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) {
                        errors = appendError(errors, "M1: insert returned null");
                    } else {
                        stream = resolver.openOutputStream(uri);
                        copyToFile(cached, stream);
                        closeQuietly(stream);
                        stream = null;
                        ContentValues done = new ContentValues();
                        done.put("is_pending", Integer.valueOf(0));
                        resolver.update(uri, done, null, null);
                        return;
                    }
                } catch (Throwable error) {
                    reportError(error);
                    errors = appendError(errors, errorText("M1", error));
                } finally {
                    closeQuietly(stream);
                }

                stream = null;
                try {
                    ContentValues values = new ContentValues();
                    values.put("_display_name", fileName);
                    values.put("mime_type", "audio/mpeg");
                    Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) {
                        errors = appendError(errors, "M2: insert returned null");
                    } else {
                        stream = resolver.openOutputStream(uri);
                        copyToFile(cached, stream);
                        closeQuietly(stream);
                        stream = null;
                        return;
                    }
                } catch (Throwable error) {
                    reportError(error);
                    errors = appendError(errors, errorText("M2", error));
                } finally {
                    closeQuietly(stream);
                }
            }

            try {
                File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                File folder = new File(downloads, "SoundCloud_Mod");
                if (!folder.exists()) {
                    folder.mkdirs();
                }
                File target = new File(folder, fileName);
                FileOutputStream stream = new FileOutputStream(target);
                try {
                    copyToFile(cached, stream);
                } finally {
                    closeQuietly(stream);
                }
                MediaScannerConnection.scanFile(context,
                        new String[]{target.getAbsolutePath()},
                        new String[]{"audio/mpeg"}, null);
            } catch (Throwable error) {
                reportError(error);
                errors = appendError(errors, errorText("M3", error));
                reportSaveError(context, errors, error);
            }
        } catch (Throwable error) {
            reportError(context, error);
            try {
                reportSaveError(context, appendError(errors, errorText("ERR", error)), error);
            } catch (Throwable ignored) {
                reportError(ignored);
            }
        }
    }

    private static String appendError(String previous, String next) {
        if (previous == null || previous.length() == 0) {
            return next;
        }
        return previous + " | " + next;
    }

    private static String errorText(String prefix, Throwable error) {
        String message = null;
        try {
            message = error.getMessage();
        } catch (Throwable ignored) {
            // nothing to do
        }
        String type = null;
        try {
            type = error.getClass().getSimpleName();
        } catch (Throwable ignored) {
            // nothing to do
        }
        return prefix + ": " + type + ": " + message;
    }

    public static void shareFile(Context context, File file, String displayName) {
        rememberContext(context);
        if (context == null || file == null) {
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(context, AUTHORITY, file);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("audio/mpeg");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.putExtra(Intent.EXTRA_TEXT, displayName);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);

            PackageManager manager = context.getPackageManager();
            if (tryStartTelegramOrChooser(context, manager, send, TELEGRAM)) {
                return;
            }
            if (tryStart(context, manager, send, "org.thunderdog.challegram")) {
                return;
            }
            if (tryStart(context, manager, send, "nekox.messenger")) {
                return;
            }
            Intent chooser = Intent.createChooser(send, "Отправить в Telegram");
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(chooser);
        } catch (Throwable error) {
            reportError(context, error);
        }
    }

    public static boolean tryStartTelegramOrChooser(Context context, PackageManager manager,
                                                    Intent intent, String packageName) {
        try {
            manager.getPackageInfo(packageName, 0);
            Intent direct = new Intent(intent);
            direct.setPackage(packageName);
            direct.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(direct);
            return true;
        } catch (Throwable directError) {
            Log.i(TAG, "Direct Telegram start failed: " + directError);
        }
        try {
            Intent chooser = Intent.createChooser(intent, "Отправить в Telegram");
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(chooser);
            return true;
        } catch (Throwable chooserError) {
            reportError(context, chooserError);
            return false;
        }
    }

    public static boolean tryStart(Context context, PackageManager manager,
                                   Intent intent, String packageName) {
        boolean result = false;
        try {
            manager.getPackageInfo(packageName, 0);
            Intent direct = new Intent(intent);
            direct.setPackage(packageName);
            direct.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(direct);
            result = true;
        } catch (Throwable error) {
            Log.i(TAG, "Start " + packageName + " failed: " + error);
        }
        return result;
    }

    public static void showToast(Context context, String message) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
    }

    public static void showNoDataToast(Context context) {
        // Intentionally silent: no user-facing technical notifications.
    }

    public static void reportError(Context context, Throwable error) {
        reportError(error);
    }

    public static void reportError(Throwable error) {
        if (error == null) {
            return;
        }
        try {
            Log.e(TAG, "Export error", error);
        } catch (Throwable ignored) {
            // nothing to do
        }
    }

    public static void reportSaveError(Context context, String message, Throwable error) {
        rememberContext(context);
        if (context == null) {
            return;
        }
        String text = message;
        try {
            StringBuilder builder = new StringBuilder();
            if (message != null) {
                builder.append(message);
            }
            if (error != null) {
                builder.append('\n');
                builder.append(error.getClass().getName());
                builder.append(": ");
                builder.append(error.getMessage());
                try {
                    builder.append('\n');
                    builder.append(Log.getStackTraceString(error));
                } catch (Throwable ignored) {
                    // nothing to do
                }
            }
            text = builder.toString();
        } catch (Throwable ignored) {
            if (text == null) {
                text = "ERR: unknown";
            }
        }
        try {
            Object service = context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (service instanceof ClipboardManager) {
                ClipboardManager clipboard = (ClipboardManager) service;
                clipboard.setPrimaryClip(ClipData.newPlainText("DicoradErr", text));
            }
        } catch (Throwable ignored) {
            // nothing to do
        }
        try {
            Log.e(SAVE_TAG, text);
        } catch (Throwable ignored) {
            // nothing to do
        }
    }

    static final class ExportTask implements Runnable {
        private final Context context;

        ExportTask(Context context) {
            this.context = context;
        }

        @Override
        public void run() {
            doExport(context);
        }
    }

    static final class SaveTask implements Runnable {
        private final Context context;

        SaveTask(Context context) {
            this.context = context;
        }

        @Override
        public void run() {
            doSaveToDownloads(context);
        }
    }

}
