package com.apex.drive;

import android.content.res.AssetManager;
import android.opengl.GLES30;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

/**
 * تضاريس حقيقية من نموذج ارتفاعات رقمي (DEM) حقيقي — Dolomites / Val di Fassa.
 *
 * الملف world/heightmap.bin  (AHM2):
 *   "AHM2" | int32 n | float step | float base | uint16[n*n] ارتفاع بالسنتيمتر | uint8[n*n] إضاءة مُخبوزة
 *
 * الشبكة تُقسَّم إلى قطع (chunks) لبناء VBOs صغيرة الحجم (ذاكرة منخفضة أثناء البناء)
 * مع إمكانية استبعاد القطع البعيدة عن الكاميرا.
 */
public final class Terrain {

    public int n;                 // ‏عدد العقد في كل اتجاه
    public float step;            // ‏المسافة بين العقد (م)
    public float base;            // ‏إزاحة الارتفاع
    public float minX, minZ;      // ‏إحداثيات أول عقدة
    public float[] h;             // ‏الارتفاعات (م) — h[row*n+col]، row=z col=x
    public byte[] shade;          // ‏إضاءة مُخبوزة 0..255
    public int chunkCells;        // ‏خلايا كل قطعة
    public float yOffset;         // ‏إزاحة رأسية
    public float drawDistance = 2000f;

    public int[] vao, vbo, ibo, count;
    public int nchunks;
    public int cu, cv;            // ‏عدد القطع في كل اتجاه

    public static Terrain load(AssetManager am, String name, int chunkCells, float yOffset) {
        try {
            InputStream in = am.open(name);
            byte[] d = AudioEngine.readAll(in);
            in.close();
            if (d.length < 20 || d[0] != 'A' || d[1] != 'H' || d[2] != 'M' || d[3] != '2') return null;
            ByteBuffer bb = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
            Terrain t = new Terrain();
            t.n = bb.getInt(4);
            t.step = bb.getFloat(8);
            t.base = bb.getFloat(12);
            int nn = t.n * t.n;
            t.h = new float[nn];
            for (int i = 0; i < nn; i++) t.h[i] = bb.getShort(16 + i * 2) / 100f + t.base;
            t.shade = new byte[nn];
            int off = 16 + nn * 2;
            for (int i = 0; i < nn; i++) t.shade[i] = d[off + i];
            t.chunkCells = chunkCells;
            t.yOffset = yOffset;
            float half = (t.n - 1) * t.step * 0.5f;
            t.minX = -half;
            t.minZ = -half;
            return t;
        } catch (Throwable e) {
            return null;
        }
    }

    public int tris() { return 2 * (n - 1) * (n - 1); }

    /** ارتفاع التضاريس عند نقطة عالمية (bilinear). */
    public float heightAt(float x, float z) {
        float fx = (x - minX) / step, fz = (z - minZ) / step;
        if (fx < 0 || fz < 0 || fx >= n - 1 || fz >= n - 1) return Float.NaN;
        int ix = (int) fx, iz = (int) fz;
        float ax = fx - ix, az = fz - iz;
        int i0 = iz * n + ix;
        float h00 = h[i0], h10 = h[i0 + 1], h01 = h[i0 + n], h11 = h[i0 + n + 1];
        return (h00 * (1 - ax) * (1 - az) + h10 * ax * (1 - az)
                + h01 * (1 - ax) * az + h11 * ax * az) + yOffset;
    }

    /** يبني VBOs لكل قطعة. يجب استدعاؤه على خيط OpenGL. */
    public void build() {
        int cells = chunkCells;
        cu = (int) Math.ceil((n - 1) / (float) cells);
        cv = cu;
        nchunks = cu * cv;
        vao = new int[nchunks];
        vbo = new int[nchunks];
        ibo = new int[nchunks];
        count = new int[nchunks];
        GLES30.glGenVertexArrays(nchunks, vao, 0);
        GLES30.glGenBuffers(nchunks, vbo, 0);
        GLES30.glGenBuffers(nchunks, ibo, 0);

        int verts = (cells + 1) * (cells + 1);
        float[] vb = new float[verts * 9];
        short[] ib = new short[cells * cells * 6];

        for (int cz = 0; cz < cv; cz++) {
            for (int cx = 0; cx < cu; cx++) {
                int ci = cz * cu + cx;
                int vcount = 0;
                for (int jz = 0; jz <= cells; jz++) {
                    int gz = cz * cells + jz;
                    if (gz > n - 1) gz = n - 1;
                    for (int jx = 0; jx <= cells; jx++) {
                        int gx = cx * cells + jx;
                        if (gx > n - 1) gx = n - 1;
                        int gi = gz * n + gx;
                        float px = minX + gx * step;
                        float pz = minZ + gz * step;
                        float py = h[gi] + yOffset;
                        // ‏العمودي من الفروق المركزية
                        int gxm = Math.max(0, gx - 1), gxp = Math.min(n - 1, gx + 1);
                        int gzm = Math.max(0, gz - 1), gzp = Math.min(n - 1, gz + 1);
                        float dhdx = (h[gz * n + gxp] - h[gz * n + gxm]) / ((gxp - gxm) * step);
                        float dhdz = (h[gzp * n + gx] - h[gzm * n + gx]) / ((gzp - gzm) * step);
                        float nx = -dhdx, ny = 1f, nz2 = -dhdz;
                        float ln = (float) Math.sqrt(nx * nx + 1 + nz2 * nz2);
                        nx /= ln; ny /= ln; nz2 /= ln;
                        int o = vcount * 9;
                        vb[o] = px; vb[o + 1] = py; vb[o + 2] = pz;
                        vb[o + 3] = nx; vb[o + 4] = ny; vb[o + 5] = nz2;
                        vb[o + 6] = (shade[gi] & 0xff) / 255f;
                        vb[o + 7] = gx * step;
                        vb[o + 8] = gz * step;
                        vcount++;
                    }
                }
                int ic = 0;
                for (int jz = 0; jz < cells; jz++) {
                    for (int jx = 0; jx < cells; jx++) {
                        int a = jz * (cells + 1) + jx;
                        int b = a + 1;
                        int c = a + (cells + 1);
                        int d = c + 1;
                        ib[ic++] = (short) a;
                        ib[ic++] = (short) c;
                        ib[ic++] = (short) b;
                        ib[ic++] = (short) b;
                        ib[ic++] = (short) c;
                        ib[ic++] = (short) d;
                    }
                }
                count[ci] = ic;
                upload(ci, vb, vcount * 9, ib, ic);
            }
        }
    }

    void upload(int ci, float[] vb, int floats, short[] ib, int icount) {
        FloatBuffer fb = ByteBuffer.allocateDirect(floats * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(vb, 0, floats).position(0);
        GLES30.glBindVertexArray(vao[ci]);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[ci]);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, floats * 4, fb, GLES30.GL_STATIC_DRAW);
        int stride = 9 * 4;
        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0);
        GLES30.glEnableVertexAttribArray(1);
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 12);
        GLES30.glEnableVertexAttribArray(2);
        GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, stride, 24);
        GLES30.glEnableVertexAttribArray(3);
        GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, stride, 28);
        ShortBuffer sb = ByteBuffer.allocateDirect(icount * 2).order(ByteOrder.nativeOrder()).asShortBuffer();
        sb.put(ib, 0, icount).position(0);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo[ci]);
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, icount * 2, sb, GLES30.GL_STATIC_DRAW);
        GLES30.glBindVertexArray(0);
    }

    /** يرسم القطع القريبة فقط. */
    public void draw(float camX, float camZ, float camDirX, float camDirZ) {
        if (vao == null) return;
        float dd = drawDistance;
        for (int cz = 0; cz < cv; cz++) {
            for (int cx = 0; cx < cu; cx++) {
                int ci = cz * cu + cx;
                float ccx = minX + (cx * chunkCells + chunkCells * 0.5f) * step;
                float ccz = minZ + (cz * chunkCells + chunkCells * 0.5f) * step;
                float dx = ccx - camX, dz = ccz - camZ;
                float d = (float) Math.sqrt(dx * dx + dz * dz);
                if (d > dd) continue;
                // ‏استبعاد ما خلف الكاميرا
                if (d > 60f && (dx * camDirX + dz * camDirZ) < -d * 0.35f) continue;
                GLES30.glBindVertexArray(vao[ci]);
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, count[ci], GLES30.GL_UNSIGNED_SHORT, 0);
            }
        }
        GLES30.glBindVertexArray(0);
    }
}
