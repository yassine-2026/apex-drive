import com.apex.drive.Renderer;
public class ShaderDump {
    public static void main(String[] a) throws Exception {
        java.nio.file.Files.write(java.nio.file.Paths.get(a[0]),
                Renderer.shaderBundle().getBytes("UTF-8"));
        System.out.println("تم تصدير الشيدرات");
    }
}
