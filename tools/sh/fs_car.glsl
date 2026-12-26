in vec3 vN; in vec3 vW; in vec2 vUV;
uniform vec4 uBase;
uniform sampler2D uTex;
uniform vec4 uPaint;
uniform vec3 uEmis;
uniform float uMetal, uRough, uAlpha, uCutoff, uHasTex, uPaintOn, uClear, uEmisK, uEnvK;
uniform float uDirt;      // 0 = نظيف، 1 = غبار الصحراء
uniform sampler2D uNrmMap;   // تفاصيل سطح مكثّفة (ملايين المثلثات مخبوزة في نسيج)
uniform sampler2D uCavMap;   // تجاويف/خطوط لحام
uniform mat3 uNrmM;
uniform float uDetail;       // 0 = مطفأ
uniform float uLightBroken;  // 1 = مصباح مكسور
uniform float uCrack;        // 0..1 تشقق الزجاج
uniform float uBodyDent;     // 0..1 أثر انبعاج عند هذه القطعة
layout(location = 0) out vec4 oc;
layout(location = 1) out vec4 og;

void main() {
  vec4 texel = uHasTex > 0.5 ? texture(uTex, vUV) : vec4(1.0);
  vec4 base = uBase * texel;
  vec3 alb = srgb(base.rgb);
  float metal = clamp(uMetal, 0.0, 1.0);
  if (uPaintOn > 0.5) { alb = uPaint.rgb; metal = uPaint.a; }
  float rough = clamp(uRough, 0.055, 1.0);
  vec3 N = normalize(vN); vec3 V = normalize(uCam - vW); if (dot(N, V) < 0.0) N = -N;
  float cav = 1.0;
  if (uDetail > 0.001) {
    // تفاصيل السطح من الخَبز عالي الكثافة (خطوط لحام، حواف ألواح، تجاويف)
    vec3 dN = texture(uNrmMap, vUV).rgb * 2.0 - 1.0;
    N = normalize(N + (uNrmM * dN) * uDetail);
    cav = texture(uCavMap, vUV).r;
  }
  vec3 L = normalize(uSun); vec3 H = normalize(L + V);
  float ndl = max(dot(N, L), 0.0), ndv = max(dot(N, V), 0.0), ndh = max(dot(N, H), 0.0);
  float sh = sunShadow(vW, N);
  float a = max(rough * rough, 0.0025), a2 = a * a;
  float D = a2 / (PI * pow(ndh * ndh * (a2 - 1.0) + 1.0, 2.0));
  float G = 0.25 / max(ndv * ndl, 0.02);
  vec3 F0 = mix(vec3(0.042), alb, metal);
  vec3 F = F0 + (vec3(1.0) - F0) * pow(1.0 - max(dot(V, H), 0.0), 5.0);
  vec3 spec = uSunC * D * G * F * ndl * 0.85 * sh;

  float fres = pow(1.0 - ndv, 5.0);
  vec3 R = reflect(-V, N);
  vec3 env = iblSpec(R, rough) * uEnvK;
  // مصباح مكسور: ينطفئ ويصير زجاجاً معتماً
  if (uLightBroken > 0.5) {
    alb *= vec3(0.35, 0.30, 0.28);
    rough = max(rough, 0.55);
  }
  // تشقق الزجاج: خطوط عشوائية رقيقة تُعتم الزجاج
  if (uCrack > 0.01) {
    float ck = fbm5(vUV * 26.0) * fbm5(vUV * 61.0 + 3.7);
    float line = smoothstep(0.72 - uCrack * 0.35, 0.80, ck);
    alb = mix(alb, alb * 0.45 + vec3(0.06), line * uCrack);
    rough = mix(rough, 0.55, line * uCrack * 0.7);
  }
  float ao = mix(0.55, 1.0, cav);
  ao *= mix(1.0, 0.72, uBodyDent);        // انبعاج = ظل ذاتي خفيف   // التجاويف تُظلم الانتشار فقط (الطلاء يبقى لامعاً)
  vec3 col = alb * (1.0 - metal) * (uSunC * ndl * sh * 0.92 + uSkyC * (0.42 + 0.58 * N.y) * 0.95) * ao;
  col += alb * (1.0 - metal) * iblDiff(N) * 0.55 * mix(0.35, 1.0, sh) * ao;
  col += env * (F0 + (vec3(1.0) - F0) * fres) * (1.0 - rough * 0.55) * 0.95;
  col += spec;
  if (uClear > 0.5) {                       // ورنيش (clearcoat)
    float ac = 0.0196;
    float Dc = ac / (PI * pow(ndh * ndh * (ac - 1.0) + 1.0, 2.0));
    vec3 Fc = vec3(0.05) + (vec3(1.0) - vec3(0.05)) * pow(1.0 - ndv, 5.0);
    col += uSunC * Dc * G * Fc * ndl * 1.15 * sh;
    col += iblSpec(R, 0.05) * Fc * (1.0 - ndv * 0.4) * 0.60 * uEnvK;
  }
  // طبقة معدنية دقيقة (flakes) على الطلاء
  if (uPaintOn > 0.5) {
    float flake = hash21(floor(vW.xz * 900.0) + floor(vW.y * 900.0));
    col *= 0.94 + 0.14 * flake;
  }
  // غبار الصحراء على الأسطح المائلة للأعلى
  if (uDirt > 0.001) {
    float d = uDirt * smoothstep(0.15, 0.85, N.y) * (0.55 + 0.45 * fbm5(vW.xz * 2.4 + vW.y));
    col = mix(col, srgb(vec3(0.62, 0.52, 0.38)) * (uSunC * ndl * 0.6 + uSkyC), d * 0.75);
  }
  // (3) المصابيح: كان المعامل 2.4/6.0 يجعل ضوء الفرامل قيمة HDR عالية جداً
  // فتمرّ عبر البلوم وتنزف حمراء على الأسفلت تحت السيارة. الآن ذروة ~3 فقط.
  col += alb * 1.10 * uEmisK + uEmis * 2.20 * uEmisK;
  float rim = pow(1.0 - ndv, 3.2);
  col += uSunC * rim * 0.30 * (0.35 + 0.65 * max(dot(N, normalize(vec3(uSun.x, 0.0, uSun.z))), 0.0)) * mix(0.25, 1.0, sh);
  col = applyHaze(col, vW);
  float aout = base.a * uAlpha;
  if (aout < uCutoff) discard;
  og = vec4(N * 0.5 + 0.5, (0.0 + clamp(rough, 0.0, 0.999)) / 5.0);
  oc = vec4(col, aout);
}
