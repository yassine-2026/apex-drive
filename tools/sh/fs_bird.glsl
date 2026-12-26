in vec3 vN; in vec3 vW; in vec3 vCol;
out vec4 oc;
void main() {
  vec3 N = normalize(vN);
  vec3 V = normalize(uCam - vW);
  if (dot(N, V) < 0.0) N = -N;
  vec3 L = normalize(uSun);
  float ndl = max(dot(N, L), 0.0);
  // ريش: شفافية رقيقة عند الأطراف + ضوء خلفي
  vec3 col = vCol * (uSunC * (0.30 + 0.70 * ndl) * 0.6 + uSkyC * 1.1);
  float back = pow(max(dot(-V, L), 0.0), 2.0);
  col += vCol * uSunC * back * 0.5;
  col = applyHaze(col, vW);
  oc = vec4(col, 1.0);
}
