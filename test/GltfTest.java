package com.apex.drive;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Paths;
import javax.imageio.ImageIO;

/**
 * اختبار مُحمِّل glTF على JVM + مُصيّر برمجي بسيط (z-buffer + نسيج) لإثبات أن المجسمات تُقرأ صحيحة.
 * مخرجات: إحصاءات + صور PNG.
 */
public class GltfTest {

    public static void main(String[] args) throws Exception {
        String dir = "app/assets/cars/";
        String[] names = {"hot-hatchback", "rear-engine-sports-coupe", "mid-engine-supercar"};
        for (String n : names) {
            byte[] d = Files.readAllBytes(Paths.get(dir + n + ".glb"));
            long t0 = System.nanoTime();
            Gltf.Model m = Gltf.load(d);
            double ms = (System.nanoTime() - t0) / 1e6;
            System.out.println("=== " + n + "  (" + d.length / 1024 + " KB, تحميل " + String.format("%.0f", ms) + " مللي)");
            System.out.println("  شبكات: " + m.meshes.length + " | عقد: " + m.nodes.length
                    + " | مواد: " + m.mats.length + " | صور: " + m.images.length
                    + " | مثلثات: " + m.totalTris());
            System.out.println("  حقوق: " + m.copyright);
            for (Gltf.Node nd : m.nodes)
                if (nd.mesh >= 0 && nd.name.startsWith("Wheel"))
                    System.out.println("  " + nd.name + " → mesh " + nd.mesh + " عند "
                            + String.format("[%.3f %.3f %.3f]", nd.t[0], nd.t[1], nd.t[2]));
            // تحقق من الصور
            int okImg = 0;
            for (byte[] im : m.images) {
                if (im == null) continue;
                BufferedImage bi = ImageIO.read(new ByteArrayInputStream(im));
                if (bi != null) okImg++;
            }
            System.out.println("  صور فُكَّت بنجاح: " + okImg + "/" + m.images.length);
            // تحقق هندسي: أبعاد الجسم بالمتر
            Gltf.Mesh body = m.meshes[0];
            System.out.println("  أبعاد الجسم: " + String.format("%.2f × %.2f × %.2f م",
                    body.max[0] - body.min[0], body.max[2] - body.min[2], body.max[1] - body.min[1]));
            render(m, "/home/user/apex_mobile/docs/model-" + n + ".png", 900, 520);
        }
    }

    /* ================= مُصيّر برمجي ================= */
    static void render(Gltf.Model m, String out, int W, int H) throws Exception {
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        float[] zb = new float[W * H];
        java.util.Arrays.fill(zb, Float.MAX_VALUE);
        for (int i = 0; i < W * H; i++) img.setRGB(i % W, i / W, 0x20262E);

        // فك النسيج لكل صورة
        BufferedImage[] tex = new BufferedImage[m.images.length];
        int[][] texPix = new int[m.images.length][];
        for (int i = 0; i < m.images.length; i++) {
            if (m.images[i] == null) continue;
            try {
                BufferedImage bi = ImageIO.read(new ByteArrayInputStream(m.images[i]));
                if (bi == null) continue;
                tex[i] = bi;
                int w = bi.getWidth(), h = bi.getHeight();
                int[] px = new int[w * h];
                bi.getRGB(0, 0, w, h, px, 0, w);
                texPix[i] = px;
            } catch (Exception ignored) { }
        }

        // كاميرا 3/4 أمامية
        float yaw = 0.72f, pitch = 0.26f, dist = 7.2f, cy = 0.72f;
        float[] eye = {(float) (Math.sin(yaw) * Math.cos(pitch) * dist), cy + (float) (Math.sin(pitch) * dist),
                (float) (Math.cos(yaw) * Math.cos(pitch) * dist)};
        float[] tgt = {0, 0.72f, 0};
        float[] f = norm(sub(tgt, eye));
        float[] rgt = norm(cross(f, new float[]{0, 1, 0}));
        float[] up = cross(rgt, f);
        float fov = 46f * (float) Math.PI / 180f, focal = (H / 2f) / (float) Math.tan(fov / 2);
        float[] light = norm(new float[]{0.45f, 0.62f, 0.55f});

        for (Gltf.Node node : m.nodes) {
          if (node.mesh < 0) continue;
          float[] nm = nodeMatrix(node);
          Gltf.Mesh mesh = m.meshes[node.mesh];
            for (Gltf.Prim p : mesh.prims) {
                Gltf.Mat mat = (p.material >= 0 && p.material < m.mats.length) ? m.mats[p.material] : new Gltf.Mat();
                float[] base = mat.baseColor.clone();
                int[] pix = null;
                int tw = 0, th = 0;
                if (mat.baseImage >= 0 && mat.baseImage < texPix.length && texPix[mat.baseImage] != null) {
                    pix = texPix[mat.baseImage];
                    tw = tex[mat.baseImage].getWidth();
                    th = tex[mat.baseImage].getHeight();
                }
                for (int t = 0; t + 2 < p.icount; t += 3) {
                    int i0 = p.idx[t], i1 = p.idx[t + 1], i2 = p.idx[t + 2];
                    float[] v0 = mul(nm, vtx(p, i0)), v1 = mul(nm, vtx(p, i1)), v2 = mul(nm, vtx(p, i2));
                    float[] n = norm(cross(sub(v1, v0), sub(v2, v0)));
                    float lam = Math.max(0f, n[0] * light[0] + n[1] * light[1] + n[2] * light[2]);
                    float amb = 0.46f;
                    float[] col = {base[0], base[1], base[2]};
                    // متوسط النسيج للمثلث (تبسيط سريع)
                    float u = (uvAt(p, i0, 0) + uvAt(p, i1, 0) + uvAt(p, i2, 0)) / 3f;
                    float v = (uvAt(p, i0, 1) + uvAt(p, i1, 1) + uvAt(p, i2, 1)) / 3f;
                    if (pix != null) {
                        int tx = (int) (u * tw) % tw; if (tx < 0) tx += tw;
                        int ty = (int) ((1 - v) * th) % th; if (ty < 0) ty += th;
                        int c = pix[ty * tw + tx];
                        col[0] = ((c >> 16) & 255) / 255f;
                        col[1] = ((c >> 8) & 255) / 255f;
                        col[2] = (c & 255) / 255f;
                    }
                    float sh = amb + lam * 0.95f;
                    int rgb = (clamp8(col[0] * sh) << 16) | (clamp8(col[1] * sh) << 8) | clamp8(col[2] * sh);
                    fill(img, zb, W, H, v0, v1, v2, rgb, eye, f, rgt, up, focal);
                }
            }
        }
        ImageIO.write(img, "png", new File(out));
        System.out.println("  صورة: " + out);
    }

    /** مصفوفة العقدة (إزاحة + دوران رباعي) */
    static float[] nodeMatrix(Gltf.Node n) {
        float x = n.r[0], y = n.r[1], z = n.r[2], w = n.r[3];
        float[] M = new float[16];
        M[0] = 1 - 2 * (y * y + z * z); M[1] = 2 * (x * y - z * w);     M[2] = 2 * (x * z + y * w);
        M[4] = 2 * (x * y + z * w);     M[5] = 1 - 2 * (x * x + z * z); M[6] = 2 * (y * z - x * w);
        M[8] = 2 * (x * z - y * w);     M[9] = 2 * (y * z + x * w);     M[10] = 1 - 2 * (x * x + y * y);
        M[12] = n.t[0]; M[13] = n.t[1]; M[14] = n.t[2]; M[15] = 1;
        return M;
    }

    static float[] mul(float[] M, float[] v) {
        return new float[]{M[0] * v[0] + M[4] * v[1] + M[8] * v[2] + M[12],
                M[1] * v[0] + M[5] * v[1] + M[9] * v[2] + M[13],
                M[2] * v[0] + M[6] * v[1] + M[10] * v[2] + M[14]};
    }

    static float[] vtx(Gltf.Prim p, int i) {
        return new float[]{p.v[i * 8], p.v[i * 8 + 1], p.v[i * 8 + 2]};
    }
    static float uvAt(Gltf.Prim p, int i, int c) { return p.v[i * 8 + 6 + c]; }

    static void fill(BufferedImage img, float[] zb, int W, int H,
                     float[] a, float[] b, float[] c, int rgb,
                     float[] eye, float[] f, float[] r, float[] u, float focal) {
        float[][] pr = new float[3][];
        float[] vs = {0, 0, 0};
        float[][] pts = {a, b, c};
        for (int i = 0; i < 3; i++) {
            float[] d = sub(pts[i], eye);
            float z = dot(d, f);
            if (z < 0.05f) return;
            float x = dot(d, r) / z * focal + W / 2f;
            float y = -dot(d, u) / z * focal + H / 2f;
            pr[i] = new float[]{x, y, z};
        }
        int minX = Math.max(0, (int) Math.min(pr[0][0], Math.min(pr[1][0], pr[2][0])));
        int maxX = Math.min(W - 1, (int) Math.ceil(Math.max(pr[0][0], Math.max(pr[1][0], pr[2][0]))));
        int minY = Math.max(0, (int) Math.min(pr[0][1], Math.min(pr[1][1], pr[2][1])));
        int maxY = Math.min(H - 1, (int) Math.ceil(Math.max(pr[0][1], Math.max(pr[1][1], pr[2][1]))));
        if (maxX < minX || maxY < minY) return;
        float d01 = (pr[1][0] - pr[0][0]) * (pr[2][1] - pr[0][1]) - (pr[2][0] - pr[0][0]) * (pr[1][1] - pr[0][1]);
        if (Math.abs(d01) < 1e-6f) return;
        for (int y = minY; y <= maxY; y++) {
            for (int x = minX; x <= maxX; x++) {
                float px = x + 0.5f, py = y + 0.5f;
                float w0 = ((pr[1][0] - px) * (pr[2][1] - py) - (pr[2][0] - px) * (pr[1][1] - py)) / d01;
                float w1 = ((pr[2][0] - px) * (pr[0][1] - py) - (pr[0][0] - px) * (pr[2][1] - py)) / d01;
                float w2 = 1 - w0 - w1;
                if (w0 < 0 || w1 < 0 || w2 < 0) continue;
                float z = w0 * pr[0][2] + w1 * pr[1][2] + w2 * pr[2][2];
                int k = y * W + x;
                if (z >= zb[k]) continue;
                zb[k] = z;
                img.setRGB(x, y, rgb);
            }
        }
    }

    static int clamp8(float v) { int q = (int) (v * 255); return q < 0 ? 0 : (q > 255 ? 255 : q); }
    static float[] sub(float[] a, float[] b) { return new float[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
    static float dot(float[] a, float[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
    static float[] cross(float[] a, float[] b) {
        return new float[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }
    static float[] norm(float[] a) {
        float l = (float) Math.sqrt(dot(a, a));
        if (l < 1e-8f) return new float[]{0, 1, 0};
        return new float[]{a[0] / l, a[1] / l, a[2] / l};
    }
}
