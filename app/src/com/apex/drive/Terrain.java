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
    public float[] cyMin, cyMax;  // ‏حدود ارتفاع كل قطعة (للاستبعاد المخروطي)
    /** نصف ضلع المربع الذي تغطيه التضاريس القريبة: لا نرسم قطع البعيدة داخله (كانت تتقاطع معها). */
    public float innerHalf = 0f;
    /** إزاحة تمتد بها الحلقة الخارجية لتبلغ ما بعد مستوى القطع البعيد (تمنع فجوة سماء تحت الأفق). */
    public float skirtExt = 0f;
    public Terrain stitchFrom;   // تضاريس أدقّ نأخذ منها الارتفاعات في منطقة التداخل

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
        cyMin = new float[nchunks];
        cyMax = new float[nchunks];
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
                float ylo = Float.MAX_VALUE, yhi = -Float.MAX_VALUE;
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
                        // ---- خياطة: داخل تغطية التضاريس الأدقّ نأخذ ارتفاعها بالضبط
                        //      (كان الفرق يصل 44 م ⇒ تبادل عمق ونقاط متناثرة على الأفق)
                        if (stitchFrom != null) {
                            float hh = stitchFrom.heightAt(px, pz);
                            // ننزل قليلاً تحت السطح الأدقّ حتى لا يتقاطعا في نفس المستوى
                            // (سطحان متطابقان = تبادل عمق منقّط). 30 سم على بعد ~950 م غير مرئي.
                            if (!Float.isNaN(hh)) py = hh - 0.30f;
                        }
                        // ---- تنّورة: الحلقة الخارجية تُمطّ خارجاً بنفس ارتفاعها
                        if (skirtExt > 0f) {
                            if (gx == n - 1) px += skirtExt;
                            else if (gx == 0) px -= skirtExt;
                            if (gz == n - 1) pz += skirtExt;
                            else if (gz == 0) pz -= skirtExt;
                        }
                        // ‏العمودي من الفروق المركزية
                        int gxm = Math.max(0, gx - 1), gxp = Math.min(n - 1, gx + 1);
                        int gzm = Math.max(0, gz - 1), gzp = Math.min(n - 1, gz + 1);
                        float dhdx = (h[gz * n + gxp] - h[gz * n + gxm]) / ((gxp - gxm) * step);
                        float dhdz = (h[gzp * n + gx] - h[gzm * n + gx]) / ((gzp - gzm) * step);
                        float nx = -dhdx, ny = 1f, nz2 = -dhdz;
                        float ln = (float) Math.sqrt(nx * nx + 1 + nz2 * nz2);
                        nx /= ln; ny /= ln; nz2 /= ln;
                        if (py < ylo) ylo = py;
                        if (py > yhi) yhi = py;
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
                cyMin[ci] = ylo - 1.5f;
                cyMax[ci] = yhi + 1.5f;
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

    /** مستويات المخروط الستة من مصفوفة العرض×الإسقاط (عمودية). */
    public static void frustumPlanes(float[] m, float[] p) {
        // ‏p: 6 مستويات × 4 (a,b,c,d)
        float[] r0 = {m[0], m[4], m[8], m[12]};
        float[] r1 = {m[1], m[5], m[9], m[13]};
        float[] r2 = {m[2], m[6], m[10], m[14]};
        float[] r3 = {m[3], m[7], m[11], m[15]};
        float[][] pl = new float[6][4];
        for (int i = 0; i < 4; i++) {
            pl[0][i] = r3[i] + r0[i];   // يسار
            pl[1][i] = r3[i] - r0[i];   // يمين
            pl[2][i] = r3[i] + r1[i];   // أسفل
            pl[3][i] = r3[i] - r1[i];   // أعلى
            pl[4][i] = r3[i] + r2[i];   // قريب
            pl[5][i] = r3[i] - r2[i];   // بعيد
        }
        for (int k = 0; k < 6; k++) {
            float n = (float) Math.sqrt(pl[k][0] * pl[k][0] + pl[k][1] * pl[k][1] + pl[k][2] * pl[k][2]);
            if (n < 1e-6f) n = 1f;
            for (int i = 0; i < 4; i++) p[k * 4 + i] = pl[k][i] / n;
        }
    }

    static boolean boxOutside(float[] p, float x0, float y0, float z0, float x1, float y1, float z1) {
        for (int k = 0; k < 6; k++) {
            float a = p[k * 4], b = p[k * 4 + 1], c = p[k * 4 + 2], d = p[k * 4 + 3];
            // ‏رأس "الموجب": أقرب نقطة للمستوى
            float px = a >= 0 ? x1 : x0;
            float py = b >= 0 ? y1 : y0;
            float pz = c >= 0 ? z1 : z0;
            if (a * px + b * py + c * pz + d < 0f) return true;
        }
        return false;
    }

    /** يرسم القطع المرئية فقط (استبعاد مسافة + مخروط رؤية حقيقي). */
    public void draw(float camX, float camZ, float camDirX, float camDirZ) {
        draw(camX, camZ, camDirX, camDirZ, null);
    }


    /** رسم عمق فقط لخرائط الظلال — مع استبعاد القطع خارج مدى الطبقة. */
    public void drawShadow(float camX, float camZ, float maxDist) {
        if (vao == null) return;
        float ext = chunkCells * step;
        float md = maxDist;
        for (int cz = 0; cz < cv; cz++) {
            for (int cx = 0; cx < cu; cx++) {
                int ci = cz * cu + cx;
                float ccx = minX + (cx * chunkCells + chunkCells * 0.5f) * step;
                float ccz = minZ + (cz * chunkCells + chunkCells * 0.5f) * step;
                float dx = ccx - camX, dz = ccz - camZ;
                if (dx * dx + dz * dz > md * md) continue;
                GLES30.glBindVertexArray(vao[ci]);
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, count[ci], GLES30.GL_UNSIGNED_SHORT, 0);
            }
        }
        GLES30.glBindVertexArray(0);
    }

    public void draw(float camX, float camZ, float camDirX, float camDirZ, float[] frustum) {
        if (vao == null) return;
        float dd = drawDistance;
        float ext = chunkCells * step;
        for (int cz = 0; cz < cv; cz++) {
            for (int cx = 0; cx < cu; cx++) {
                int ci = cz * cu + cx;
                float ccx = minX + (cx * chunkCells + chunkCells * 0.5f) * step;
                float ccz = minZ + (cz * chunkCells + chunkCells * 0.5f) * step;
                float dx = ccx - camX, dz = ccz - camZ;
                float d = (float) Math.sqrt(dx * dx + dz * dz);
                if (d > dd) continue;
                // لا نرسم ما تغطيه التضاريس الأدقّ (كان تراكباً بنسبة 12.7% بفرق يصل 44 م)
                if (innerHalf > 0f) {
                    float x0 = minX + cx * ext, z0 = minZ + cz * ext;
                    if (x0 >= -innerHalf && x0 + ext <= innerHalf
                            && z0 >= -innerHalf && z0 + ext <= innerHalf) continue;
                }
                if (frustum != null) {
                    float x0 = minX + cx * ext, z0 = minZ + cz * ext;
                    float hi = (cyMax != null ? cyMax[ci] : 3000f);
                    float lo = (cyMin != null ? cyMin[ci] : -1000f);
                    if (boxOutside(frustum, x0, lo, z0, x0 + ext, hi, z0 + ext)) continue;
                }
                GLES30.glBindVertexArray(vao[ci]);
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, count[ci], GLES30.GL_UNSIGNED_SHORT, 0);
            }
        }
        GLES30.glBindVertexArray(0);
    }
}
