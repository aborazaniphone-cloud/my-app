package com.aborazan.tasmee;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * The byte offset of every MPEG audio frame of an MP3 file, so a time can be turned into an exact
 * byte position. Variable bit rate files without a seek table (some of the reciters' surah files)
 * otherwise seek only roughly, and «لقّني» would start on the wrong word.
 * Every frame of a file has the same duration (its sample rate and layer don't change), so the
 * frame holding time t is simply t / frameMs.
 */
final class Mp3Index {
    final int[] offsets;   // byte offset of each audio frame
    final float frameMs;   // duration of one frame

    private Mp3Index(int[] offsets, float frameMs) { this.offsets = offsets; this.frameMs = frameMs; }

    /** The frame holding time ms (clamped to the file). */
    int frameAt(int ms) {
        int k = (int) (ms / frameMs);
        return Math.max(0, Math.min(offsets.length - 1, k));
    }

    private static final int[] BR1 = {0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320};
    private static final int[] BR2 = {0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160};
    private static final int[][] SR = {{11025, 12000, 8000}, null, {22050, 24000, 16000}, {44100, 48000, 32000}};

    /** Frame size in bytes of a layer III header at b, or 0 when it isn't one; out[0] gets the samples per frame, out[1] the rate. */
    private static int frameSize(int b1, int b2, int b3, int[] out) {
        if (b1 != 0xFF || (b2 & 0xE0) != 0xE0) return 0;
        int ver = (b2 >> 3) & 3, layer = (b2 >> 1) & 3, bri = b3 >> 4, sri = (b3 >> 2) & 3, pad = (b3 >> 1) & 1;
        if (ver == 1 || layer != 1 || bri == 0 || bri == 15 || sri == 3) return 0;
        int sr = SR[ver][sri];
        boolean v1 = ver == 3;
        int kbps = v1 ? BR1[bri] : BR2[bri];
        out[0] = v1 ? 1152 : 576;
        out[1] = sr;
        return (v1 ? 144000 : 72000) * kbps / sr + pad;
    }

    /** Reads the index kept next to the file, or scans the file and keeps it. Null if it holds no MP3 frames. */
    static Mp3Index of(File f) {
        File idx = new File(f.getPath() + ".idx");
        if (idx.isFile() && idx.lastModified() >= f.lastModified()) {
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(idx)))) {
                float ms = in.readFloat();
                int n = in.readInt();
                int[] o = new int[n];
                for (int i = 0; i < n; i++) o[i] = in.readInt();
                if (n > 0 && ms > 0) return new Mp3Index(o, ms);
            } catch (IOException ignored) { }
        }
        Mp3Index m = scan(f);
        if (m != null) {
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(idx)))) {
                out.writeFloat(m.frameMs);
                out.writeInt(m.offsets.length);
                for (int o : m.offsets) out.writeInt(o);
            } catch (IOException e) { idx.delete(); }
        }
        return m;
    }

    static Mp3Index scan(File f) {
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            long len = r.length();
            byte[] buf = new byte[1 << 20];
            long bufAt = 0;
            int bufLen = r.read(buf, 0, buf.length);
            if (bufLen < 10) return null;
            long p = 0;
            if (buf[0] == 'I' && buf[1] == 'D' && buf[2] == '3') {
                p = 10 + (((buf[6] & 0x7f) << 21) | ((buf[7] & 0x7f) << 14) | ((buf[8] & 0x7f) << 7) | (buf[9] & 0x7f));
                if ((buf[5] & 0x10) != 0) p += 10; // footer
            }
            int[] offs = new int[1 << 16];
            int n = 0, spf = 0, rate = 0;
            int[] info = new int[2], next = new int[2];
            while (p + 4 <= len) {
                if (p < bufAt || p + 8 > bufAt + bufLen) {
                    r.seek(p);
                    bufAt = p;
                    bufLen = r.read(buf, 0, buf.length);
                    if (bufLen < 4) break;
                }
                int i = (int) (p - bufAt);
                int size = frameSize(buf[i] & 0xFF, buf[i + 1] & 0xFF, buf[i + 2] & 0xFF, info);
                // a real frame: same layout as the first one, and another frame (or the end) right after it
                boolean ok = size > 4 && (spf == 0 || (info[0] == spf && info[1] == rate));
                if (ok && p + size + 3 < len) {
                    long q = p + size;
                    int b1, b2, b3;
                    if (q + 3 < bufAt + bufLen) { int j = (int) (q - bufAt); b1 = buf[j] & 0xFF; b2 = buf[j + 1] & 0xFF; b3 = buf[j + 2] & 0xFF; }
                    else { r.seek(q); b1 = r.read(); b2 = r.read(); b3 = r.read(); r.seek(bufAt + bufLen); }
                    ok = frameSize(b1, b2, b3, next) > 4 || (b1 == 'T' && b2 == 'A' && b3 == 'G');
                }
                if (!ok) { p++; continue; }
                if (spf == 0) { spf = info[0]; rate = info[1]; }
                if (n == offs.length) { int[] g = new int[offs.length * 2]; System.arraycopy(offs, 0, g, 0, n); offs = g; }
                offs[n++] = (int) p;
                p += size;
            }
            if (n == 0) return null;
            int[] o = new int[n];
            System.arraycopy(offs, 0, o, 0, n);
            return new Mp3Index(o, spf * 1000f / rate);
        } catch (IOException e) {
            return null;
        }
    }
}
