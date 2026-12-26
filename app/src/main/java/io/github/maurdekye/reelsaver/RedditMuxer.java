package io.github.maurdekye.reelsaver;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.Closeable;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.util.function.Consumer;

/** Copy compressed samples in timestamp order, without re-encoding. */
final class RedditMuxer {
    static void save(Reddit.Tracks tracks, File cache, FileDescriptor output,
                     Consumer<String> status) throws IOException {
        try (Track video = new Track(cache);
             Track audio = new Track(cache)) {
            status.accept("Downloading Reddit video\u2026");
            video.download(tracks.video, "video/");
            if (tracks.audio != null) {
                status.accept("Downloading audio\u2026");
                audio.download(tracks.audio, "audio/");
            }

            status.accept("Saving MP4\u2026");
            MediaMuxer muxer = new MediaMuxer(output, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            try {
                video.index = muxer.addTrack(video.format);
                if (audio.format != null) audio.index = muxer.addTrack(audio.format);
                muxer.start();
                ByteBuffer buffer = ByteBuffer.allocateDirect(256 * 1024);
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                while (video.hasSample() || audio.hasSample()) {
                    Track next = video.time() <= audio.time() ? video : audio;
                    long size = next.input.getSampleSize();
                    if (size <= 0 || size > 32 * 1024 * 1024) throw new IOException("Invalid media sample.");
                    if (size > buffer.capacity()) buffer = ByteBuffer.allocateDirect((int) size);
                    buffer.clear();
                    int read = next.input.readSampleData(buffer, 0);
                    if (read != size) throw new IOException("Incomplete media sample.");
                    int flags = (next.input.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                            ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                    info.set(0, read, Math.max(0, next.input.getSampleTime()), flags);
                    muxer.writeSampleData(next.index, buffer, info);
                    next.input.advance();
                }
                muxer.stop();
            } finally {
                muxer.release();
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new IOException("Android couldn't combine these Reddit video tracks.", e);
        }
    }

    private static final class Track implements Closeable {
        final File file;
        final MediaExtractor input = new MediaExtractor();
        MediaFormat format;
        int index;

        Track(File cache) throws IOException {
            file = File.createTempFile("reddit-", ".mp4", cache);
        }

        void download(URI url, String type) throws IOException {
            try (FileOutputStream out = new FileOutputStream(file)) {
                Reddit.fetch(url, out, Long.MAX_VALUE);
            }
            input.setDataSource(file.getAbsolutePath());
            for (int i = 0; i < input.getTrackCount(); i++) {
                MediaFormat candidate = input.getTrackFormat(i);
                String mime = candidate.getString(MediaFormat.KEY_MIME);
                if (mime == null || !mime.startsWith(type)) continue;
                input.selectTrack(i);
                format = candidate;
                if (hasSample()) return;
                break;
            }
            throw new IOException("Reddit returned an empty or unsupported track.");
        }

        boolean hasSample() {
            return format != null && input.getSampleTrackIndex() >= 0;
        }

        long time() {
            return hasSample() ? input.getSampleTime() : Long.MAX_VALUE;
        }

        @Override public void close() {
            input.release();
            file.delete();
        }
    }

    private RedditMuxer() {}
}
