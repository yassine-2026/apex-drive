in vec2 vUV;
uniform sampler2D uColor;
uniform sampler2D uBloom;
uniform sampler2D uGod;
uniform sampler2D uExposure;    // 1×1
uniform sampler2D uDepth;
uniform sampler3D uLUT;         // 3D 16³
uniform vec2 uTexel;
uniform mat4 uProj;
uniform vec3 uSunScreen;       // xy موضع، z شدة
uniform vec4 uParams;          // x=bloom, y=god, z=defocus dist, w=CA
uniform vec4 uParams2;         // x=vignette, y=grain, z=sat, w=speedBlur
uniform vec4 uParams3;         // x=مسافة التركيز، y=مدى العمق، z=أقصى CoC
uniform mat4 uInvProj;
out vec4 oc;

// عمق ميداني سينمائي: 8 نقاط على قرص
vec3 depthOfField(vec2 uv, float coc) {
  if (coc < 0.0015) return texture(uColor, uv).rgb;
  vec3 sum = texture(uColor, uv).rgb;
  float wsum = 1.0;
  float radius = coc * 14.0;
  for (int i = 0; i < 8; i++) {
    float a = float(i) * 0.7853982 + 0.4;
    vec2 o = vec2(cos(a), sin(a)) * radius * uTexel;
    sum += texture(uColor, uv + o).rgb;
    wsum += 1.0;
  }
  return sum / wsum;
}
void main() {
  // حماية التعريض: قيمة صفر أو غير منتهية تعني انهيار سلسلة القياس (شاشة سوداء/محروقة)
  float expoRaw = texture(uExposure, vec2(0.5)).r;
  float expo = (expoRaw > 0.001 && expoRaw < 1000.0) ? expoRaw : 1.0;
  expo = clamp(expo, 0.06, 14.0);
  float depth = texture(uDepth, vUV).r;
  // ‏CoC من عمق المشهد الحقيقي
  vec4 vp = uInvProj * vec4(vUV * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
  float viewZ = vp.z / max(vp.w, 0.0001);
  float coc = clamp(abs(-viewZ - uParams3.x) / max(uParams3.y, 0.01), 0.0, 1.0) * uParams3.z;

  // ضباب حركة شعاعي (سرعة)
  vec2 fromC = vUV - 0.5;
  vec3 col = vec3(0.0);
  float blurAmt = uParams2.w;
  if (blurAmt > 0.0005) {
    float wsum = 0.0;
    for (int i = 0; i < 6; i++) {
      float t = float(i) / 5.0;
      vec2 uv = vUV - fromC * blurAmt * t * (0.35 + 0.65 * depth);
      float w = 1.0 - t * 0.55;
      col += texture(uColor, uv).rgb * w;
      wsum += w;
    }
    col /= wsum;
  } else {
    col = depthOfField(vUV, coc);
  }

  // انحراف لوني (chromatic aberration) حسب البعد عن المركز
  float ca = uParams.w * dot(fromC, fromC);
  if (ca > 0.0002) {
    col.r = mix(col.r, texture(uColor, vUV + fromC * ca).r, 0.65);
    col.b = mix(col.b, texture(uColor, vUV - fromC * ca).b, 0.65);
  }

  // بلوم + أشعة الشمس الحجمية + هالة عدسة
  vec3 bloom = texture(uBloom, vUV).rgb;
  col += bloom * uParams.x;
  vec3 god = texture(uGod, vUV * 0.5).rgb;
  col += god * uParams.y;
  if (uSunScreen.z > 0.001) {
    vec2 sp = uSunScreen.xy;
    float d = length((vUV - sp) * vec2(1.0, 1.6));
    // أشباح العدسة
    for (int i = 0; i < 3; i++) {
      float k = 0.55 + float(i) * 0.55;
      vec2 gp = sp + (vec2(0.5) - sp) * (1.0 + k * 2.2) * 1.0;
      float gd = length((vUV - gp) * vec2(1.0, 1.7));
      float ring = smoothstep(0.048, 0.030, gd) * smoothstep(0.006, 0.020, gd);
      float ghost = (smoothstep(0.026, 0.0, gd) * 0.55 + ring * 0.45) * 0.020 * (1.0 - float(i) * 0.26);
      col += vec3(1.0, 0.72, 0.38) * ghost * uSunScreen.z * 2.4;
    }
    float halo = exp(-d * 6.5) * 0.16 + exp(-d * 22.0) * 0.35;
    col += vec3(1.0, 0.74, 0.42) * halo * uSunScreen.z;
  }

  col *= expo;
  // سقف HDR قبل ACES: يمنع أي مصدر فائق السطوع من حرق نصف الشاشة
  col = min(col, vec3(24.0));

  // ===== تدريج لوني عبر LUT ثلاثي الأبعاد (16³) =====
  vec3 c01 = clamp(aces(col), 0.0, 1.0);
  vec3 lut = texture(uLUT, c01).rgb;
  col = mix(c01, lut, 0.85);

  // تشبّع
  float l = dot(col, vec3(0.2126, 0.7152, 0.0722));
  col = mix(vec3(l), col, uParams2.z);
  // فينييت
  float vig = 1.0 - uParams2.x * dot(fromC, fromC) * 1.35;
  col *= clamp(vig, 0.0, 1.0);
  // حبيبات فيلم
  float g = hash21(vUV * vec2(1920.0, 1080.0) + uTime * 60.0) - 0.5;
  col += g * uParams2.y;
  // تصحيح غاما
  col = pow(max(col, vec3(0.0)), vec3(1.0 / 2.2));
  oc = vec4(col, 1.0);
}
