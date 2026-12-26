in vec2 vUV;
uniform sampler2D uTex;
uniform vec2 uTexel;
out vec4 oc;
void main() {
  vec3 c = vec3(0.0);
  c += texture(uTex, vUV + uTexel * vec2(-1, -1)).rgb;
  c += texture(uTex, vUV + uTexel * vec2(1, -1)).rgb;
  c += texture(uTex, vUV + uTexel * vec2(-1, 1)).rgb;
  c += texture(uTex, vUV + uTexel * vec2(1, 1)).rgb;
  c *= 0.25;
  float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
  oc = vec4(l, l, l, 1.0);
}
