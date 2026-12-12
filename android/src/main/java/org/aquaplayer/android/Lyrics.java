package org.aquaplayer.android;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import java.util.regex.*;

final class Lyrics {
    static final int LIMIT = 512 * 1024;
    static final Pattern TIME = Pattern.compile("\\[(\\d{1,5}):([0-5]\\d)(?:[.:](\\d{1,6}))?\\]");
    static final Pattern OFFSET = Pattern.compile("\\[offset:([+-]?\\d{1,9})\\]", Pattern.CASE_INSENSITIVE);
    final List<Cue> cues = new ArrayList<>();
    static final class Cue {
        final long time;
        final String line;
        Cue(long time, String line) { this.time = time; this.line = line; }
    }

    static Lyrics parse(InputStream stream) throws IOException {
        Lyrics result = new Lyrics();
        String content = new String(read(stream, LIMIT), StandardCharsets.UTF_8).replaceFirst("^\\uFEFF", "");
        long offset = 0;
        boolean hasText = false;
        for (String line : content.split("\\r\\n|\\r|\\n")) {
            Matcher adjustment = OFFSET.matcher(line.trim());
            if (adjustment.matches()) { offset = Long.parseLong(adjustment.group(1)); continue; }
            Matcher m = TIME.matcher(line);
            List<Long> times = new ArrayList<>();
            int start = 0;
            while (m.find() && m.start() == start) {
                String fraction = m.group(3);
                long millis = fraction == null ? 0 : Long.parseLong((fraction + "000").substring(0, 3));
                times.add(Long.parseLong(m.group(1)) * 60000 + Long.parseLong(m.group(2)) * 1000 + millis);
                start = m.end();
            }
            if (times.isEmpty()) continue;
            String text = line.substring(start).replaceAll("<\\d+:\\d+(?:[.:]\\d+)?>", "").trim();
            hasText |= !text.isEmpty();
            for (long time : times) result.cues.add(new Cue(time, text));
        }
        if (!hasText) result.cues.clear();
        for (int i = 0; i < result.cues.size(); i++) {
            Cue cue = result.cues.get(i);
            result.cues.set(i, new Cue(cue.time - offset, cue.line));
        }
        result.cues.sort(Comparator.comparingLong(cue -> cue.time));
        return result;
    }

    int current(long position) {
        int low = 0, high = cues.size();
        while (low < high) {
            int middle = (low + high) / 2;
            if (cues.get(middle).time <= position) low = middle + 1;
            else high = middle;
        }
        return low - 1;
    }

    static byte[] read(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        while (output.size() < limit) {
            int n = input.read(buffer, 0, Math.min(buffer.length, limit - output.size()));
            if (n <= 0) break;
            output.write(buffer, 0, n);
        }
        return output.toByteArray();
    }

    static String embedded(InputStream input) throws IOException {
        byte[] header = read(input, 10);
        if (header.length < 10) return "";
        if (header[0] == 'I' && header[1] == 'D' && header[2] == '3') {
            int version = header[3];
            if ((version != 3 && version != 4) || (header[5] & 0xc0) != 0) return "";
            ByteBuffer frames = ByteBuffer.wrap(read(input, Math.min(LIMIT, syncSize(header, 6))));
            while (frames.remaining() >= 10) {
                byte[] frame = new byte[10];
                frames.get(frame);
                int length = version == 4 ? syncSize(frame, 4) : ByteBuffer.wrap(frame,4,4).getInt();
                if (length <= 0 || length > frames.remaining()) break;
                String type = new String(frame, 0, 4, StandardCharsets.US_ASCII);
                if ((type.equals("USLT") || type.equals("TXXX")) && frame[9] == 0) {
                    byte[] value = new byte[length];
                    frames.get(value);
                    int textStart = type.equals("USLT") ? 4 : 1;
                    if (value.length <= textStart || (value[0] & 255) > 3) continue;
                    Charset[] formats = {StandardCharsets.ISO_8859_1, StandardCharsets.UTF_16,
                        StandardCharsets.UTF_16BE, StandardCharsets.UTF_8};
                    int unit = value[0] == 1 || value[0] == 2 ? 2 : 1;
                    for (int i = textStart; i + unit <= length; i += unit) {
                        if (value[i] == 0 && (unit == 1 || value[i + 1] == 0)) {
                            if (type.equals("TXXX")) {
                                String name = new String(value, textStart, i - textStart, formats[value[0]]);
                                if (!lyricTag(name)) break;
                            }
                            int start = i + unit;
                            if (start < length)
                                return new String(value, start, length - start, formats[value[0]]).replace("\u0000", "");
                        }
                    }
                    continue;
                }
                frames.position(frames.position() + length);
            }
        } else if (new String(header, 0, 4, StandardCharsets.US_ASCII).equals("fLaC")) {
            InputStream blocks = new SequenceInputStream(new ByteArrayInputStream(header,4,6), input);
            int budget = LIMIT;
            while (budget > 4) {
                byte[] block = read(blocks, 4);
                if (block.length != 4) break;
                int length = ((block[1]&255)<<16) | ((block[2]&255)<<8) | (block[3]&255);
                if (length > budget - 4) break;
                byte[] data = read(blocks, length);
                if ((block[0]&127) == 4) return comments(data);
                budget -= length + 4;
                if ((block[0]&128) != 0) break;
            }
        }
        return "";
    }

    private static int syncSize(byte[] b, int i) {
        return ((b[i]&127)<<21) | ((b[i+1]&127)<<14) | ((b[i+2]&127)<<7) | (b[i+3]&127);
    }

    private static String comments(byte[] data) {
        ByteBuffer values = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if (values.remaining() < 4) return "";
        int vendor = values.getInt();
        if (vendor < 0 || vendor > values.remaining() - 4) return "";
        values.position(values.position() + vendor);
        int count = values.getInt();
        while (count-- > 0 && values.remaining() >= 4) {
            int length = values.getInt();
            if (length <= 0 || length > values.remaining()) break;
            String tag = new String(data, values.position(), length, StandardCharsets.UTF_8);
            int equals = tag.indexOf('=');
            if (equals > 0) {
                String name = tag.substring(0, equals);
                if (lyricTag(name))
                    return tag.substring(equals + 1);
            }
            values.position(values.position() + length);
        }
        return "";
    }

    private static boolean lyricTag(String name) {
        return name.equalsIgnoreCase("LYRICS") || name.equalsIgnoreCase("UNSYNCEDLYRICS");
    }
}
