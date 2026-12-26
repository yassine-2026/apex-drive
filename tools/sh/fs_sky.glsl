in vec3 vDir;
uniform sampler2D uSky;
out vec4 oc;
void main() {
  vec3 d = normalize(vDir);
  vec3 L = normalize(uSun);
  vec3 c = srgb(texture(uSky, skyUV(d)).rgb) * mix(1.55, 0.30, uNight);
  // ليل: تحويل تدريجي إلى سماء داكنة + نجوم
  vec3 nightSky = vec3(0.010, 0.016, 0.040) * (0.6 + 0.8 * clamp(d.y, 0.0, 1.0));
  float starMask = smoothstep(0.9955, 1.0, vn(d.xz * 420.0 + d.y * 90.0)) * smoothstep(0.0, 0.25, d.y);
  nightSky += vec3(0.9, 0.95, 1.0) * starMask * 2.4 * uNight;
  c = mix(c, nightSky, uNight * 0.92);

  float s = max(dot(d, L), 0.0);
  c += uSunC * pow(s, 2200.0) * 26.0;
  c += uSunC * pow(s, 42.0) * 0.62;
  c += uSunC * pow(s, 6.0) * 0.10;
  // القمر مقابل الشمس ليلاً
  vec3 moonDir = normalize(vec3(-uSun.x, max(uSun.y, 0.22), -uSun.z));
  float ms = max(dot(d, moonDir), 0.0);
  c += vec3(0.55, 0.65, 0.95) * (pow(ms, 3000.0) * 3.2 + pow(ms, 60.0) * 0.10) * uNight;
  // ضباب الأفق + عاصفة رملية
  vec3 hazeSky = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.6 * uSand);
  c += hazeSky * exp(-max(d.y, 0.0) * 7.0) * 0.55;
  c = mix(c, srgb(texture(uSky, skyUV(vec3(d.x, 0.02, d.z))).rgb) * mix(0.55, 0.20, uNight),
          clamp(-d.y * 3.0, 0.0, 0.85));
  c = mix(c, hazeSky * 1.25, uSand * 0.55 * smoothstep(0.35, 0.0, d.y));
  oc = vec4(c, 1.0);
}
