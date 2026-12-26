package com.apex.drive;

import java.io.DataOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;

/** يُصدّر شبكات المشهد (نفس كود APK) إلى ملفات ثنائية لفحصها بمُصيّر تحقّق خارجي */
public class MeshDump {
    static void write(String path, Renderer.MeshBuilder mb) throws IOException {
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.allocate(4 + mb.n * 4)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN);
        bb.putInt(mb.n);
        for (int i = 0; i < mb.n; i++) bb.putFloat(mb.data[i]);
        FileOutputStream fos = new FileOutputStream(path);
        fos.write(bb.array()); fos.close();
        System.out.println(path + " : " + (mb.n / 9) + " رأس (" + (mb.n / 54) + " مثلث)");
    }

    public static void main(String[] args) throws Exception {
        Renderer.HEADLESS = true;
        Game g = new Game();
        Renderer r = new Renderer(g, g.track);
        g.renderer = r;

        write("/home/user/apex_mobile/docs/preview/world.bin", r.buildWorldMesh());
        r.buildSky();
        write("/home/user/apex_mobile/docs/preview/far.bin", r.farMesh);
        r.buildCars();
        for (int i = 0; i < 3; i++) {
            write("/home/user/apex_mobile/docs/preview/car" + i + ".bin", r.carMeshes[i]);
            write("/home/user/apex_mobile/docs/preview/wheel" + i + ".bin", r.wheelMeshes[i]);
        }

        // وضع السيارة عند خط البداية لالتقاط صورة
        g.carIdx = 0;
        g.setupRace();
        Core.Car pl = g.player;
        // كاميرا المطاردة كما في Game.updateVisuals
        float spd = 0;
        float fx = (float) Math.sin(pl.h), fz = (float) Math.cos(pl.h);
        float back = 7.4f;
        float cx = pl.x - fx * back, cy = pl.y + 2.55f, cz = pl.z - fz * back;
        float tx = pl.x + fx * 7, ty = pl.y + 1.15f, tz = pl.z + fz * 7;
        java.io.FileWriter fw = new java.io.FileWriter("/home/user/apex_mobile/docs/preview/pose.txt");
        String meta = " " + pl.x + " " + pl.y + " " + pl.z + " " + pl.h + " "
                + pl.spec.wheelbase + " " + pl.spec.tw + " " + pl.spec.wheelR;
        fw.write(cx + " " + cy + " " + cz + " " + tx + " " + ty + " " + tz + meta + "\n");
        // 1) منظور جوي على خط البداية
        fw.write((pl.x + 6) + " " + (pl.y + 34) + " " + (pl.z - 46) + " "
                + pl.x + " " + pl.y + " " + pl.z + meta + "\n");
        // 2) منظور جانبي قريب من السيارة
        float sx = pl.x + (float) Math.cos(pl.h) * 7.5f, sz = pl.z - (float) Math.sin(pl.h) * 7.5f;
        fw.write(sx + " " + (pl.y + 1.6f) + " " + sz + " " + pl.x + " " + (pl.y + 0.7f) + " " + pl.z + meta + "\n");
        fw.close();
        System.out.println("pose: " + cx + " " + cy + " " + cz + " | car " + pl.x + " " + pl.y + " " + pl.z);
        System.out.println("track N=" + g.track.N + " len=" + g.track.length);
    }
}
