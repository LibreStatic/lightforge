package com.librestatic.lightforge.feature.viewer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** HEVC needs a different configuration record and sample header from AVC. */
public final class AssistedMp4 {
    private AssistedMp4() {}

    public static boolean candidate(Mp4Repair.Source input) throws IOException {
        Hevc track = hevc(input);
        return track != null ? track.config == null : Mp4Repair.candidate(input);
    }

    public static Mp4Repair.Source repair(Mp4Repair.Source input, Mp4Repair.Source reference) throws IOException {
        Hevc track = hevc(input);
        if (track == null) return Mp4Repair.repair(input, reference);
        Hevc donor = hevc(reference);
        if (track.config != null || donor == null || donor.config == null ||
                track.width != donor.width || track.height != donor.height) throw new IOException("HEVC mismatch");
        // Keep the existing sample offsets, timing, audio and rotation. Never import donor SEI.
        int length = 8 + donor.config.length;
        int spare = (int)track.box.size - length;
        if (spare < 0 || (spare > 0 && spare < 8)) throw new IOException("HEVC record does not fit");
        byte[] replacement = new byte[(int)track.box.size];
        ByteBuffer patch = ByteBuffer.wrap(replacement);
        patch.putInt(length).putInt(0x68766343).put(donor.config);
        if (spare > 0) patch.putInt(spare).putInt(0x66726565);
        return new Mp4Repair.Source() {
            public long size() { return input.size(); }
            public void read(long at, byte[] dst, int off, int n) throws IOException {
                input.read(at, dst, off, n);
                long from = Math.max(at, track.box.at);
                long to = Math.min(at + n, track.box.end());
                if (from < to) System.arraycopy(replacement, (int)(from - track.box.at),
                        dst, off + (int)(from - at), (int)(to - from));
            }
        };
    }

    private static final class Box {
        final long at;
        final long size;
        Box(long at, long size) { this.at = at; this.size = size; }
        long end() { return at + size; }
    }

    private static final class Hevc {
        final int width, height;
        final Box box;
        final byte[] config;
        Hevc(int width, int height, Box box, byte[] config) {
            this.width = width; this.height = height; this.box = box; this.config = config;
        }
    }

    private static ByteBuffer bytes(Mp4Repair.Source s, long pos, int n) throws IOException {
        byte[] a = new byte[n];
        s.read(pos, a, 0, n);
        return ByteBuffer.wrap(a);
    }

    private static Box find(Mp4Repair.Source s, long at, long end, String type) throws IOException {
        for (int count = 0; count < 256 && at <= end - 8; count++) {
            ByteBuffer header = bytes(s, at, 8);
            long n = Integer.toUnsignedLong(header.getInt());
            if (n == 1 && at <= end - 16) {
                n = bytes(s, at + 8, 8).getLong();
                if (n < 16) return null;
            } else if (n == 0) {
                n = end - at;
            }
            if (n < 8 || n > end - at) return null;
            if (type.equals(new String(header.array(), 4, 4, StandardCharsets.US_ASCII))) {
                return new Box(at, n);
            }
            at += n;
        }
        return null;
    }

    private static Hevc hevc(Mp4Repair.Source s) throws IOException {
        if (find(s, 0, Math.min(s.size(), 4096L), "ftyp") == null) return null;
        Box movie = find(s, 0, s.size(), "moov");
        if (movie == null) return null;
        long next = movie.at + 8;
        for (int i = 0; i < 16; i++) {
            Box track = find(s, next, movie.end(), "trak");
            if (track == null) break;
            next = track.end();
            Box table = track;
            for (String type : new String[]{"mdia", "minf", "stbl"}) {
                table = find(s, table.at + 8, table.end(), type);
                if (table == null) break;
            }
            if (table == null) continue;
            Box desc = find(s, table.at + 8, table.end(), "stsd");
            if (desc == null) continue;
            Box video = find(s, desc.at + 16, desc.end(), "hev1");
            if (video == null) video = find(s, desc.at + 16, desc.end(), "hvc1");
            if (video == null) continue;
            Box config = find(s, video.at + 86, video.end(), "hvcC");
            Box offsets = find(s, table.at + 8, table.end(), "stco");
            Box data = find(s, 0, s.size(), "mdat");
            if (config == null || config.size < 31 || config.size > 65536 || data == null) return null;
            long first;
            if (offsets != null && offsets.size >= 20) {
                first = Integer.toUnsignedLong(bytes(s, offsets.at + 16, 4).getInt());
            } else {
                offsets = find(s, table.at + 8, table.end(), "co64");
                if (offsets == null || offsets.size < 24) return null;
                first = bytes(s, offsets.at + 16, 8).getLong();
            }
            if (first < data.at + 8 || first > data.end() - 6) return null;
            ByteBuffer nal = bytes(s, first, 6);
            int length = nal.getInt();
            int header = Short.toUnsignedInt(nal.getShort());
            int type = header >> 9 & 63;
            if (length < 3 || length > data.end() - first - 4 || (header & 0x8007) != 1 ||
                    !(type >= 16 && type <= 21 || type >= 32 && type <= 35 || type == 39)) return null;
            ByteBuffer dimensions = bytes(s, video.at + 32, 4);
            int width = Short.toUnsignedInt(dimensions.getShort());
            int height = Short.toUnsignedInt(dimensions.getShort());
            if (width == 0 || height == 0) return null;
            return new Hevc(width, height, config, parameterSets(bytes(s, config.at + 8, (int)config.size - 8)));
        }
        return null;
    }

    private static byte[] parameterSets(ByteBuffer b) {
        if (b.get(0) != 1 || (b.get(21) & 3) != 3) return null;
        int arrays = b.get(22) & 255;
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        result.write(b.array(), 0, 22);
        result.write(3);
        b.position(23);
        int mask = 0;
        for (int i = 0; i < arrays; i++) {
            if (b.remaining() < 3) return null;
            int start = b.position();
            int type = b.get() & 63;
            int count = Short.toUnsignedInt(b.getShort());
            if (count == 0) return null;
            for (int j = 0; j < count; j++) {
                if (b.remaining() < 2) return null;
                int size = Short.toUnsignedInt(b.getShort());
                if (size < 3 || size > b.remaining() || ((b.get(b.position()) >> 1) & 63) != type) return null;
                b.position(b.position() + size);
            }
            if (type >= 32 && type <= 34) {
                int bit = 1 << (type - 32);
                if ((mask & bit) != 0) return null;
                mask |= bit;
                result.write(b.array(), start, b.position() - start);
            }
        }
        return mask == 7 ? result.toByteArray() : null;
    }
}
