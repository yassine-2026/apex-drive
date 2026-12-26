#version 300 es
precision highp float;
uniform sampler2D uTex;
in vec2 vUV;
out vec4 oc;
void main(){ oc = vec4(texture(uTex, vUV).rgb, 1.0); }
