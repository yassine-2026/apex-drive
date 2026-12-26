package com.apex.drive;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;

/**
 * حفظ/تحميل حقيقي على القرص (كان غير موجود فعلياً — أُضيف في 3.2).
 * ملف نصّي بسيط key=value في مجلد ملفات التطبيق، بلا أي تبعية خارجية.
 */
public final class Save {
    static File dir = null;
    static final String FILE = "apex-save.txt";

    private Save() {}

    static File file() {
        File d = dir;
        if (d == null) d = new File(System.getProperty("java.io.tmpdir", "."));
        return new File(d, FILE);
    }

    /** يحفظ أفضل الأوقات والإعدادات المهمة. */
    public static boolean save(Game g) {
        try {
            File f = file();
            File parent = f.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            FileOutputStream fo = new FileOutputStream(f, false);
            OutputStreamWriter w = new OutputStreamWriter(fo, "UTF-8");
            w.write("version=3\n");
            w.write("bestLap=" + g.bestLap + "\n");
            w.write("bestDrift=" + g.driftBest + "\n");
            w.write("vmax=" + g.vmax + "\n");
            w.write("mode=" + g.mode + "\n");
            w.write("carIdx=" + g.carIdx + "\n");
            w.write("laps=" + g.laps + "\n");
            w.write("camMode=" + g.camMode + "\n");
            w.write("muted=" + (g.muted ? 1 : 0) + "\n");
            w.write("tcs=" + (g.assists.tcs ? 1 : 0) + "\n");
            w.write("esp=" + (g.assists.esp ? 1 : 0) + "\n");
            w.write("abs=" + (g.assists.abs ? 1 : 0) + "\n");
            if (g.bestSplits != null) {
                StringBuilder sb = new StringBuilder("splits=");
                for (int i = 0; i < g.bestSplits.length; i++) {
                    if (i > 0) sb.append(',');
                    sb.append(g.bestSplits[i]);
                }
                w.write(sb.append('\n').toString());
            }
            w.close();
            fo.close();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** يقرأ ما وُجد ولا يُفشل اللعبة إن كان الملف ناقصاً أو تالفاً. */
    public static boolean load(Game g) {
        try {
            File f = file();
            if (!f.exists()) return false;
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                int k = line.indexOf('=');
                if (k <= 0) continue;
                String key = line.substring(0, k).trim(), val = line.substring(k + 1).trim();
                try {
                    if (key.equals("bestLap")) g.bestLap = Float.parseFloat(val);
                    else if (key.equals("bestDrift")) g.driftBest = Float.parseFloat(val);
                    else if (key.equals("vmax")) g.vmax = Float.parseFloat(val);
                    else if (key.equals("mode")) g.mode = Integer.parseInt(val);
                    else if (key.equals("carIdx")) g.carIdx = Math.max(0, Math.min(2, Integer.parseInt(val)));
                    else if (key.equals("laps")) g.laps = Math.max(1, Math.min(9, Integer.parseInt(val)));
                    else if (key.equals("camMode")) g.camMode = Math.max(0, Math.min(Game.CAM_MODES - 1,
                            Integer.parseInt(val)));
                    else if (key.equals("muted")) g.muted = val.equals("1");
                    else if (key.equals("tcs")) g.assists.tcs = val.equals("1");
                    else if (key.equals("esp")) g.assists.esp = val.equals("1");
                    else if (key.equals("abs")) g.assists.abs = val.equals("1");
                    else if (key.equals("splits")) {
                        String[] ps = val.split(",");
                        float[] sp = new float[ps.length];
                        for (int i = 0; i < ps.length; i++) sp[i] = Float.parseFloat(ps[i]);
                        g.bestSplits = sp;
                    }
                } catch (Throwable ignored) { }
            }
            r.close();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
