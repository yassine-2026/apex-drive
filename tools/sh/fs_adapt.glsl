in vec2 vUV;
uniform sampler2D uLum;     // 64×64
uniform sampler2D uPrev;    // 1×1 الإضاءة السابقة
uniform float uDt;
uniform float uKey;
out vec4 oc;
void main() {
  float sum = 0.0;
  for (int y = 0; y < 8; y++) {
    for (int x = 0; x < 8; x++) {
      vec2 uv = (vec2(float(x), float(y)) + 0.5) / 8.0;
      sum += log(max(texture(uLum, uv).r, 0.0008));
    }
  }
  float avgL = exp(sum / 64.0);
  // مفتاح ACE: الهدف رمادي متوسط ≈ 0.18 في الفضاء الخطي.
  // قبل الإصلاح كان uKey=1.05 و avgL≈0.2 ⇒ target≈5.2 ⇒ الصورة مضروبة 5× (بياض كامل).
  float target = uKey / max(avgL, 0.0008);
  float prev = texture(uPrev, vec2(0.5)).r;
  if (prev < 0.0001) prev = target;
  float k = 1.0 - exp(-uDt * (target < prev ? 2.2 : 1.1));
  float e = mix(prev, target, k);
  oc = vec4(clamp(e, 0.35, 3.0));   // نطاق مغلق: لا أبيض محروق ولا ظلام دامس
}
