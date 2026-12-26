package com.apex.drive;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * مُحمِّل glTF 2.0 / GLB خالص الجافا (بدون مكتبات خارجية) — يُستخدم داخل APK وفي الاختبار على JVM.
 * يدعم: JSON، bufferViews، accessors (float/uint16/uint32)، العقد، المواد PBR، النصوص المدمجة (JPEG/PNG).
 */
public class Gltf {

    public static class Prim {
        public float[] v;        // متشابك: pos3 + nrm3 + uv2  (8 قيم لكل رأس)
        public int[] idx;
        public int material;
        public int vcount, icount;
    }

    public static class Mesh {
        public String name;
        public Prim[] prims;
        public float[] min = {0, 0, 0}, max = {0, 0, 0};
        public int tris() { int t = 0; for (Prim p : prims) t += p.icount / 3; return t; }
    }

    public static class Mat {
        public String name = "";
        public float[] baseColor = {1, 1, 1, 1};
        public int baseImage = -1;
        public float metallic = 1f, roughness = 1f;
        public float[] emissive = {0, 0, 0};
        public int alphaMode = 0;          // 0=OPAQUE 1=MASK 2=BLEND
        public float alphaCutoff = 0.5f;
        public boolean doubleSided;
    }

    public static class Node {
        public String name = "";
        public int mesh = -1;
        public float[] t = {0, 0, 0}, r = {0, 0, 0, 1}, s = {1, 1, 1};
    }

    public static class Model {
        public Mesh[] meshes = new Mesh[0];
        public Node[] nodes = new Node[0];
        public Mat[] mats = new Mat[0];
        public byte[][] images = new byte[0][];
        public String copyright = "";
        public int[] imageOfTexture = new int[0];

        public Node node(String name) {
            for (Node n : nodes) if (name.equals(n.name)) return n;
            for (Node n : nodes) if (n.name.startsWith(name)) return n;
            return null;
        }
        public int totalTris() { int t = 0; for (Mesh m : meshes) t += m.tris(); return t; }
    }

    /* ===================== JSON مصغّر ===================== */
    static final class Json {
        final String s;
        int i = 0;
        Json(String s) { this.s = s; }

        Object parse() { ws(); Object o = val(); return o; }

        void ws() { while (i < s.length()) { char c = s.charAt(i); if (c == ' ' || c == '\n' || c == '\r' || c == '\t') i++; else break; } }

        Object val() {
            ws();
            char c = s.charAt(i);
            if (c == '{') return obj();
            if (c == '[') return arr();
            if (c == '"') return str();
            if (c == 't') { i += 4; return Boolean.TRUE; }
            if (c == 'f') { i += 5; return Boolean.FALSE; }
            if (c == 'n') { i += 4; return null; }
            return num();
        }

        Map<String, Object> obj() {
            Map<String, Object> m = new HashMap<>();
            i++;                                   // {
            ws();
            if (s.charAt(i) == '}') { i++; return m; }
            while (true) {
                ws();
                String k = str();
                ws(); i++;                         // :
                Object v = val();
                m.put(k, v);
                ws();
                char c = s.charAt(i++);
                if (c == '}') break;
            }
            return m;
        }

        List<Object> arr() {
            List<Object> l = new ArrayList<>();
            i++;                                   // [
            ws();
            if (s.charAt(i) == ']') { i++; return l; }
            while (true) {
                l.add(val());
                ws();
                char c = s.charAt(i++);
                if (c == ']') break;
            }
            return l;
        }

        String str() {
            StringBuilder b = new StringBuilder();
            i++;                                   // "
            while (true) {
                char c = s.charAt(i++);
                if (c == '"') break;
                if (c == '\\') {
                    char e = s.charAt(i++);
                    switch (e) {
                        case 'n': b.append('\n'); break;
                        case 't': b.append('\t'); break;
                        case 'r': b.append('\r'); break;
                        case 'b': b.append('\b'); break;
                        case 'f': b.append('\f'); break;
                        case 'u':
                            b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                            i += 4;
                            break;
                        default: b.append(e);
                    }
                } else b.append(c);
            }
            return b.toString();
        }

        Double num() {
            int st = i;
            while (i < s.length()) {
                char c = s.charAt(i);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') i++;
                else break;
            }
            return Double.parseDouble(s.substring(st, i));
        }
    }

    static Map<String, Object> map(Object o) { //noinspection unchecked
        return (Map<String, Object>) o; }
    static List<Object> list(Object o) { //noinspection unchecked
        return (List<Object>) o; }
    static int in(Object o) { return o == null ? 0 : ((Double) o).intValue(); }
    static float fl(Object o) { return o == null ? 0f : ((Double) o).floatValue(); }

    /* ===================== التحميل ===================== */
    public static Model load(byte[] glb) {
        if (glb == null || glb.length < 20) throw new RuntimeException("GLB فارغ");
        int magic = ((glb[0] & 0xff) | (glb[1] & 0xff) << 8 | (glb[2] & 0xff) << 16 | (glb[3] & 0xff) << 24);
        if (magic != 0x46546C67) throw new RuntimeException("ليس ملف GLB");
        int off = 12, jsonLen = 0, jsonOff = 0, binOff = 0, binLen = 0;
        int total = ((glb[8] & 0xff) | (glb[9] & 0xff) << 8 | (glb[10] & 0xff) << 16 | (glb[11] & 0xff) << 24);
        if (total <= 0 || total > glb.length) total = glb.length;
        while (off + 8 <= total) {
            int clen = ((glb[off] & 0xff) | (glb[off + 1] & 0xff) << 8 | (glb[off + 2] & 0xff) << 16 | (glb[off + 3] & 0xff) << 24);
            int ctype = ((glb[off + 4] & 0xff) | (glb[off + 5] & 0xff) << 8 | (glb[off + 6] & 0xff) << 16 | (glb[off + 7] & 0xff) << 24);
            if (ctype == 0x4E4F534A) { jsonOff = off + 8; jsonLen = clen; }
            else if (ctype == 0x004E4942) { binOff = off + 8; binLen = clen; }
            off += 8 + clen;
        }
        String json = new String(glb, jsonOff, jsonLen, java.nio.charset.StandardCharsets.UTF_8);
        Map<String, Object> g = map(new Json(json).parse());

        Model m = new Model();
        if (g.get("asset") != null) {
            Object cr = map(g.get("asset")).get("copyright");
            if (cr instanceof String) m.copyright = (String) cr;
        }

        List<Object> meshes = g.get("meshes") == null ? new ArrayList<>() : list(g.get("meshes"));
        List<Object> nodes = g.get("nodes") == null ? new ArrayList<>() : list(g.get("nodes"));
        List<Object> mats = g.get("materials") == null ? new ArrayList<>() : list(g.get("materials"));
        List<Object> imgs = g.get("images") == null ? new ArrayList<>() : list(g.get("images"));
        List<Object> texs = g.get("textures") == null ? new ArrayList<>() : list(g.get("textures"));
        List<Object> bvs = g.get("bufferViews") == null ? new ArrayList<>() : list(g.get("bufferViews"));
        List<Object> accs = g.get("accessors") == null ? new ArrayList<>() : list(g.get("accessors"));

        // --- الصور
        m.images = new byte[imgs.size()][];
        for (int k = 0; k < imgs.size(); k++) {
            Map<String, Object> im = map(imgs.get(k));
            if (im.get("bufferView") == null) continue;
            Map<String, Object> bv = map(bvs.get(in(im.get("bufferView"))));
            int o = binOff + in(bv.get("byteOffset"));
            int len = in(bv.get("byteLength"));
            byte[] d = new byte[len];
            System.arraycopy(glb, o, d, 0, len);
            m.images[k] = d;
        }
        // ربط النصوص بالصور
        m.imageOfTexture = new int[texs.size()];
        java.util.Arrays.fill(m.imageOfTexture, -1);
        for (int k = 0; k < texs.size(); k++) {
            Map<String, Object> tx = map(texs.get(k));
            if (tx.get("source") != null) m.imageOfTexture[k] = in(tx.get("source"));
        }

        // --- المواد
        m.mats = new Mat[mats.size()];
        for (int k = 0; k < mats.size(); k++) {
            Map<String, Object> mm = map(mats.get(k));
            Mat mt = new Mat();
            mt.name = mm.get("name") instanceof String ? (String) mm.get("name") : "";
            Map<String, Object> pbr = mm.get("pbrMetallicRoughness") == null ? new HashMap<>() : map(mm.get("pbrMetallicRoughness"));
            if (pbr.get("baseColorFactor") != null) {
                List<Object> bc = list(pbr.get("baseColorFactor"));
                for (int c = 0; c < 4 && c < bc.size(); c++) mt.baseColor[c] = fl(bc.get(c));
            }
            if (pbr.get("baseColorTexture") != null) {
                int ti = in(map(pbr.get("baseColorTexture")).get("index"));
                if (ti >= 0 && ti < m.imageOfTexture.length) mt.baseImage = m.imageOfTexture[ti];
            }
            mt.metallic = pbr.get("metallicFactor") == null ? 1f : fl(pbr.get("metallicFactor"));
            mt.roughness = pbr.get("roughnessFactor") == null ? 1f : fl(pbr.get("roughnessFactor"));
            if (mm.get("emissiveFactor") != null) {
                List<Object> e = list(mm.get("emissiveFactor"));
                for (int c = 0; c < 3 && c < e.size(); c++) mt.emissive[c] = fl(e.get(c));
            }
            String am = mm.get("alphaMode") instanceof String ? (String) mm.get("alphaMode") : "OPAQUE";
            mt.alphaMode = am.equals("MASK") ? 1 : (am.equals("BLEND") ? 2 : 0);
            if (mm.get("alphaCutoff") != null) mt.alphaCutoff = fl(mm.get("alphaCutoff"));
            mt.doubleSided = Boolean.TRUE.equals(mm.get("doubleSided"));
            m.mats[k] = mt;
        }

        // --- الشبكات
        m.meshes = new Mesh[meshes.size()];
        for (int k = 0; k < meshes.size(); k++) {
            Map<String, Object> mm = map(meshes.get(k));
            Mesh me = new Mesh();
            me.name = mm.get("name") instanceof String ? (String) mm.get("name") : ("mesh" + k);
            List<Object> prims = list(mm.get("primitives"));
            me.prims = new Prim[prims.size()];
            boolean first = true;
            for (int pi = 0; pi < prims.size(); pi++) {
                Map<String, Object> pr = map(prims.get(pi));
                Map<String, Object> at = map(pr.get("attributes"));
                int posAcc = in(at.get("POSITION"));
                int nrmAcc = at.get("NORMAL") == null ? -1 : in(at.get("NORMAL"));
                int uvAcc = at.get("TEXCOORD_0") == null ? -1 : in(at.get("TEXCOORD_0"));
                Prim P = new Prim();
                float[] pos = readAcc(glb, accs, bvs, binOff, posAcc);
                float[] nrm = nrmAcc >= 0 ? readAcc(glb, accs, bvs, binOff, nrmAcc) : null;
                float[] uv = uvAcc >= 0 ? readAcc(glb, accs, bvs, binOff, uvAcc) : null;
                int vn = pos.length / 3;
                P.vcount = vn;
                P.v = new float[vn * 8];
                for (int vi = 0; vi < vn; vi++) {
                    P.v[vi * 8] = pos[vi * 3];
                    P.v[vi * 8 + 1] = pos[vi * 3 + 1];
                    P.v[vi * 8 + 2] = pos[vi * 3 + 2];
                    if (nrm != null) {
                        P.v[vi * 8 + 3] = nrm[vi * 3];
                        P.v[vi * 8 + 4] = nrm[vi * 3 + 1];
                        P.v[vi * 8 + 5] = nrm[vi * 3 + 2];
                    } else { P.v[vi * 8 + 4] = 1f; }
                    if (uv != null) {
                        P.v[vi * 8 + 6] = uv[vi * 2];
                        P.v[vi * 8 + 7] = uv[vi * 2 + 1];
                    }
                }
                if (pr.get("indices") != null) {
                    float[] ind = readAcc(glb, accs, bvs, binOff, in(pr.get("indices")));
                    P.idx = new int[ind.length];
                    for (int q = 0; q < ind.length; q++) P.idx[q] = (int) ind[q];
                    P.icount = ind.length;
                } else {
                    P.idx = new int[vn];
                    for (int q = 0; q < vn; q++) P.idx[q] = q;
                    P.icount = vn;
                }
                P.material = pr.get("material") == null ? -1 : in(pr.get("material"));
                me.prims[pi] = P;
                if (first) {
                    Map<String, Object> pa = map(accs.get(posAcc));
                    if (pa.get("min") != null) {
                        List<Object> mn = list(pa.get("min")), mx = list(pa.get("max"));
                        for (int c = 0; c < 3; c++) { me.min[c] = fl(mn.get(c)); me.max[c] = fl(mx.get(c)); }
                        first = false;
                    }
                }
            }
            m.meshes[k] = me;
        }

        // --- العقد
        m.nodes = new Node[nodes.size()];
        for (int k = 0; k < nodes.size(); k++) {
            Map<String, Object> nn = map(nodes.get(k));
            Node nd = new Node();
            nd.name = nn.get("name") instanceof String ? (String) nn.get("name") : ("node" + k);
            if (nn.get("mesh") != null) nd.mesh = in(nn.get("mesh"));
            if (nn.get("translation") != null) {
                List<Object> t = list(nn.get("translation"));
                for (int c = 0; c < 3; c++) nd.t[c] = fl(t.get(c));
            }
            if (nn.get("rotation") != null) {
                List<Object> r = list(nn.get("rotation"));
                for (int c = 0; c < 4; c++) nd.r[c] = fl(r.get(c));
            }
            if (nn.get("scale") != null) {
                List<Object> s = list(nn.get("scale"));
                for (int c = 0; c < 3; c++) nd.s[c] = fl(s.get(c));
            }
            m.nodes[k] = nd;
        }
        return m;
    }

    /** يقرأ accessor كاملاً إلى float[] (يدعم float و uint16/uint32/uint8) */
    static float[] readAcc(byte[] glb, List<Object> accs, List<Object> bvs, int binOff, int idx) {
        Map<String, Object> a = map(accs.get(idx));
        int compType = in(a.get("componentType"));
        int count = in(a.get("count"));
        String type = a.get("type") instanceof String ? (String) a.get("type") : "SCALAR";
        int comps = type.equals("VEC2") ? 2 : type.equals("VEC3") ? 3 : type.equals("VEC4") ? 4
                : type.equals("MAT4") ? 16 : 1;
        int csize = compType == 5126 ? 4 : compType == 5125 ? 4 : compType == 5123 ? 2 : 1;
        Map<String, Object> bv = map(bvs.get(in(a.get("bufferView"))));
        int base = binOff + in(bv.get("byteOffset")) + in(a.get("byteOffset"));
        int stride = bv.get("byteStride") == null ? comps * csize : in(bv.get("byteStride"));
        float[] out = new float[count * comps];
        for (int i = 0; i < count; i++) {
            int o = base + i * stride;
            for (int c = 0; c < comps; c++) {
                int q = o + c * csize;
                if (compType == 5126) out[i * comps + c] = Float.intBitsToFloat(
                        (glb[q] & 0xff) | (glb[q + 1] & 0xff) << 8 | (glb[q + 2] & 0xff) << 16 | (glb[q + 3] & 0xff) << 24);
                else if (compType == 5125) out[i * comps + c] = ((glb[q] & 0xff) | (glb[q + 1] & 0xff) << 8
                        | (glb[q + 2] & 0xff) << 16 | (glb[q + 3] & 0xff) << 24);
                else if (compType == 5123) out[i * comps + c] = ((glb[q] & 0xff) | (glb[q + 1] & 0xff) << 8);
                else out[i * comps + c] = (glb[q] & 0xff);
            }
        }
        return out;
    }
}
