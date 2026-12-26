in vec2 vUV;
uniform sampler2D uTex;
out vec4 oc;
void main() { oc = vec4(texture(uTex, vUV).rgb, 1.0); }
