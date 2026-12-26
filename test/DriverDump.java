package com.apex.drive;

/** يصدّر مجسم السائق إلى /tmp/driver_mesh.json لمعاينته بصرياً في WebGL2. */
public class DriverDump {
    public static void main(String[] a) throws Exception {
        Core.Track t = new Core.Track();
        Core.Car c = new Core.Car(Core.Spec.CARS[0], t);
        Driver d = new Driver();
        d.setWheel(0.36f, 0.78f, 0.25f);
        d.fitShifter();
        Renderer.MeshBuilder mb = new Renderer.MeshBuilder();
        d.build(mb, c, false);
        StringBuilder sb = new StringBuilder("{\"data\":[");
        for (int i = 0; i < mb.n; i++) {
            if (i > 0) sb.append(',');
            sb.append(String.format(java.util.Locale.ROOT, "%.5f", mb.data[i]));
        }
        sb.append("]}");
        java.nio.file.Files.write(java.nio.file.Paths.get("/tmp/driver_mesh.json"),
                sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        System.out.println("verts=" + (mb.n / 9));
    }
}
