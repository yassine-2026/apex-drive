in vec3 vN; in vec3 vW; in vec2 vUV; in float vSh;
uniform float uMode;
uniform sampler2D uTA, uTB, uTC, uTD, uTE, uTF, uTG, uTH;
layout(location = 0) out vec4 oc;
layout(location = 1) out vec4 og;

mat3 cotFrame(vec3 N, vec3 p, vec2 uv) {
  vec3 dp1 = dFdx(p), dp2 = dFdy(p); vec2 du1 = dFdx(uv), du2 = dFdy(uv);
  vec3 dp2p = cross(dp2, N), dp1p = cross(N, dp1);
  vec3 T = dp2p * du1.x + dp1p * du2.x, B = dp2p * du1.y + dp1p * du2.y;
  float inv = inversesqrt(max(max(dot(T, T), dot(B, B)), 1e-8));
  return mat3(T * inv, B * inv, N);
}

void main() {
  vec3 V = normalize(uCam - vW);
  vec3 N = normalize(vN); if (dot(N, V) < 0.0) N = -N;
  vec3 L = normalize(uSun);
  float dist = length(uCam - vW);
  vec3 alb; vec3 nmp; float gloss; float nstr; vec2 tuv; float matID;
  float wetK = uWet;

  if (uMode > 0.5) {                              // ===== الأسفلت
    tuv = vUV;
    alb = srgb(texture(uTE, tuv).rgb);
    nmp = texture(uTF, tuv * vec2(2.0, 2.0)).rgb * 2.0 - 1.0;
    gloss = mix(0.42, 0.78, wetK); nstr = mix(0.50, 0.30, wetK);
    matID = 1.0;
    alb *= mix(1.0, 0.62, wetK);
  } else {                                        // ===== صحراء / شاطئ
    tuv = vUV * 0.040;
    float slope = 1.0 - clamp(N.y, 0.0, 1.0);
    float hgt = vW.y;
    vec3 sandA = srgb(texture(uTG, tuv * 0.85).rgb);
    vec3 sandB = srgb(texture(uTG, tuv * 2.70 + vec2(0.37, 0.19)).rgb);
    vec3 sandC = mix(sandA, sandB, 0.42) * vec3(1.34, 1.20, 0.99);
    vec3 gnd = srgb(texture(uTA, tuv * 1.45).rgb) * vec3(1.04, 0.95, 0.80);
    vec3 bw = pow(abs(N), vec3(4.0)); bw /= max(bw.x + bw.y + bw.z, 1e-4);
    vec2 ux = vW.zy * 0.085, uy = vW.xz * 0.085, uz = vW.xy * 0.085;
    vec3 rA = srgb(texture(uTC, ux).rgb) * bw.x + srgb(texture(uTC, uy).rgb) * bw.y + srgb(texture(uTC, uz).rgb) * bw.z;
    vec3 rN1 = texture(uTD, ux).rgb * 2.0 - 1.0, rN2 = texture(uTD, uy).rgb * 2.0 - 1.0, rN3 = texture(uTD, uz).rgb * 2.0 - 1.0;
    float band = fbm5(vec2(hgt * 0.26, (vW.x + vW.z) * 0.0030));
    float band2 = fbm5(vec2(hgt * 1.15, (vW.z - vW.x) * 0.010));
    vec3 rockTint = mix(vec3(1.14, 0.83, 0.63), vec3(0.99, 0.88, 0.78), smoothstep(0.18, 0.82, band));
    rockTint = mix(rockTint, vec3(1.16, 0.72, 0.48), smoothstep(0.55, 0.95, band) * 0.35);
    vec3 rockW2 = rockTint * (0.80 + 0.34 * smoothstep(0.25, 0.75, band2)) * (0.90 + 0.20 * band);
    vec3 rock = rA * rockW2 * vec3(0.98, 0.94, 0.92);
    float rockW = smoothstep(0.26, 0.62, slope);
    rockW = clamp(rockW + smoothstep(60.0, 150.0, hgt) * 0.35, 0.0, 1.0);
    alb = mix(mix(sandC, gnd, smoothstep(7.0, 34.0, hgt) * 0.45), rock, rockW);
    float beach = smoothstep(1.6, 0.05, hgt);
    float wet = smoothstep(1.6, 0.05, hgt) * 0.75 + wetK * 0.55 * (1.0 - rockW);
    wet = clamp(wet, 0.0, 1.0);
    alb *= mix(1.0, 0.58, wet);
    alb = mix(alb, sandC * vec3(0.80, 0.78, 0.76), beach * 0.70);
    nmp = mix(mix(texture(uTH, tuv).rgb, texture(uTB, tuv).rgb, 0.35) * 2.0 - 1.0,
              (rN1 * bw.x + rN2 * bw.y + rN3 * bw.z), rockW);
    gloss = mix(mix(0.08, 0.30, beach), 0.62, wet);
    nstr = mix(0.90, 0.45, wet);
    matID = rockW > 0.5 ? 2.0 : 3.0;
  }

  float fade = clamp(1.0 - dist / 210.0, 0.0, 1.0);
  mat3 tf = cotFrame(N, vW, tuv * 7.0);
  vec3 Nm = normalize(tf * vec3(nmp.xy * nstr * mix(0.20, 1.0, fade), max(nmp.z, 0.30)));
  if (!gl_FrontFacing) Nm = -Nm;

  float ndl = max(dot(Nm, L), 0.0);
  float sh = clamp(vSh, 0.0, 1.0);
  sh = mix(1.0, sh, uBakeK);
  if (uMode > 0.5) sh = max(sh, 0.90);
  sh *= sunShadow(vW, Nm);

  vec3 sunTint = uSunC * ndl * sh;
  vec3 skyTint = uSkyC * (0.45 + 0.55 * clamp(Nm.y, 0.0, 1.0)) * mix(0.55, 1.0, sh);
  // إضاءة بيئية مُصفّاة من الـHDRI (تتناسب مع لون/سطوع السماء الحقيقي)
  skyTint += iblDiff(Nm) * 0.30 * mix(0.35, 1.0, sh);
  vec3 col = alb * (sunTint + skyTint);
  vec3 H = normalize(L + V);
  float sp = pow(max(dot(Nm, H), 0.0), mix(14.0, 320.0, gloss));
  col += uSunC * sp * (uMode > 0.5 ? 0.55 : 0.10) * ndl * sh;
  col += iblSpec(reflect(-V, Nm), max(1.0 - gloss, 0.42)) * (uMode > 0.5 ? 0.22 + wetK * 0.45 : 0.035 + wetK * 0.10);
  col = applyHaze(col, vW);
  og = vec4(Nm * 0.5 + 0.5, (matID + clamp(1.0 - gloss, 0.0, 0.999)) / 5.0);
  oc = vec4(col, 1.0);
}
