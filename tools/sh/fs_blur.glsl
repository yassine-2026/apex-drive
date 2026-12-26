in vec2 vUV;
uniform sampler2D uTex;
uniform vec2 uDir;
out vec4 oc;
void main() {
  vec3 sum = texture(uTex, vUV).rgb * 0.227;
  sum += (texture(uTex, vUV + uDir * 1.3846).rgb + texture(uTex, vUV - uDir * 1.3846).rgb) * 0.316;
  sum += (texture(uTex, vUV + uDir * 3.2308).rgb + texture(uTex, vUV - uDir * 3.2308).rgb) * 0.070;
  oc = vec4(sum, 1.0);
}
