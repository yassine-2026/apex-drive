in vec2 vUV;
uniform sampler2D uTex;
uniform float uThresh;
out vec4 oc;
void main() {
  vec3 c = texture(uTex, vUV).rgb;
  float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
  float w = smoothstep(uThresh, uThresh * 2.2, l);
  oc = vec4(c * w, 1.0);
}
