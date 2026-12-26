package com.apex.drive;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Paths;
import javax.imageio.ImageIO;

/** يصدّر مجسم glTF (هندسة + مواد + نسيج) لمعاينته بشيدر اللعبة نفسه في محرّك GLES حقيقي */
public class ModelDump {
    public static void main(String[] a) throws Exception {
        String name = a.length > 0 ? a[0] : "hot-hatchback";
        String outDir = "/home/user/apex_mobile/docs/preview/";
        new File(outDir + "tex").mkdirs();
        Gltf.Model m = Gltf.load(Files.readAllBytes(Paths.get("app/assets/cars/" + name + ".glb")));

        // ---- تحويل الصور إلى PNG
        for (int i = 0; i < m.images.length; i++) {
            if (m.images[i] == null) continue;
            BufferedImage bi = ImageIO.read(new ByteArrayInputStream(m.images[i]));
            if (bi != null) ImageIO.write(bi, "png", new File(outDir + "tex/img" + i + ".png"));
        }

        // ---- دمج الرؤوس والفهارس
        int totalV = 0, totalI = 0;
        for (Gltf.Mesh me : m.meshes) for (Gltf.Prim p : me.prims) { totalV += p.vcount; totalI += p.icount; }
        ByteBuffer vb = ByteBuffer.allocate(totalV * 8 * 4).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer ib = ByteBuffer.allocate(totalI * 4).order(ByteOrder.LITTLE_ENDIAN);
        StringBuilder prims = new StringBuilder("[");
        int vo = 0, io = 0;
        boolean first = true;
        for (int mi = 0; mi < m.meshes.length; mi++) {
            for (int pi = 0; pi < m.meshes[mi].prims.length; pi++) {
                Gltf.Prim p = m.meshes[mi].prims[pi];
                for (int q = 0; q < p.v.length; q++) vb.putFloat(p.v[q]);
                for (int q = 0; q < p.icount; q++) ib.putInt(p.idx[q] + vo);
                if (!first) prims.append(',');
                first = false;
                prims.append("{\"mesh\":").append(mi).append(",\"vOff\":").append(vo)
                        .append(",\"iOff\":").append(io).append(",\"ic\":").append(p.icount)
                        .append(",\"mat\":").append(p.material).append('}');
                vo += p.vcount; io += p.icount;
            }
        }
        prims.append(']');
        FileOutputStream f1 = new FileOutputStream(outDir + "mesh.bin");
        f1.write(vb.array()); f1.close();
        FileOutputStream f2 = new FileOutputStream(outDir + "idx.bin");
        f2.write(ib.array()); f2.close();

        StringBuilder mats = new StringBuilder("[");
        for (int i = 0; i < m.mats.length; i++) {
            Gltf.Mat t = m.mats[i];
            if (i > 0) mats.append(',');
            mats.append(String.format(java.util.Locale.US,
                    "{\"name\":\"%s\",\"base\":[%.4f,%.4f,%.4f,%.4f],\"metal\":%.3f,\"rough\":%.3f," +
                            "\"alpha\":%d,\"cut\":%.3f,\"emis\":[%.3f,%.3f,%.3f],\"img\":%d}",
                    t.name.replace("\"", ""), t.baseColor[0], t.baseColor[1], t.baseColor[2], t.baseColor[3],
                    t.metallic, t.roughness, t.alphaMode, t.alphaCutoff,
                    t.emissive[0], t.emissive[1], t.emissive[2], t.baseImage));
        }
        mats.append(']');

        StringBuilder nodes = new StringBuilder("[");
        for (int i = 0; i < m.nodes.length; i++) {
            Gltf.Node n = m.nodes[i];
            if (i > 0) nodes.append(',');
            nodes.append(String.format(java.util.Locale.US,
                    "{\"name\":\"%s\",\"mesh\":%d,\"t\":[%.4f,%.4f,%.4f],\"r\":[%.5f,%.5f,%.5f,%.5f]}",
                    n.name, n.mesh, n.t[0], n.t[1], n.t[2], n.r[0], n.r[1], n.r[2], n.r[3]));
        }
        nodes.append(']');

        FileWriter w = new FileWriter(outDir + "manifest.json");
        w.write("{\"name\":\"" + name + "\",\"verts\":" + totalV + ",\"idx\":" + totalI
                + ",\"images\":" + m.images.length + ",\"prims\":" + prims
                + ",\"mats\":" + mats + ",\"nodes\":" + nodes + "}");
        w.close();
        System.out.println("تم التصدير: " + name + " رؤوس=" + totalV + " فهارس=" + totalI);
    }
}
