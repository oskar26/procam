package dev.procam.proto;

import android.content.Context;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

import java.util.Locale;

/**
 * Display-ready metadata for the gallery info panel of a recorded video.
 *
 * <p>Every field is an empty string when the corresponding value could not be read. {@link #load}
 * never throws and may be called from a background thread.
 */
final class VideoInfo {
    /** e.g. "3840 × 2160". */
    final String resolution;
    /** e.g. "HEVC · 10-bit" or "H.264 · 8-bit". */
    final String codec;
    /** e.g. "24 fps" or "29.97 fps". */
    final String frameRate;
    /** e.g. "99.5 Mbps". */
    final String bitrate;
    /** e.g. "0°" or "90°". */
    final String rotation;
    /** e.g. "MP4" or "MOV". */
    final String container;
    /** e.g. "PQ (HDR10) · Rec.2020 · 10-bit". */
    final String color;

    private VideoInfo(String resolution, String codec, String frameRate, String bitrate,
                      String rotation, String container, String color) {
        this.resolution = resolution;
        this.codec = codec;
        this.frameRate = frameRate;
        this.bitrate = bitrate;
        this.rotation = rotation;
        this.container = container;
        this.color = color;
    }

    /**
     * Reads metadata from a video.
     *
     * @param context context used to open the content URI
     * @param uri     video to inspect
     * @param mime    MIME type reported by MediaStore, or {@code null}
     * @return metadata with empty fields for values that are unavailable
     */
    static VideoInfo load(Context context, Uri uri, String mime) {
        int trackWidth = 0;
        int trackHeight = 0;
        int trackBitrate = 0;
        float trackFrameRate = 0f;
        int profile = -1;
        int colorTransfer = -1;
        int colorStandard = -1;
        String trackMime = "";

        if (context != null && uri != null) {
            MediaExtractor extractor = new MediaExtractor();
            try {
                extractor.setDataSource(context, uri, null);
                int videoTrack = -1;
                for (int i = 0; i < extractor.getTrackCount(); i++) {
                    MediaFormat format = extractor.getTrackFormat(i);
                    String trackType = format == null
                            ? "" : stringValue(format, MediaFormat.KEY_MIME);
                    if (trackType.startsWith("video/")) {
                        videoTrack = i;
                        trackMime = trackType;
                        break;
                    }
                }
                if (videoTrack >= 0) {
                    MediaFormat format = extractor.getTrackFormat(videoTrack);
                    if (format != null) {
                        trackWidth = intValue(format, MediaFormat.KEY_WIDTH, 0);
                        trackHeight = intValue(format, MediaFormat.KEY_HEIGHT, 0);
                        trackBitrate = intValue(format, MediaFormat.KEY_BIT_RATE, 0);
                        trackFrameRate = floatValue(format, MediaFormat.KEY_FRAME_RATE, 0f);
                        profile = intValue(format, MediaFormat.KEY_PROFILE, -1);
                        colorTransfer = intValue(format, MediaFormat.KEY_COLOR_TRANSFER, -1);
                        colorStandard = intValue(format, MediaFormat.KEY_COLOR_STANDARD, -1);
                    }
                }
            } catch (Exception ignored) {
                // Use whatever MediaMetadataRetriever can still provide.
            } finally {
                try {
                    extractor.release();
                } catch (Exception ignored) {
                }
            }
        }

        int retrieverWidth = 0;
        int retrieverHeight = 0;
        int retrieverBitrate = 0;
        int retrieverRotation = -1;
        String captureFrameRate = "";
        String retrieverMime = "";

        if (context != null && uri != null) {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(context, uri);
                retrieverWidth = metadataInt(retriever,
                        MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
                retrieverHeight = metadataInt(retriever,
                        MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                retrieverBitrate = metadataInt(retriever,
                        MediaMetadataRetriever.METADATA_KEY_BITRATE);
                retrieverRotation = metadataInt(retriever,
                        MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
                captureFrameRate = metadata(retriever,
                        MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE);
                retrieverMime = metadata(retriever,
                        MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
            } catch (Exception ignored) {
            } finally {
                try {
                    retriever.release();
                } catch (Exception ignored) {
                }
            }
        }

        if (trackMime.isEmpty()) {
            trackMime = retrieverMime;
        }

        int width = trackWidth > 0 ? trackWidth : retrieverWidth;
        int height = trackHeight > 0 ? trackHeight : retrieverHeight;
        String resolution = width > 0 && height > 0 ? width + " × " + height : "";

        boolean hevc = isHevc(trackMime);
        // Main10 is profile 2, Main10HDR10 is 0x1000; any profile from Main10 up is 10-bit.
        boolean tenBit = hevc && (profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10
                || profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10
                || profile >= 2);
        String codec;
        if (hevc) {
            codec = tenBit ? "HEVC · 10-bit" : "HEVC · 8-bit";
        } else if (isAvc(trackMime)) {
            codec = "H.264 · 8-bit";
        } else {
            codec = "";
        }

        // The container's nominal track rate is what the camera was set to (24), while the
        // capture metadata can report a perceptual average (23.0). Prefer the nominal value.
        float fps = sanitizeFrameRate(trackFrameRate);
        if (fps == 0f) {
            fps = sanitizeFrameRate(parseFloat(captureFrameRate));
        }

        int bitsPerSecond = trackBitrate > 0 ? trackBitrate : retrieverBitrate;

        return new VideoInfo(
                resolution,
                codec,
                formatFrameRate(fps),
                formatBitrate(bitsPerSecond),
                formatRotation(retrieverRotation),
                containerFromMime(mime),
                colorLabel(colorTransfer, colorStandard, tenBit));
    }

    private static String metadata(MediaMetadataRetriever retriever, int key) {
        try {
            String value = retriever.extractMetadata(key);
            return value == null ? "" : value.trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static int metadataInt(MediaMetadataRetriever retriever, int key) {
        return parseInt(metadata(retriever, key));
    }

    private static int parseInt(String value) {
        if (value == null || value.isEmpty()) {
            return -1;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static float parseFloat(String value) {
        if (value == null || value.isEmpty()) {
            return 0f;
        }
        try {
            return Float.parseFloat(value.trim());
        } catch (NumberFormatException e) {
            return 0f;
        }
    }

    private static int intValue(MediaFormat format, String key, int fallback) {
        try {
            Number value = format.getNumber(key);
            return value == null ? fallback : value.intValue();
        } catch (Exception e) {
            return fallback;
        }
    }

    private static float floatValue(MediaFormat format, String key, float fallback) {
        try {
            Number value = format.getNumber(key);
            return value == null ? fallback : value.floatValue();
        } catch (Exception e) {
            return fallback;
        }
    }

    private static String stringValue(MediaFormat format, String key) {
        try {
            String value = format.getString(key);
            return value == null ? "" : value.trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static float sanitizeFrameRate(float fps) {
        return fps >= 1f && fps <= 240f ? fps : 0f;
    }

    private static String formatFrameRate(float fps) {
        if (fps <= 0f) {
            return "";
        }
        String value = String.format(Locale.US, "%.3f", fps);
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '0') {
            end--;
        }
        if (end > 0 && value.charAt(end - 1) == '.') {
            end--;
        }
        return value.substring(0, end) + " fps";
    }

    private static String formatBitrate(int bitsPerSecond) {
        if (bitsPerSecond <= 0) {
            return "";
        }
        double mbps = bitsPerSecond / 1_000_000.0;
        if (mbps < 100.0) {
            return String.format(Locale.US, "%.1f Mbps", mbps);
        }
        return String.format(Locale.US, "%.0f Mbps", mbps);
    }

    private static String formatRotation(int degrees) {
        if (degrees < 0) {
            return "";
        }
        int normalized = ((degrees % 360) + 360) % 360;
        return normalized + "°";
    }

    private static String containerFromMime(String mime) {
        if (mime == null) {
            return "";
        }
        String normalized = mime.trim().toLowerCase(Locale.US);
        int parameter = normalized.indexOf(';');
        if (parameter >= 0) {
            normalized = normalized.substring(0, parameter).trim();
        }
        if (normalized.equals("video/mp4")) {
            return "MP4";
        }
        if (normalized.equals("video/quicktime")) {
            return "MOV";
        }
        int slash = normalized.indexOf('/');
        if (slash < 0 || slash == normalized.length() - 1) {
            return "";
        }
        return normalized.substring(slash + 1).toUpperCase(Locale.US);
    }

    private static boolean isHevc(String mime) {
        if (mime == null) {
            return false;
        }
        String normalized = mime.toLowerCase(Locale.US);
        return normalized.contains("hevc") || normalized.contains("h265")
                || normalized.contains("hvc1") || normalized.contains("hev1");
    }

    private static boolean isAvc(String mime) {
        if (mime == null) {
            return false;
        }
        String normalized = mime.toLowerCase(Locale.US);
        return normalized.contains("avc") || normalized.contains("h264");
    }

    /**
     * Maps the transfer characteristics and colour primaries reported by MediaExtractor to a
     * short label, adding the bit depth when known.
     */
    private static String colorLabel(int transfer, int standard, boolean tenBit) {
        StringBuilder label = new StringBuilder();
        switch (transfer) {
            case 1:
                label.append("SDR");
                break;
            case 3:
                label.append("SMPTE 170M");
                break;
            case 6:
                // MediaFormat uses 6 for PQ; keep BT.709 for non-HDR streams.
                label.append(tenBit ? "PQ (HDR10)" : "BT.709");
                break;
            case 7:
                // MediaFormat uses 7 for HLG; keep SMPTE 240M for non-HDR streams.
                label.append(tenBit ? "HLG" : "SMPTE 240M");
                break;
            case 16:
                label.append("PQ (HDR10)");
                break;
            case 18:
                label.append("HLG");
                break;
            default:
                // 2 is unidentified; other values are not worth showing.
                break;
        }

        String gamut;
        switch (standard) {
            case 1:
                gamut = "Rec.709";
                break;
            case 2:
                gamut = "BT.601";
                break;
            case 4:
            case 6:
                // 4 is the requested BT.2020 value; 6 is MediaFormat's BT.2020 constant.
                gamut = "Rec.2020";
                break;
            default:
                gamut = "";
                break;
        }
        if (!gamut.isEmpty()) {
            if (label.length() > 0) {
                label.append(" · ");
            }
            label.append(gamut);
        }

        if (tenBit && label.length() > 0) {
            label.append(" · 10-bit");
        }
        return label.toString();
    }
}
