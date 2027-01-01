package com.librestatic.lightforge.feature.viewer;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/*
 * Rebuilds the parts of an AVC (H.264) MP4 that a player needs, without touching the original file.
 *
 * <p>Two kinds of damage are handled. When the index is intact but the decoder configuration was wiped, only that
 * configuration is replaced and every table of the damaged file is kept. When the index is missing or cut short, the
 * video samples are located again inside the media data and new tables are written for them. Audio is not recovered in
 * the second case.
 *
 * <p>The reference video only provides decoder parameter sets and, when the damaged file has none left, the frame rate.
 * Failures of the supplied {@link Source}, including a cancellation, are always passed on to the caller.
 */
public final class Mp4Repair {
    /* Random access bytes. {@code read} fills the whole range or throws. */
    public interface Source {
        long size();

        /* True when the original timing tables were lost and only pictures were recovered. */
        default boolean videoOnly() { return false; }

        void read(long position, byte[] dest, int offset, int length) throws IOException;
    }

    private static final int MAX_MOOV = 32 << 20;
    private static final int MAX_NAL = (8 << 20) - 1;
    private static final int MAX_SAMPLES = 1_000_000;
    private static final int MAX_BOXES = 4096;
    private static final int HEADER_BYTES = 1024;
    private static final long CANDIDATE_WINDOW = 16L << 20;
    private static final int CHECKED_SAMPLES = 96;
    private static final int HIDDEN_WINDOW = 128 << 10;

    private static final int FTYP = 0x66747970;
    private static final int MOOV = 0x6d6f6f76;
    private static final int MOOF = 0x6d6f6f66;
    private static final int MDAT = 0x6d646174;
    private static final int FREE = 0x66726565;
    private static final int MVHD = 0x6d766864;
    private static final int TRAK = 0x7472616b;
    private static final int TKHD = 0x746b6864;
    private static final int MDIA = 0x6d646961;
    private static final int MDHD = 0x6d646864;
    private static final int HDLR = 0x68646c72;
    private static final int VIDE = 0x76696465;
    private static final int MINF = 0x6d696e66;
    private static final int STBL = 0x7374626c;
    private static final int STSD = 0x73747364;
    private static final int STTS = 0x73747473;
    private static final int STSZ = 0x7374737a;
    private static final int STSC = 0x73747363;
    private static final int STCO = 0x7374636f;
    private static final int CO64 = 0x636f3634;
    private static final int AVC1 = 0x61766331;
    private static final int AVC3 = 0x61766333;
    private static final int AVCC = 0x61766343;

    private Mp4Repair() {}

    /* The content cannot be repaired. Kept apart from read failures, which must never be swallowed. */
    private static final class Unrepairable extends IOException {
        private static final long serialVersionUID = 1L;

        Unrepairable(String message) {
            super(message);
        }
    }

    /* Whether the file shows one of the supported kinds of damage and holds AVC video. */
    public static boolean candidate(Source damaged) throws IOException {
        try {
            Layout layout = Layout.read(damaged);
            Movie movie = layout.movie;
            if (movie != null) {
                return movie.brokenAvc != null && looksLikeAvc(damaged, movie);
            }
            return !layout.fragmented && !layout.media.isEmpty() && mediaHoldsAvc(damaged, layout.media);
        } catch (Unrepairable e) {
            return false;
        }
    }

    /*
     * Returns a seekable view of the repaired video. The reference must come from the same camera and settings; it may be
     * null only when the damaged file carries its own parameter sets between the samples.
     *
     * Throws IOException if the damage is not supported, the reference does not fit, or a source fails
     */
    public static Source repair(Source damaged, Source reference) throws IOException {
        Layout layout = Layout.read(damaged);
        Movie movie = layout.movie;
        if (movie != null && movie.brokenAvc == null) throw new Unrepairable("No supported damage found");
        if (movie == null && (layout.fragmented || layout.media.isEmpty())) {
            throw new Unrepairable("No recoverable media data");
        }
        Track ref = null;
        if (reference != null) {
            Movie refMovie = Layout.read(reference).movie;
            ref = refMovie == null ? null : refMovie.goodAvc;
            if (ref == null) throw new Unrepairable("The reference has no usable AVC video");
        }
        return movie != null ? repairConfig(damaged, layout, ref) : rebuildIndex(damaged, layout, ref);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Wiped decoder configuration, tables intact

    private static Source repairConfig(Source in, Layout layout, Track ref) throws IOException {
        Movie movie = layout.movie;
        Track track = movie.brokenAvc;
        SampleList list = pickSamples(movie.data, track, in.size());
        Params base = ref == null ? new Params() : ref.params;
        boolean sameSize = ref != null && track.width == ref.width && track.height == ref.height;

        int[] lengths = {ref == null ? 4 : ref.lengthSize, 4, 2, 1};
        boolean valid = false;
        int lengthSize = 0;
        Params own = null;
        for (int i = 0; i < lengths.length && !valid; i++) {
            if (i > 0 && lengths[i] == lengths[0]) continue;
            lengthSize = lengths[i];
            own = new Params();
            valid = samplesMatch(in, list, lengthSize, base, own);
        }
        if (!valid) throw new Unrepairable("The reference does not decode these samples");
        if (!own.complete() && !sameSize) throw new Unrepairable("The reference has another resolution");
        byte[] config = Params.effective(base, own).config(lengthSize);

        byte[] moov = replaceConfig(movie.data, track, config);
        Composite out = new Composite();
        Box box = layout.moov;
        if (moov.length == movie.data.length) {
            out.add(in, 0, box.start);
            out.add(moov);
            out.add(in, box.end, in.size() - box.end);
            return out;
        }
        // The old index becomes free space and the new one goes last, so no media offset changes.
        Box last = layout.last;
        long lastSize = last.end - last.start;
        byte[] head = new byte[last.header];
        in.read(last.start, head, 0, head.length);
        if (last != box && last.declaredEnd != last.end) {
            if (last.header == 16) {
                putInt(head, 0, 1);
                putLong(head, 8, lastSize);
            } else if (lastSize <= 0xffffffffL) {
                putInt(head, 0, (int) lastSize);
            } else {
                throw new Unrepairable("The media data is too large to be closed in place");
            }
        }
        byte[] free = new byte[8];
        putInt(free, 0, (int) (box.end - box.start));
        putInt(free, 4, FREE);
        out.add(in, 0, box.start);
        out.add(free);
        if (last == box) {
            out.add(in, box.start + 8, box.end - box.start - 8);
        } else {
            out.add(in, box.start + 8, last.start - box.start - 8);
            out.add(head);
            out.add(in, last.start + head.length, lastSize - head.length);
        }
        out.add(moov);
        return out;
    }

    /* Copies the index with a new avcC box and corrects the size of every box around it. */
    private static byte[] replaceConfig(byte[] moov, Track track, byte[] config) throws IOException {
        int from = track.configStart;
        int to = track.configEnd;
        byte[] box = new Out().box(AVCC, config).done();
        int change = box.length - (to - from);
        byte[] out = new byte[moov.length + change];
        System.arraycopy(moov, 0, out, 0, from);
        System.arraycopy(box, 0, out, from, box.length);
        System.arraycopy(moov, to, out, from + box.length, moov.length - to);
        for (int parent : track.parents) {
            if (getInt(out, parent) == 1) {
                putLong(out, parent + 8, getLong(out, parent + 8) + change);
            } else if (getInt(out, parent) != 0) {
                putInt(out, parent, getInt(out, parent) + change);
            }
        }
        return out;
    }

    private static final class SampleList {
        final LongList offsets = new LongList();
        final LongList sizes = new LongList();
        int leading;
    }

    /* The first samples in a row plus others spread over the whole video. */
    private static SampleList pickSamples(byte[] d, Track t, long fileSize) throws IOException {
        if (t.stsz == null || t.stsc == null || t.stco == null) throw new Unrepairable("Missing sample tables");
        int fixed = getInt(d, need(t.stsz, 4, 8));
        long count = getInt(d, need(t.stsz, 8, 4)) & 0xffffffffL;
        if (count == 0 || (fixed == 0 && count > (t.stsz[1] - t.stsz[0] - 12) / 4)) {
            throw new Unrepairable("Bad sample sizes");
        }
        int width = t.wideOffsets ? 8 : 4;
        long chunks = getInt(d, need(t.stco, 4, 4)) & 0xffffffffL;
        long runs = getInt(d, need(t.stsc, 4, 4)) & 0xffffffffL;
        if (chunks == 0 || chunks > (t.stco[1] - t.stco[0] - 8) / width || runs == 0
                || runs > (t.stsc[1] - t.stsc[0] - 8) / 12) {
            throw new Unrepairable("Bad chunk tables");
        }
        SampleList out = new SampleList();
        long step = Math.max(1, count / CHECKED_SAMPLES);
        long sample = 0;
        int run = 0;
        for (long chunk = 1; chunk <= chunks && sample < count; chunk++) {
            while (run + 1 < runs && (getInt(d, t.stsc[0] + 8 + (run + 1) * 12) & 0xffffffffL) <= chunk) run++;
            long perChunk = getInt(d, t.stsc[0] + 12 + run * 12) & 0xffffffffL;
            int at = t.stco[0] + 8 + (int) (chunk - 1) * width;
            long offset = t.wideOffsets ? getLong(d, at) : getInt(d, at) & 0xffffffffL;
            for (long i = 0; i < perChunk && sample < count; i++, sample++) {
                long size = (fixed != 0 ? fixed : getInt(d, t.stsz[0] + 12 + (int) sample * 4)) & 0xffffffffL;
                if (sample < CHECKED_SAMPLES || sample % step == 0) {
                    boolean inside = offset >= 0 && offset <= fileSize - size;
                    out.offsets.add(inside ? offset : -1);
                    out.sizes.add(size);
                    if (sample < CHECKED_SAMPLES) out.leading++;
                }
                if (fixed != 0 && sample > CHECKED_SAMPLES && out.offsets.size > 4 * CHECKED_SAMPLES) return out;
                offset += size;
            }
        }
        return out;
    }

    /* Reads slice headers with the given parameter sets and expects them, and the frame counter, to make sense. */
    private static boolean samplesMatch(Source in, SampleList list, int lengthSize, Params base, Params own)
            throws IOException {
        Window window = new Window(in, 1 << 16);
        int good = 0;
        int steps = 0;
        int goodSteps = 0;
        boolean random = false;
        int previousRef = -1;
        for (int i = 0; i < list.offsets.size; i++) {
            long start = list.offsets.a[i];
            Slice slice = start < 0 ? null
                    : sampleSlice(window, start, start + list.sizes.a[i], lengthSize, base, own);
            if (slice == null) {
                if (i == 0) return false;
                previousRef = -1;
                continue;
            }
            good++;
            random |= slice.idr;
            if (i < list.leading) {
                if (previousRef >= 0 && !slice.idr) {
                    steps++;
                    if (slice.sps.gapsAllowed || slice.gapAfter(previousRef) == 0) goodSteps++;
                }
                if (slice.reset) previousRef = 0;
                else if (slice.refIdc != 0) previousRef = slice.frameNum;
            }
        }
        return random && good * 10L >= list.offsets.size * 9L && goodSteps * 10L >= steps * 9L;
    }

    private static Slice sampleSlice(Window w, long start, long end, int lengthSize, Params base, Params own)
            throws IOException {
        Slice first = null;
        long p = start;
        int nals = 0;
        while (p < end) {
            if (end - p <= lengthSize || ++nals > MAX_BOXES) return null;
            long length = 0;
            for (int i = 0; i < lengthSize; i++) length = length << 8 | w.get(p + i);
            p += lengthSize;
            if (length < 1 || length > end - p) return null;
            int header = w.get(p);
            if ((header & 0x80) != 0) return null;
            int type = header & 31;
            if (type == 7 || type == 8) own.offer(w.bytes(p, (int) Math.min(length, 4096)), length <= 4096);
            if ((type == 1 || type == 5) && first == null) {
                first = Slice.parse(w.bytes(p, (int) Math.min(length, HEADER_BYTES)), Params.effective(base, own));
                if (first == null || first.firstMb != 0) return null;
            }
            p += length;
        }
        return first;
    }

    private static boolean looksLikeAvc(Source in, Movie movie) throws IOException {
        SampleList list = pickSamples(movie.data, movie.brokenAvc, in.size());
        Window w = new Window(in, 1 << 16);
        int good = 0;
        int tested = Math.min(list.leading, 16);
        for (int i = 0; i < tested; i++) {
            long p = list.offsets.a[i];
            if (p < 0) continue;
            for (int size : new int[] {4, 2, 1}) {
                if (weakSample(w, p, p + list.sizes.a[i], size)) {
                    good++;
                    break;
                }
            }
        }
        return tested > 0 && good * 10 >= tested * 9;
    }

    private static boolean weakSample(Window w, long p, long end, int lengthSize) throws IOException {
        boolean picture = false;
        while (p < end) {
            if (end - p <= lengthSize) return false;
            long length = 0;
            for (int i = 0; i < lengthSize; i++) length = length << 8 | w.get(p + i);
            p += lengthSize;
            if (length < 2 || length > end - p || (w.get(p) & 0x80) != 0) return false;
            int type = w.get(p) & 31;
            if (type == 1 || type == 5) picture |= weakSlice(w.get(p), w.get(p + 1));
            else if (type == 0 || type > 20) return false;
            p += length;
        }
        return picture;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Missing index

    /* The first two bytes of a slice that opens a picture: first macroblock 0 and a slice type that is allowed. */
    private static boolean weakSlice(int header, int next) {
        int type = header & 31;
        if ((header & 0x80) != 0 || (type != 1 && type != 5) || (next & 0x80) == 0) return false;
        int bits = next & 0x7f;
        int sliceType;
        if (bits >= 0x40) sliceType = 0;
        else if (bits >= 0x20) sliceType = (bits >> 4 & 3) - 1;
        else if (bits >= 0x10) sliceType = (bits >> 2 & 7) - 1;
        else if (bits >= 0x08) sliceType = (bits & 15) - 1;
        else return false;
        if (type == 5) return (header & 0x60) != 0 && (sliceType == 2 || sliceType == 7);
        int kind = sliceType % 5;
        return sliceType <= 9 && kind <= 2;
    }

    private static boolean mediaHoldsAvc(Source in, List<Box> media) throws IOException {
        Scanner s = new Scanner(in, null);
        long left = CANDIDATE_WINDOW;
        for (Box box : media) {
            long p = box.start + box.header;
            long stop = Math.min(box.end, p + left);
            left -= stop - p;
            long previousEnd = p;
            // Bits of evidence against chance: short units close to each other weigh the most.
            int evidence = 0;
            while (p < stop) {
                int length = s.nalLength(p, box.end);
                int header = length < 0 ? 0 : s.data.get(p + 4);
                if (length < 0 || !weakSlice(header, s.data.get(p + 5)) || (evidence == 0 && (header & 31) != 5)
                        || !s.payloadValid(p + 4, length)) {
                    p++;
                    continue;
                }
                evidence = Math.max(0, evidence + 38 - bits(length) - bits(p - previousEnd));
                p += 4 + length;
                // Further slices of the same picture
                while ((length = s.nalLength(p, box.end)) > 0 && (s.data.get(p + 4) & 0x80) == 0
                        && (s.data.get(p + 4) & 31) == (header & 31) && !weakSlice(header, s.data.get(p + 5))
                        && s.payloadValid(p + 4, length)) {
                    p += 4 + length;
                }
                if (p == box.end) evidence += 20;
                if (evidence >= 40) return true;
                previousEnd = p;
            }
            if (left <= 0) break;
        }
        return false;
    }

    private static int bits(long value) {
        return 64 - Long.numberOfLeadingZeros(value);
    }

    private static Source rebuildIndex(Source in, Layout layout, Track ref) throws IOException {
        Salvage salvage = layout.salvage;
        Params base = ref == null ? new Params() : ref.params;
        Track kept = salvage.track;
        if (kept != null && kept.params != null) {
            base = kept.params;
        } else if (kept != null && ref != null && kept.width > 0
                && (kept.width != ref.width || kept.height != ref.height)) {
            throw new Unrepairable("The reference has another resolution");
        }
        Scanner scan = new Scanner(in, base);
        for (Box box : layout.media) scan.run(box.start + box.header, box.end);
        int count = scan.offsets.size;
        if (count == 0 || scan.rejected > count) throw new Unrepairable("The reference does not decode this video");

        Params params = Params.effective(base, scan.own);
        Sps sps = scan.firstSps;
        long[] rate = frameRate(salvage, ref, sps, count);
        long scale = rate[0];
        long delta = rate[1];

        // One media box from the first payload byte to the last keeps every byte, also beyond 4 GB.
        long from = layout.media.get(0).start + layout.media.get(0).header;
        long to = layout.media.get(layout.media.size() - 1).end;
        Composite out = new Composite();
        out.add(in, layout.ftyp.start, layout.ftyp.end - layout.ftyp.start);
        byte[] head = new byte[16];
        putInt(head, 0, 1);
        putInt(head, 4, MDAT);
        putLong(head, 8, to - from + 16);
        out.add(head);
        long moved = out.size() - from;
        out.add(in, from, to - from);
        out.videoOnly = true;
        out.add(buildMoov(scan, params, sps, scale, delta, moved, salvage.matrix));
        return out;
    }

    /* Time scale and frame duration, from the damaged file when it kept them and from the reference otherwise. */
    private static long[] frameRate(Salvage salvage, Track ref, Sps sps, int count) {
        long scale = 30_000;
        long delta = 1_000;
        if (ref != null && ref.timescale > 0 && ref.frames > 0 && ref.duration > 0) {
            if (ref.duration % ref.frames == 0) {
                scale = ref.timescale;
                delta = ref.duration / ref.frames;
            } else {
                scale = 90_000;
                delta = Math.round(90_000.0 * ref.duration / ref.timescale / ref.frames);
            }
        } else if (sps.tick > 0 && sps.timeScale > 0) {
            scale = sps.timeScale;
            delta = 2 * sps.tick;
        }
        if (!sane(scale, delta)) {
            scale = 30_000;
            delta = 1_000;
        }
        if (salvage.timescale > 0 && salvage.duration > 0) {
            double seconds = (double) salvage.duration / salvage.timescale;
            double current = (double) delta * count / scale;
            long measured = Math.round(90_000 * seconds / count);
            if (Math.abs(seconds - current) > 0.03 * seconds && sane(90_000, measured)) {
                return new long[] {90_000, measured};
            }
        }
        return new long[] {scale, delta};
    }

    private static boolean sane(long scale, long delta) {
        return scale > 0 && scale <= Integer.MAX_VALUE && delta > 0 && delta <= scale * 10 && scale <= delta * 1000;
    }

    /* Finds pictures in media data without an index. */
    private static final class Scanner {
        final Window data;
        final Window payload;
        final Params base;
        final Params own = new Params();
        final LongList offsets = new LongList();
        final LongList sizes = new LongList();
        final LongList order = new LongList();
        final LongList sequences = new LongList();
        final LongList sync = new LongList();
        final long[] seen = new long[2];
        final long[] seenBytes = new long[2];
        final long budget;
        Sps firstSps;
        long checked;
        int rejected;
        int sequence = -1;
        int previousRef = -1;
        // Picture order state, H.264 8.2.1
        long pocMsb;
        long pocLsb;
        long frameOffset;
        int previousFrame;

        Scanner(Source in, Params base) {
            data = new Window(in, 1 << 18);
            payload = new Window(in, 1 << 18);
            this.base = base;
            budget = 8 * in.size() + (64L << 20);
        }

        int nalLength(long p, long end) throws IOException {
            if (end - p < 6 || data.get(p) != 0) return -1;
            int length = data.get(p + 1) << 16 | data.get(p + 2) << 8 | data.get(p + 3);
            return length >= 2 && length <= MAX_NAL && length <= end - p - 4 ? length : -1;
        }

        /* No start code may appear inside a NAL unit and its last byte is never zero. */
        boolean payloadValid(long p, int length) throws IOException {
            if (payload.get(p + length - 1) == 0) return false;
            int zeros = 0;
            for (int i = 0; i < length; i++) {
                int b = payload.get(p + i);
                if (zeros >= 2 && (b < 3 || (b == 3 && i + 1 < length && payload.get(p + i + 1) > 3))) {
                    spend(i);
                    return false;
                }
                zeros = b == 0 ? zeros + 1 : 0;
            }
            spend(length);
            return true;
        }

        private void spend(int bytes) throws IOException {
            checked += bytes;
            if (checked > budget) throw new Unrepairable("The media data is too ambiguous");
        }

        void run(long from, long to) throws IOException {
            long p = from;
            boolean touching = false;
            while (p < to) {
                long end = nalLength(p, to) < 0 ? -1 : picture(p, to, touching);
                if (end < 0) {
                    p++;
                    touching = false;
                } else {
                    p = end;
                    touching = true;
                }
            }
        }

        /* Accepts one whole picture at {@code start} and returns its end, or returns -1. */
        private long picture(long start, long limit, boolean touching) throws IOException {
            Params found = null;
            Slice first = null;
            boolean secondField = false;
            long p = start;
            for (int nals = 0; nals < MAX_BOXES; nals++) {
                int length = nalLength(p, limit);
                if (length < 0) break;
                long body = p + 4;
                int header = data.get(body);
                if ((header & 0x80) != 0) break;
                int type = header & 31;
                if (type == 1 || type == 5) {
                    Params known = found == null ? own : found;
                    Slice slice = Slice.parse(data.bytes(body, Math.min(length, HEADER_BYTES)),
                            Params.effective(base, known));
                    if (first == null) {
                        if (slice == null || slice.firstMb != 0) {
                            if (length < (1 << 20) && weakSlice(header, data.get(body + 1))
                                    && payloadValid(body, length) && ++rejected >= 64 && rejected > 2 * offsets.size) {
                                throw new Unrepairable("The reference does not decode this video");
                            }
                            return -1;
                        }
                        if (!slice.idr && previousRef < 0) return -1;
                        int gap = slice.idr ? 0 : slice.gapAfter(previousRef);
                        if (!touching && gap > 3 && !slice.sps.gapsAllowed) return -1;
                        if ((!touching || gap != 0 || p != start) && !payloadValid(body, length)) return -1;
                        if (data.get(body + length - 1) == 0) return -1;
                        if (!touching && p == start && hidesPicture(body, length, limit, slice.idr)) return -1;
                        first = slice;
                    } else {
                        if (slice == null) break;
                        if (slice.firstMb == 0) {
                            if (secondField || !slice.completes(first)) break;
                            secondField = true;
                        } else if (!slice.samePicture(first) && !(secondField && slice.completes(first))) {
                            break;
                        }
                        if (data.get(body + length - 1) == 0) break;
                    }
                } else if (type >= 6 && type <= 9 || type == 13 || type == 15) {
                    if (first != null) break;
                    if (type == 9 && (length != 2 || (data.get(body + 1) & 31) != 16)) return -1;
                    if (length > (1 << 20) || !payloadValid(body, length)) return -1;
                    if (type == 7 || type == 8) {
                        if (length > 4096) return -1;
                        if (found == null) found = own.copy();
                        if (!found.offer(data.bytes(body, length), true)) return -1;
                    }
                } else if (first == null || type < 10 || type > 12 || !payloadValid(body, length)) {
                    break;
                }
                p = body + length;
            }
            if (first == null) return -1;
            if (found != null) own.take(found);
            accept(start, p, first);
            return p;
        }

        /*
         * Compressed audio can look like the start of a huge picture that swallows the real ones behind it. An unusually
         * large unit is dropped when a much shorter one that continues the video starts shortly after it.
         */
        private boolean hidesPicture(long body, int length, long limit, boolean idr) throws IOException {
            int kind = idr ? 1 : 0;
            if (length < 4096 || (seen[kind] > 0 && length <= 2 * seenBytes[kind] / seen[kind])) return false;
            long stop = body + Math.min(length, HIDDEN_WINDOW);
            for (long p = body; p < stop; p++) {
                int inner = nalLength(p, limit);
                if (inner < 0 || inner > length / 4 || !weakSlice(data.get(p + 4), data.get(p + 5))) continue;
                Slice s = Slice.parse(data.bytes(p + 4, Math.min(inner, HEADER_BYTES)), Params.effective(base, own));
                if (s != null && s.firstMb == 0 && (s.idr || (previousRef >= 0 && s.gapAfter(previousRef) == 0))
                        && payloadValid(p + 4, inner)) {
                    return true;
                }
            }
            return false;
        }

        private void accept(long start, long end, Slice s) throws IOException {
            if (offsets.size >= MAX_SAMPLES) throw new Unrepairable("Too many pictures");
            if (firstSps == null) firstSps = s.sps;
            int index = offsets.size;
            if (s.idr || s.reset) sequence++;
            if (s.idr) sync.add(index + 1);
            offsets.add(start);
            sizes.add(end - start);
            seen[s.idr ? 1 : 0]++;
            seenBytes[s.idr ? 1 : 0] += end - start;
            sequences.add(sequence);
            order.add(pictureOrder(s, index));
            if (s.idr || s.reset) previousRef = 0;
            else if (s.refIdc != 0) previousRef = s.frameNum;
        }

        private long pictureOrder(Slice s, int index) {
            Sps sps = s.sps;
            long poc;
            if (sps.pocType == 0) {
                if (s.idr) pocMsb = pocLsb = 0;
                long max = 1L << sps.pocBits;
                long msb = pocMsb;
                if (s.pocLsb < pocLsb && pocLsb - s.pocLsb >= max / 2) msb += max;
                else if (s.pocLsb > pocLsb && s.pocLsb - pocLsb > max / 2) msb -= max;
                poc = msb + s.pocLsb + (s.field ? 0 : Math.min(0, s.pocDelta0));
                if (s.reset) {
                    pocMsb = 0;
                    pocLsb = s.bottom ? 0 : msb + s.pocLsb - poc;
                    return 0;
                }
                if (s.refIdc != 0) {
                    pocMsb = msb;
                    pocLsb = s.pocLsb;
                }
            } else if (sps.pocType == 1) {
                if (s.idr) frameOffset = 0;
                else if (previousFrame > s.frameNum) frameOffset += 1L << sps.frameBits;
                int cycle = sps.pocCycle.length;
                long number = cycle == 0 ? 0 : frameOffset + s.frameNum;
                if (s.refIdc == 0 && number > 0) number--;
                poc = 0;
                if (number > 0) {
                    long total = 0;
                    for (int v : sps.pocCycle) total += v;
                    poc = (number - 1) / cycle * total;
                    for (int i = 0; i <= (number - 1) % cycle; i++) poc += sps.pocCycle[i];
                }
                if (s.refIdc == 0) poc += sps.pocNonRef;
                poc += s.pocDelta0;
                if (s.field) poc += s.bottom ? sps.pocBottom : 0;
                else poc += Math.min(0, sps.pocBottom + s.pocDelta1);
            } else {
                return index;
            }
            previousFrame = s.reset ? 0 : s.frameNum;
            if (s.reset) {
                frameOffset = 0;
                return 0;
            }
            return Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, poc));
        }

        /* How many frames later than its decoding turn each picture is shown, plus a common delay. */
        long[] displayDelay() {
            int n = offsets.size;
            long[] shown = new long[n];
            long delay = 0;
            for (int from = 0; from < n; ) {
                int to = from;
                while (to < n && sequences.a[to] == sequences.a[from]) to++;
                long[] keys = new long[to - from];
                for (int i = from; i < to; i++) keys[i - from] = order.a[i] << 32 | i;
                Arrays.sort(keys);
                for (int i = 0; i < keys.length; i++) {
                    int index = (int) keys[i];
                    shown[index] = from + i - (long) index;
                    delay = Math.max(delay, -shown[index]);
                }
                from = to;
            }
            for (int i = 0; i < n; i++) shown[i] += delay;
            return shown;
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Writing the index

    private static byte[] buildMoov(Scanner s, Params params, Sps sps, long scale, long delta, long moved,
            byte[] matrix) throws IOException {
        int n = s.offsets.size;
        long duration = n * delta;
        long[] delays = s.displayDelay();
        long common = Long.MAX_VALUE;
        boolean reordered = false;
        for (int i = 0; i < n; i++) {
            common = Math.min(common, i + delays[i]);
            reordered |= delays[i] != 0;
        }

        Out stsz = new Out().i32(0).i32(0).i32(n);
        for (int i = 0; i < n; i++) stsz.i32((int) s.sizes.a[i]);

        LongList chunks = new LongList();
        Out stscRows = new Out();
        int rows = 0;
        int lastCount = -1;
        for (int i = 0; i < n; ) {
            int j = i + 1;
            long bytes = s.sizes.a[i];
            while (j < n && j - i < 64 && bytes < (1 << 20)
                    && s.offsets.a[j] == s.offsets.a[j - 1] + s.sizes.a[j - 1]) {
                bytes += s.sizes.a[j++];
            }
            chunks.add(s.offsets.a[i] + moved);
            if (j - i != lastCount) {
                lastCount = j - i;
                stscRows.i32(chunks.size).i32(lastCount).i32(1);
                rows++;
            }
            i = j;
        }
        boolean wide = chunks.a[chunks.size - 1] > 0xffffffffL;
        Out offsets = new Out().i32(0).i32(chunks.size);
        for (int i = 0; i < chunks.size; i++) {
            if (wide) offsets.i64(chunks.a[i]);
            else offsets.i32((int) chunks.a[i]);
        }

        Out entry = new Out().zero(6).i16(1).zero(16).i16(sps.width).i16(sps.height)
                .i32(0x00480000).i32(0x00480000).i32(0).i16(1).zero(32).i16(0x18).i16(0xffff)
                .box(AVCC, params.config(4));
        Out stbl = new Out()
                .box(STSD, new Out().i32(0).i32(1).box(AVC1, entry.done()).done())
                .box(STTS, new Out().i32(0).i32(1).i32(n).i32((int) delta).done());
        Out stss = new Out().i32(0).i32(s.sync.size);
        for (int i = 0; i < s.sync.size; i++) stss.i32((int) s.sync.a[i]);
        stbl.box(0x73747373, stss.done());
        if (reordered) {
            Out runs = new Out();
            int count = 0;
            for (int i = 0; i < n; ) {
                int j = i;
                while (j < n && delays[j] == delays[i]) j++;
                long offset = delays[i] * delta;
                if (offset > Integer.MAX_VALUE) throw new Unrepairable("Bad picture order");
                runs.i32(j - i).i32((int) offset);
                count++;
                i = j;
            }
            stbl.box(0x63747473, new Out().i32(0).i32(count).raw(runs.done()).done());
        }
        stbl.box(STSC, new Out().i32(0).i32(rows).raw(stscRows.done()).done())
                .box(STSZ, stsz.done())
                .box(wide ? CO64 : STCO, offsets.done());

        byte[] dinf = new Out().box(0x64726566, new Out().i32(0).i32(1)
                .box(0x75726c20, new Out().i32(1).done()).done()).done();
        byte[] minf = new Out().box(0x766d6864, new Out().i32(1).zero(8).done())
                .box(0x64696e66, dinf).box(STBL, stbl.done()).done();
        byte[] name = {'V', 'i', 'd', 'e', 'o', 0};
        byte[] mdia = new Out()
                .box(MDHD, times(0, (int) scale, duration).i16(0x55c4).i16(0).done())
                .box(HDLR, new Out().i32(0).i32(0).i32(VIDE).zero(12).raw(name).done())
                .box(MINF, minf).done();

        boolean big = duration > Integer.MAX_VALUE;
        Out tkhd = new Out().i32(big ? 0x01000003 : 3);
        if (big) tkhd.i64(0).i64(0).i32(1).i32(0).i64(duration);
        else tkhd.i32(0).i32(0).i32(1).i32(0).i32((int) duration);
        tkhd.zero(16).raw(matrix).i32(sps.displayWidth() << 16).i32(sps.height << 16);
        Out elst = new Out().i32(big ? 0x01000000 : 0).i32(1);
        if (big) elst.i64(duration).i64(common * delta);
        else elst.i32((int) duration).i32((int) (common * delta));
        elst.i32(0x00010000);

        Out trak = new Out().box(TKHD, tkhd.done());
        if (common != 0) trak.box(0x65647473, new Out().box(0x656c7374, elst.done()).done());
        trak.box(MDIA, mdia);
        byte[] mvhd = times(0, (int) scale, duration).i32(0x00010000).i16(0x0100).zero(10)
                .raw(identity()).zero(24).i32(2).done();
        return new Out().box(MOOV, new Out().box(MVHD, mvhd).box(TRAK, trak.done()).done()).done();
    }

    private static Out times(int flags, int scale, long duration) {
        if (duration > Integer.MAX_VALUE) return new Out().i32(0x01000000 | flags).i64(0).i64(0).i32(scale).i64(duration);
        return new Out().i32(flags).i32(0).i32(0).i32(scale).i32((int) duration);
    }

    private static byte[] identity() {
        byte[] m = new byte[36];
        putInt(m, 0, 0x00010000);
        putInt(m, 16, 0x00010000);
        putInt(m, 32, 0x40000000);
        return m;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Reading boxes

    private static final class Box {
        final long start;
        final int header;
        final long end;
        final long declaredEnd;

        Box(long start, int header, long end, long declaredEnd) {
            this.start = start;
            this.header = header;
            this.end = end;
            this.declaredEnd = declaredEnd;
        }
    }

    /* Top level structure. {@code movie} stays null when the index is missing, cut or unreadable. */
    private static final class Layout {
        Box ftyp;
        Box moov;
        Box last;
        Movie movie;
        boolean fragmented;
        final List<Box> media = new ArrayList<>();
        Salvage salvage = new Salvage();

        static Layout read(Source in) throws IOException {
            Layout out = new Layout();
            long size = in.size();
            long p = 0;
            byte[] h = new byte[16];
            Box openMedia = null;
            for (int count = 0; size - p >= 8; count++) {
                if (count > MAX_BOXES) throw new Unrepairable("Too many boxes");
                in.read(p, h, 0, 8);
                long length = getInt(h, 0) & 0xffffffffL;
                int type = getInt(h, 4);
                int header = 8;
                long declared = p + length;
                if (count == 0 && (type != FTYP || length < 16 || length > 4096 || length > size)) {
                    throw new Unrepairable("Not an MP4 file");
                }
                if (length == 1 && size - p >= 16) {
                    in.read(p + 8, h, 8, 8);
                    long wide = getLong(h, 8);
                    header = 16;
                    declared = wide < 0 || wide > Long.MAX_VALUE - p ? Long.MAX_VALUE : p + wide;
                }
                if (type == MDAT) {
                    // Recorders that were interrupted leave a placeholder here: the media then reaches the end.
                    long end = length == 0 || declared < p + header || declared > size ? size : declared;
                    openMedia = new Box(p, header, end, declared);
                    out.media.add(openMedia);
                    out.last = openMedia;
                    p = end;
                    continue;
                }
                if (length == 0) declared = size;
                if (!printable(type) || declared < p + header) {
                    // Not a box: an interrupted writer kept going after a media size that was never updated.
                    if (openMedia != null && out.movie == null) out.extendMedia(size);
                    break;
                }
                Box box = new Box(p, header, Math.min(declared, size), declared);
                if (type == FTYP && out.ftyp == null) out.ftyp = box;
                if (type == MOOF) out.fragmented = true;
                if (type == MOOV && out.movie == null) {
                    long body = box.end - p;
                    if (body > MAX_MOOV) throw new Unrepairable("The index is too large");
                    byte[] data = new byte[(int) body];
                    in.read(p, data, 0, data.length);
                    if (declared <= size) out.movie = Movie.parse(data, header);
                    if (out.movie != null) out.moov = box;
                    else out.salvage = Salvage.parse(data, header);
                }
                out.last = box;
                p = box.end;
            }
            if (out.ftyp == null) throw new Unrepairable("Not an MP4 file");
            return out;
        }

        private void extendMedia(long size) {
            Box m = media.remove(media.size() - 1);
            last = new Box(m.start, m.header, size, m.declaredEnd);
            media.add(last);
        }

        private static boolean printable(int type) {
            for (int shift = 24; shift >= 0; shift -= 8) {
                int c = type >>> shift & 255;
                if (c < 0x20 || (c > 0x7e && c != 0xa9)) return false;
            }
            return true;
        }
    }

    private static final class Track {
        boolean video;
        int width;
        int height;
        int displayWidth;
        int displayHeight;
        long timescale;
        long duration;
        long frames;
        int lengthSize = 4;
        Params params;
        boolean avc;
        /* Range of the avcC box inside the index and the start of each box around it. */
        int configStart;
        int configEnd;
        int[] parents;
        int[] stsz;
        int[] stsc;
        int[] stco;
        boolean wideOffsets;
        int[] stts;
        int[] stsd;
        byte[] matrix;
    }

    /* A complete, well-formed index. */
    private static final class Movie {
        byte[] data;
        Track brokenAvc;
        Track goodAvc;

        static Movie parse(byte[] d, int header) {
            Movie m = new Movie();
            m.data = d;
            boolean media = false;
            try {
                for (int[] trak : children(d, header, d.length, false)) {
                    if (trak[2] != TRAK) continue;
                    Track t = readTrack(d, trak, false);
                    if (t.stsd == null || t.stts == null || t.stsc == null || t.stco == null) return null;
                    media = true;
                    if (!t.video) continue;
                    readEntry(d, trak, t);
                    if (!t.avc) continue;
                    if (t.params != null) {
                        if (m.goodAvc == null) m.goodAvc = t;
                    } else if (m.brokenAvc == null) {
                        m.brokenAvc = t;
                    }
                }
            } catch (Unrepairable e) {
                return null;
            }
            return media ? m : null;
        }
    }

    /* Whatever an index that was cut short still says about its own video. */
    private static final class Salvage {
        long timescale;
        long duration;
        Track track;
        byte[] matrix = identity();

        static Salvage parse(byte[] d, int header) {
            Salvage s = new Salvage();
            try {
                for (int[] box : children(d, header, d.length, true)) {
                    if (box[2] == MVHD && box[4] == 1) {
                        long[] t = readTimes(d, box);
                        s.timescale = t[0];
                        s.duration = t[1];
                    } else if (box[2] == TRAK && s.track == null) {
                        Track t = readTrack(d, box, true);
                        if (t.displayWidth == 0 || t.displayHeight == 0) continue;
                        if (t.matrix != null) s.matrix = t.matrix;
                        if (t.stsd != null) {
                            try {
                                readEntry(d, box, t);
                            } catch (Unrepairable e) {
                                t.params = null;
                            }
                        }
                        s.track = t;
                    }
                }
            } catch (Unrepairable e) {
                // Keep what was read before the damage.
            }
            return s;
        }
    }

    /* Rows of {start, body, type, end, complete}. In lenient mode the last box may be cut by the end of the data. */
    private static List<int[]> children(byte[] d, int from, int to, boolean lenient) throws Unrepairable {
        List<int[]> out = new ArrayList<>();
        int p = from;
        while (to - p >= 8) {
            long size = getInt(d, p) & 0xffffffffL;
            int body = p + 8;
            if (size == 1 && to - p >= 16) {
                size = getLong(d, p + 8);
                body += 8;
            } else if (size == 0) {
                size = to - p;
            }
            boolean complete = size >= body - p && size <= to - p;
            if (!complete && (!lenient || size < body - p)) {
                if (lenient) return out;
                throw new Unrepairable("Bad box");
            }
            if (out.size() >= MAX_BOXES) throw new Unrepairable("Too many boxes");
            int end = complete ? p + (int) size : to;
            out.add(new int[] {p, body, getInt(d, p + 4), end, complete ? 1 : 0});
            p = end;
        }
        return out;
    }

    private static Track readTrack(byte[] d, int[] trak, boolean lenient) throws Unrepairable {
        Track t = new Track();
        for (int[] a : children(d, trak[1], trak[3], lenient)) {
            if (a[2] == TKHD && a[4] == 1) {
                int at = a[1] + (byteAt(d, a, 0) == 1 ? 52 : 40);
                if (a[3] - at < 44) throw new Unrepairable("Bad track header");
                t.matrix = Arrays.copyOfRange(d, at, at + 36);
                t.displayWidth = getInt(d, at + 36) >>> 16;
                t.displayHeight = getInt(d, at + 40) >>> 16;
            }
            if (a[2] != MDIA) continue;
            for (int[] b : children(d, a[1], a[3], lenient)) {
                if (b[2] == MDHD && b[4] == 1) t.timescale = readTimes(d, b)[0];
                if (b[2] == HDLR && b[3] - b[1] >= 12) t.video = getInt(d, b[1] + 8) == VIDE;
                if (b[2] != MINF) continue;
                for (int[] c : children(d, b[1], b[3], lenient)) {
                    if (c[2] != STBL) continue;
                    for (int[] e : children(d, c[1], c[3], lenient)) {
                        if (e[4] == 0) continue;
                        int[] range = {e[1], e[3]};
                        if (e[2] == STSZ) t.stsz = range;
                        else if (e[2] == STSC) t.stsc = range;
                        else if (e[2] == STTS) t.stts = range;
                        else if (e[2] == STCO || e[2] == CO64) {
                            t.stco = range;
                            t.wideOffsets = e[2] == CO64;
                        } else if (e[2] == STSD) {
                            t.stsd = range;
                            t.parents = new int[] {0, trak[0], a[0], b[0], c[0], e[0], 0};
                        }
                    }
                }
            }
        }
        if (t.stts != null) readFrameTimes(d, t);
        return t;
    }

    private static void readFrameTimes(byte[] d, Track t) throws Unrepairable {
        long rows = getInt(d, need(t.stts, 4, 4)) & 0xffffffffL;
        if (rows > (t.stts[1] - t.stts[0] - 8) / 8) throw new Unrepairable("Bad time table");
        for (int i = 0; i < rows; i++) {
            long count = getInt(d, t.stts[0] + 8 + i * 8) & 0xffffffffL;
            t.frames += count;
            t.duration += count * (getInt(d, t.stts[0] + 12 + i * 8) & 0xffffffffL);
        }
    }

    private static long[] readTimes(byte[] d, int[] box) throws Unrepairable {
        int[] range = {box[1], box[3]};
        if (byteAt(d, box, 0) == 1) {
            int at = need(range, 20, 12);
            return new long[] {getInt(d, at) & 0xffffffffL, Math.max(0, getLong(d, at + 4))};
        }
        int at = need(range, 12, 8);
        return new long[] {getInt(d, at) & 0xffffffffL, getInt(d, at + 4) & 0xffffffffL};
    }

    /* Reads the AVC sample entry. {@code params} stays null when its configuration is unusable. */
    private static void readEntry(byte[] d, int[] trak, Track t) throws Unrepairable {
        List<int[]> entries = children(d, need(t.stsd, 8, 0), t.stsd[1], false);
        if (entries.isEmpty()) throw new Unrepairable("No sample entry");
        int[] e = entries.get(0);
        if (e[2] != AVC1 && e[2] != AVC3) return;
        if (e[3] - e[1] < 78) throw new Unrepairable("Short sample entry");
        t.avc = true;
        t.width = (d[e[1] + 24] & 255) << 8 | d[e[1] + 25] & 255;
        t.height = (d[e[1] + 26] & 255) << 8 | d[e[1] + 27] & 255;
        t.parents[6] = e[0];
        int at = e[1] + 78;
        // With no readable child boxes left, the new configuration takes the place of all of them.
        t.configStart = at;
        t.configEnd = e[3];
        List<int[]> extra;
        try {
            extra = children(d, at, e[3], false);
        } catch (Unrepairable broken) {
            return;
        }
        boolean named = false;
        for (int[] c : extra) {
            named |= c[2] != 0;
            if (c[2] != AVCC) continue;
            t.configStart = c[0];
            t.configEnd = c[3];
            t.params = Params.read(d, c[1], c[3]);
            if (t.params != null) t.lengthSize = (d[c[1] + 4] & 3) + 1;
            return;
        }
        if (named) t.configEnd = at;
    }

    private static int byteAt(byte[] d, int[] box, int offset) throws Unrepairable {
        return d[need(new int[] {box[1], box[3]}, offset, 1)];
    }

    private static int need(int[] range, int offset, int length) throws Unrepairable {
        if (range[1] - range[0] < offset + length) throw new Unrepairable("Short box");
        return range[0] + offset;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // H.264 syntax

    /* Parameter sets by id. The first content seen for an id wins, since avcC holds the initial ones. */
    private static final class Params {
        final Map<Integer, Sps> sps = new TreeMap<>();
        final Map<Integer, Pps> pps = new TreeMap<>();

        static Params read(byte[] d, int from, int to) {
            if (to - from < 7 || d[from] != 1 || (d[from + 4] & 3) == 2) return null;
            Params out = new Params();
            int p = from + 5;
            for (int kind = 0; kind < 2; kind++) {
                if (p >= to) return null;
                int count = d[p++] & (kind == 0 ? 31 : 255);
                for (int i = 0; i < count; i++) {
                    if (to - p < 2) return null;
                    int length = (d[p] & 255) << 8 | d[p + 1] & 255;
                    p += 2;
                    if (length < 2 || length > to - p || (d[p] & 31) != 7 + kind) return null;
                    if (!out.offer(Arrays.copyOfRange(d, p, p + length), true)) return null;
                    p += length;
                }
            }
            return out.complete() ? out : null;
        }

        static Params effective(Params base, Params own) {
            if (own.complete() || base == null) return own;
            if (own.sps.isEmpty() && own.pps.isEmpty()) return base;
            Params out = own.copy();
            for (Map.Entry<Integer, Sps> e : base.sps.entrySet()) {
                if (!out.sps.containsKey(e.getKey())) out.sps.put(e.getKey(), e.getValue());
            }
            for (Map.Entry<Integer, Pps> e : base.pps.entrySet()) {
                if (!out.pps.containsKey(e.getKey())) out.pps.put(e.getKey(), e.getValue());
            }
            return out;
        }

        boolean complete() {
            for (Pps p : pps.values()) if (sps.containsKey(p.spsId)) return true;
            return false;
        }

        Params copy() {
            Params out = new Params();
            out.take(this);
            return out;
        }

        void take(Params other) {
            sps.putAll(other.sps);
            pps.putAll(other.pps);
        }

        boolean offer(byte[] nal, boolean whole) {
            if (!whole) return false;
            if ((nal[0] & 31) == 7) {
                Sps s = Sps.parse(nal);
                if (s != null && !sps.containsKey(s.id)) sps.put(s.id, s);
                return s != null;
            }
            Pps p = Pps.parse(nal);
            if (p != null && !pps.containsKey(p.id)) pps.put(p.id, p);
            return p != null;
        }

        byte[] config(int lengthSize) throws Unrepairable {
            if (!complete()) throw new Unrepairable("No decoder configuration");
            if (sps.size() > 31 || pps.size() > 255) throw new Unrepairable("Too many parameter sets");
            Sps first = sps.values().iterator().next();
            Out out = new Out().i8(1).i8(first.nal[1]).i8(first.nal[2]).i8(first.nal[3])
                    .i8(0xfc | lengthSize - 1).i8(0xe0 | sps.size());
            for (Sps s : sps.values()) out.i16(s.nal.length).raw(s.nal);
            out.i8(pps.size());
            for (Pps p : pps.values()) out.i16(p.nal.length).raw(p.nal);
            if (first.high) {
                out.i8(0xfc | first.chroma).i8(0xf8 | first.lumaDepth - 8).i8(0xf8 | first.chromaDepth - 8).i8(0);
            }
            return out.done();
        }
    }

    private static final class Sps {
        byte[] nal;
        int id;
        boolean high;
        int chroma = 1;
        boolean separatePlanes;
        int lumaDepth = 8;
        int chromaDepth = 8;
        int frameBits;
        int pocType;
        int pocBits;
        boolean pocDeltaZero;
        int pocNonRef;
        int pocBottom;
        int[] pocCycle = new int[0];
        boolean gapsAllowed;
        boolean framesOnly;
        int macroblocks;
        int width;
        int height;
        int sarWidth = 1;
        int sarHeight = 1;
        long tick;
        long timeScale;

        static Sps parse(byte[] nal) {
            if (nal.length < 5) return null;
            Bits b = new Bits(nal);
            Sps s = new Sps();
            s.nal = nal;
            int profile = b.u(8);
            b.u(16);
            s.id = b.ue(31);
            s.high = profile == 100 || profile == 110 || profile == 122 || profile == 144;
            if (s.high || profile == 244 || profile == 44 || profile == 83 || profile == 86 || profile == 118
                    || profile == 128 || profile == 138 || profile == 139 || profile == 134 || profile == 135) {
                s.chroma = b.ue(3);
                if (s.chroma == 3) s.separatePlanes = b.flag();
                s.lumaDepth = 8 + b.ue(6);
                s.chromaDepth = 8 + b.ue(6);
                b.u(1);
                if (b.flag()) {
                    for (int i = 0; i < (s.chroma == 3 ? 12 : 8); i++) {
                        if (b.flag()) skipScaling(b, i < 6 ? 16 : 64);
                    }
                }
            }
            s.frameBits = 4 + b.ue(12);
            s.pocType = b.ue(2);
            if (s.pocType == 0) {
                s.pocBits = 4 + b.ue(12);
            } else if (s.pocType == 1) {
                s.pocDeltaZero = b.flag();
                s.pocNonRef = b.se();
                s.pocBottom = b.se();
                s.pocCycle = new int[b.ue(255)];
                for (int i = 0; i < s.pocCycle.length; i++) s.pocCycle[i] = b.se();
            }
            b.ue(16);
            s.gapsAllowed = b.flag();
            int columns = 1 + b.ue(1023);
            int rows = 1 + b.ue(1023);
            s.framesOnly = b.flag();
            if (!s.framesOnly) b.u(1);
            b.u(1);
            int factor = s.framesOnly ? 1 : 2;
            s.macroblocks = columns * rows * factor;
            s.width = columns * 16;
            s.height = rows * 16 * factor;
            if (b.flag()) {
                int unitX = s.chroma == 1 || s.chroma == 2 ? 2 : 1;
                int unitY = (s.chroma == 1 ? 2 : 1) * factor;
                s.width -= unitX * (b.ue(16384) + b.ue(16384));
                s.height -= unitY * (b.ue(16384) + b.ue(16384));
            }
            if (b.bad || s.width <= 0 || s.height <= 0) return null;
            if (b.flag()) s.readVui(b);
            return b.bad ? null : s;
        }

        private void readVui(Bits b) {
            if (b.flag()) {
                int ratio = b.u(8);
                if (ratio == 255) {
                    int w = b.u(16);
                    int h = b.u(16);
                    if (w > 0 && h > 0) {
                        sarWidth = w;
                        sarHeight = h;
                    }
                } else if (ratio < SAR.length / 2) {
                    sarWidth = SAR[ratio * 2];
                    sarHeight = SAR[ratio * 2 + 1];
                }
            }
            if (b.flag()) b.u(1);
            if (b.flag()) {
                b.u(4);
                if (b.flag()) b.u(24);
            }
            if (b.flag()) {
                b.ue(5);
                b.ue(5);
            }
            if (b.flag()) {
                tick = (long) b.u(16) << 16 | b.u(16);
                timeScale = (long) b.u(16) << 16 | b.u(16);
            }
        }

        private static final int[] SAR = {1, 1, 1, 1, 12, 11, 10, 11, 16, 11, 40, 33, 24, 11, 20, 11, 32, 11, 80, 33,
            18, 11, 15, 11, 64, 33, 160, 99, 4, 3, 3, 2, 2, 1};

        int displayWidth() {
            long w = (long) width * sarWidth / sarHeight;
            return w > 0 && w <= 0xffff ? (int) w : width;
        }

        private static void skipScaling(Bits b, int count) {
            int last = 8;
            int next = 8;
            for (int i = 0; i < count && !b.bad; i++) {
                if (next != 0) next = last + b.se() + 256 & 255;
                if (next != 0) last = next;
            }
        }
    }

    private static final class Pps {
        byte[] nal;
        int id;
        int spsId;
        boolean cabac;
        boolean orderPresent;
        int refs0;
        int refs1;
        boolean weighted;
        int bipred;
        int qp;
        boolean deblocking;
        boolean redundant;

        static Pps parse(byte[] nal) {
            if (nal.length < 2) return null;
            Bits b = new Bits(nal);
            Pps p = new Pps();
            p.nal = nal;
            p.id = b.ue(255);
            p.spsId = b.ue(31);
            p.cabac = b.flag();
            p.orderPresent = b.flag();
            // Flexible macroblock ordering is not used by cameras or phones.
            if (b.ue(7) != 0) return null;
            p.refs0 = 1 + b.ue(31);
            p.refs1 = 1 + b.ue(31);
            p.weighted = b.flag();
            p.bipred = b.u(2);
            p.qp = 26 + b.se();
            b.se();
            b.se();
            p.deblocking = b.flag();
            b.u(1);
            p.redundant = b.flag();
            return b.bad || p.bipred == 3 ? null : p;
        }
    }

    private static final class Slice {
        Sps sps;
        int refIdc;
        boolean idr;
        int firstMb;
        int ppsId;
        int frameNum;
        boolean field;
        boolean bottom;
        int idrId;
        int pocLsb;
        int pocDelta0;
        int pocDelta1;
        /* Memory management operation 5: the picture restarts numbering like an IDR picture does. */
        boolean reset;

        /* Reads the whole slice header and returns null when any value is out of range. */
        static Slice parse(byte[] nal, Params params) {
            if (nal.length < 3) return null;
            Bits b = new Bits(nal);
            Slice s = new Slice();
            s.refIdc = nal[0] >> 5 & 3;
            s.idr = (nal[0] & 31) == 5;
            s.firstMb = b.ue(1 << 20);
            int type = b.ue(9) % 5;
            s.ppsId = b.ue(255);
            if (b.bad || type > 2) return null;
            Pps pps = params.pps.get(s.ppsId);
            Sps sps = pps == null ? null : params.sps.get(pps.spsId);
            if (sps == null || s.firstMb >= sps.macroblocks) return null;
            s.sps = sps;
            if (sps.separatePlanes) b.u(2);
            s.frameNum = b.u(sps.frameBits);
            if (!sps.framesOnly) {
                s.field = b.flag();
                if (s.field) s.bottom = b.flag();
            }
            if (s.idr) {
                s.idrId = b.ue(65535);
                if (s.frameNum != 0 || type != 2 || s.refIdc == 0) return null;
            }
            if (sps.pocType == 0) {
                s.pocLsb = b.u(sps.pocBits);
                if (pps.orderPresent && !s.field) s.pocDelta0 = b.se();
            } else if (sps.pocType == 1 && !sps.pocDeltaZero) {
                s.pocDelta0 = b.se();
                if (pps.orderPresent && !s.field) s.pocDelta1 = b.se();
            }
            if (pps.redundant && b.ue(127) != 0) return null;
            boolean bidirectional = type == 1;
            if (bidirectional) b.u(1);
            int refs0 = pps.refs0;
            int refs1 = pps.refs1;
            if (type != 2) {
                if (b.flag()) {
                    refs0 = 1 + b.ue(31);
                    if (bidirectional) refs1 = 1 + b.ue(31);
                }
                skipReordering(b);
                if (bidirectional) skipReordering(b);
                if (pps.weighted && !bidirectional || pps.bipred == 1 && bidirectional) {
                    boolean colour = sps.chroma != 0 && !sps.separatePlanes;
                    b.ue(7);
                    if (colour) b.ue(7);
                    skipWeights(b, refs0, colour);
                    if (bidirectional) skipWeights(b, refs1, colour);
                }
            }
            if (s.refIdc != 0) {
                if (s.idr) {
                    b.u(2);
                } else if (b.flag()) {
                    int operation;
                    int count = 0;
                    while ((operation = b.ue(6)) != 0 && !b.bad) {
                        if (++count > 66) return null;
                        if (operation == 5) s.reset = true;
                        else b.ue(65535);
                        if (operation == 3) b.ue(65535);
                    }
                }
            }
            if (pps.cabac && type != 2) b.ue(2);
            int qp = pps.qp + b.se();
            if (qp > 51 || qp < -6 * (sps.lumaDepth - 8)) return null;
            if (pps.deblocking && b.ue(2) != 1) {
                if (Math.abs(b.se()) > 6 || Math.abs(b.se()) > 6) return null;
            }
            if (pps.cabac) {
                while (!b.aligned()) if (!b.flag()) return null;
            }
            return b.bad ? null : s;
        }

        private static void skipReordering(Bits b) {
            if (!b.flag()) return;
            for (int i = 0; i < 67 && !b.bad; i++) {
                if (b.ue(3) == 3) return;
                b.ue(1 << 17);
            }
            b.bad = true;
        }

        private static void skipWeights(Bits b, int refs, boolean colour) {
            for (int i = 0; i < refs && !b.bad; i++) {
                if (b.flag()) {
                    b.weight();
                    b.weight();
                }
                if (colour && b.flag()) for (int k = 0; k < 4; k++) b.weight();
            }
        }

        /* Distance from the frame number that must follow the last reference picture. */
        int gapAfter(int previousRef) {
            int mask = (1 << sps.frameBits) - 1;
            return frameNum - previousRef - 1 & mask;
        }

        boolean samePicture(Slice o) {
            return frameNum == o.frameNum && idr == o.idr && idrId == o.idrId && field == o.field && bottom == o.bottom
                    && pocLsb == o.pocLsb && pocDelta0 == o.pocDelta0 && pocDelta1 == o.pocDelta1
                    && (refIdc == 0) == (o.refIdc == 0);
        }

        /* Whether this is the second field of the frame that {@code o} opened. */
        boolean completes(Slice o) {
            return field && o.field && bottom != o.bottom && frameNum == o.frameNum && !idr;
        }
    }

    /* Bit reader that skips emulation prevention bytes and starts after the NAL header byte. */
    private static final class Bits {
        final byte[] d;
        int at = 1;
        int bit;
        int zeros;
        boolean bad;

        Bits(byte[] d) {
            this.d = d;
        }

        int u(int count) {
            int value = 0;
            while (count-- > 0) value = value << 1 | bit();
            return value;
        }

        private int bit() {
            if (bit == 0 && at < d.length && zeros >= 2 && d[at] == 3) {
                at++;
                zeros = 0;
            }
            if (at >= d.length) {
                bad = true;
                return 0;
            }
            int value = d[at] >> 7 - bit & 1;
            if (++bit == 8) {
                bit = 0;
                zeros = d[at] == 0 ? zeros + 1 : 0;
                at++;
            }
            return value;
        }

        boolean flag() {
            return bit() != 0;
        }

        boolean aligned() {
            return bit == 0;
        }

        int ue(int max) {
            int zeros = 0;
            while (!bad && bit() == 0) {
                if (++zeros > 30) bad = true;
            }
            if (bad) return 0;
            int value = (1 << zeros) - 1 + u(zeros);
            if (value > max) bad = true;
            return bad ? 0 : value;
        }

        int se() {
            int code = ue(Integer.MAX_VALUE - 1);
            return (code & 1) != 0 ? (code >> 1) + 1 : -(code >> 1);
        }

        void weight() {
            int value = se();
            if (value < -128 || value > 127) bad = true;
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Bytes

    /* Forward-moving cache over a source. */
    private static final class Window {
        final Source in;
        final byte[] buffer;
        final long size;
        long start;
        int length;

        Window(Source in, int capacity) {
            this.in = in;
            this.size = in.size();
            buffer = new byte[capacity];
        }

        int get(long p) throws IOException {
            long i = p - start;
            if (i < 0 || i >= length) {
                load(p);
                i = 0;
            }
            return buffer[(int) i] & 255;
        }

        private void load(long p) throws IOException {
            if (p < 0 || p >= size) throw new EOFException();
            int count = (int) Math.min(buffer.length, size - p);
            length = 0;
            in.read(p, buffer, 0, count);
            start = p;
            length = count;
        }

        byte[] bytes(long p, int count) throws IOException {
            if (p < start || p + count > start + length) load(p);
            if (count > length) throw new EOFException();
            int from = (int) (p - start);
            return Arrays.copyOfRange(buffer, from, from + count);
        }
    }

    /* Read-only concatenation of ranges of a source and generated bytes. */
    private static final class Composite implements Source {
        private boolean videoOnly;
        @Override public boolean videoOnly() { return videoOnly; }

        private final List<Object> parts = new ArrayList<>();
        private final LongList partStart = new LongList();
        private final LongList partFrom = new LongList();
        private long size;

        void add(byte[] bytes) {
            put(bytes, 0, bytes.length);
        }

        void add(Source source, long from, long length) {
            put(source, from, length);
        }

        private void put(Object part, long from, long length) {
            if (length <= 0) return;
            parts.add(part);
            partStart.add(size);
            partFrom.add(from);
            size += length;
        }

        @Override
        public long size() {
            return size;
        }

        @Override
        public void read(long position, byte[] dest, int offset, int length) throws IOException {
            if (offset < 0 || length < 0 || length > dest.length - offset) throw new IndexOutOfBoundsException();
            if (position < 0 || position > size - length) throw new EOFException();
            for (int i = 0; i < parts.size() && length > 0; i++) {
                long end = i + 1 < parts.size() ? partStart.a[i + 1] : size;
                if (position >= end) continue;
                int count = (int) Math.min(length, end - position);
                long from = partFrom.a[i] + position - partStart.a[i];
                Object part = parts.get(i);
                if (part instanceof byte[]) System.arraycopy((byte[]) part, (int) from, dest, offset, count);
                else ((Source) part).read(from, dest, offset, count);
                position += count;
                offset += count;
                length -= count;
            }
        }
    }

    private static final class LongList {
        long[] a = new long[64];
        int size;

        void add(long value) {
            if (size == a.length) a = Arrays.copyOf(a, size * 2);
            a[size++] = value;
        }
    }

    /* Big-endian writer for boxes. */
    private static final class Out {
        private final ByteArrayOutputStream b = new ByteArrayOutputStream();

        Out i8(int v) {
            b.write(v);
            return this;
        }

        Out i16(int v) {
            return i8(v >> 8).i8(v);
        }

        Out i32(int v) {
            return i16(v >> 16).i16(v);
        }

        Out i64(long v) {
            return i32((int) (v >> 32)).i32((int) v);
        }

        Out zero(int count) {
            while (count-- > 0) b.write(0);
            return this;
        }

        Out raw(byte[] v) {
            b.write(v, 0, v.length);
            return this;
        }

        Out box(int type, byte[] body) {
            return i32(body.length + 8).i32(type).raw(body);
        }

        byte[] done() {
            return b.toByteArray();
        }
    }

    private static int getInt(byte[] d, int p) {
        return (d[p] & 255) << 24 | (d[p + 1] & 255) << 16 | (d[p + 2] & 255) << 8 | d[p + 3] & 255;
    }

    private static long getLong(byte[] d, int p) {
        return (long) getInt(d, p) << 32 | getInt(d, p + 4) & 0xffffffffL;
    }

    private static void putInt(byte[] d, int p, int v) {
        d[p] = (byte) (v >> 24);
        d[p + 1] = (byte) (v >> 16);
        d[p + 2] = (byte) (v >> 8);
        d[p + 3] = (byte) v;
    }

    private static void putLong(byte[] d, int p, long v) {
        putInt(d, p, (int) (v >> 32));
        putInt(d, p + 4, (int) v);
    }
}
