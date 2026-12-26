// مشهد المعاينة: نفس شيدرات اللعبة على WebGL2
const cv = document.getElementById('c');
const gl = cv.getContext('webgl2', {antialias: false, preserveDrawingBuffer: true});
gl.getExtension('EXT_color_buffer_float');
gl.getExtension('EXT_float_blend');
const FLOAT_RT = !!gl.getExtension('EXT_color_buffer_float');
function sh(t, src) {
  const s = gl.createShader(t); gl.shaderSource(s, src); gl.compileShader(s);
  if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw new Error('SHADER ' + gl.getShaderInfoLog(s));
  return s;
}
function prog(v, f) {
  const p = gl.createProgram(); gl.attachShader(p, sh(gl.VERTEX_SHADER, v));
  gl.attachShader(p, sh(gl.FRAGMENT_SHADER, f)); gl.linkProgram(p);
  if (!gl.getProgramParameter(p, gl.LINK_STATUS)) throw new Error('LINK ' + gl.getProgramInfoLog(p));
  return p;
}
function U(p, names) { const o = {}; for (const n of names) o[n] = gl.getUniformLocation(p, n); return o; }
function loadImg(u) { return new Promise(r => { const i = new Image(); i.onload = () => r(i); i.src = u; }); }
function texFrom(im, noMip) {
  const t = gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, t);
  gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);   // مثل Android: الصف الأول = v=0
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA8, gl.RGBA, gl.UNSIGNED_BYTE, im);
  if (!noMip) gl.generateMipmap(gl.TEXTURE_2D);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, noMip ? gl.LINEAR : gl.LINEAR_MIPMAP_LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.REPEAT);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.REPEAT);
  return t;
}
function mul(a, b) {
  const o = new Float32Array(16);
  for (let i = 0; i < 4; i++) for (let j = 0; j < 4; j++) {
    let s = 0; for (let k = 0; k < 4; k++) s += a[k * 4 + j] * b[i * 4 + k];
    o[i * 4 + j] = s;
  }
  return o;
}
function persp(f, ar, nn, ff) {
  const t = 1 / Math.tan(f / 2); const o = new Float32Array(16);
  o[0] = t / ar; o[5] = t; o[10] = (ff + nn) / (nn - ff); o[11] = -1; o[14] = 2 * ff * nn / (nn - ff);
  return o;
}
function ortho(l, r, b, t, nn, ff) {
  const o = new Float32Array(16);
  o[0] = 2 / (r - l); o[5] = 2 / (t - b); o[10] = -2 / (ff - nn);
  o[12] = -(r + l) / (r - l); o[13] = -(t + b) / (t - b); o[14] = -(ff + nn) / (ff - nn); o[15] = 1;
  return o;
}
function lookAt(e, c, up) {
  let z = [e[0] - c[0], e[1] - c[1], e[2] - c[2]];
  let l = Math.hypot(z[0], z[1], z[2]); z = z.map(v => v / l);
  let x = [up[1] * z[2] - up[2] * z[1], up[2] * z[0] - up[0] * z[2], up[0] * z[1] - up[1] * z[0]];
  l = Math.hypot(x[0], x[1], x[2]); x = x.map(v => v / l);
  const y = [z[1] * x[2] - z[2] * x[1], z[2] * x[0] - z[0] * x[2], z[0] * x[1] - z[1] * x[0]];
  return new Float32Array([x[0], y[0], z[0], 0, x[1], y[1], z[1], 0, x[2], y[2], z[2], 0,
    -(x[0] * e[0] + x[1] * e[1] + x[2] * e[2]), -(y[0] * e[0] + y[1] * e[1] + y[2] * e[2]),
    -(z[0] * e[0] + z[1] * e[1] + z[2] * e[2]), 1]);
}
function invert(a) {
  const o = new Float32Array(16);
  const b00 = a[0] * a[5] - a[1] * a[4], b01 = a[0] * a[6] - a[2] * a[4], b02 = a[0] * a[7] - a[3] * a[4],
    b03 = a[1] * a[6] - a[2] * a[5], b04 = a[1] * a[7] - a[3] * a[5], b05 = a[2] * a[7] - a[3] * a[6],
    b06 = a[8] * a[13] - a[9] * a[12], b07 = a[8] * a[14] - a[10] * a[12], b08 = a[8] * a[15] - a[11] * a[12],
    b09 = a[9] * a[14] - a[10] * a[13], b10 = a[9] * a[15] - a[11] * a[13], b11 = a[10] * a[15] - a[11] * a[14];
  let det = b00 * b11 - b01 * b10 + b02 * b09 + b03 * b08 - b04 * b07 + b05 * b06;
  det = 1 / det;
  o[0] = (a[5] * b11 - a[6] * b10 + a[7] * b09) * det; o[1] = (a[2] * b10 - a[1] * b11 - a[3] * b09) * det;
  o[2] = (a[13] * b05 - a[14] * b04 + a[15] * b03) * det; o[3] = (a[10] * b04 - a[9] * b05 - a[11] * b03) * det;
  o[4] = (a[6] * b08 - a[4] * b11 - a[7] * b07) * det; o[5] = (a[0] * b11 - a[2] * b08 + a[3] * b07) * det;
  o[6] = (a[14] * b02 - a[12] * b05 - a[15] * b01) * det; o[7] = (a[8] * b05 - a[10] * b02 + a[11] * b01) * det;
  o[8] = (a[4] * b10 - a[5] * b08 + a[7] * b06) * det; o[9] = (a[1] * b08 - a[0] * b10 - a[3] * b06) * det;
  o[10] = (a[12] * b04 - a[13] * b02 + a[15] * b00) * det; o[11] = (a[9] * b02 - a[8] * b04 - a[11] * b00) * det;
  o[12] = (a[5] * b07 - a[4] * b09 - a[6] * b06) * det; o[13] = (a[0] * b09 - a[1] * b07 + a[2] * b06) * det;
  o[14] = (a[13] * b01 - a[12] * b03 - a[14] * b00) * det; o[15] = (a[8] * b03 - a[9] * b01 + a[10] * b00) * det;
  return o;
}

const SUN = [0.9936, 0.1736, -0.1051], SUNC = [3.10, 2.05, 1.10], SKYC = [0.150, 0.185, 0.260],
  HAZE = [0.880, 0.615, 0.400], FOGD = 0.00042;
const N = 2015, PX = [], PZ = [], PY = [];

function heightAt(x, z) {
  const n = HM.n, st = HM.step, half = HM.half;
  const fx = (x + half) / st, fz = (z + half) / st;
  const ix = Math.floor(fx), iz = Math.floor(fz);
  if (ix < 0 || iz < 0 || ix >= n - 1 || iz >= n - 1) {
    const cxi = Math.min(n - 2, Math.max(0, ix)), czi = Math.min(n - 2, Math.max(0, iz));
    return HM.h[czi * n + cxi];
  }
  const tx = fx - ix, tz = fz - iz;
  const a = HM.h[iz * n + ix], b = HM.h[iz * n + ix + 1],
    c = HM.h[(iz + 1) * n + ix], e = HM.h[(iz + 1) * n + ix + 1];
  return (a * (1 - tx) + b * tx) * (1 - tz) + (c * (1 - tx) + e * tx) * tz;
}
for (let i = 0; i < N; i++) {
  const th = 2 * Math.PI * i / N;
  const r = 540 + 128 * Math.sin(3 * th) + 58 * Math.sin(5 * th + 1.15) + 30 * Math.cos(2 * th - 0.4) + 16 * Math.sin(9 * th + 2.1);
  PX.push(Math.cos(th) * r); PZ.push(-Math.sin(th) * r); PY.push(0);
}
for (let i = 0; i < N; i++) PY[i] = heightAt(PX[i], PZ[i]);

main();
async function main() {
  const skyFS = CFG.dbg ? SH.FS_SKY.replace('oc=vec4(c,1.0);',
      CFG.dbg === 1 ? 'oc=vec4(fract(skyUV(d)),0.0,1.0);' : 'oc=vec4(texture(uSky,vec2(0.5,0.25)).rgb,1.0);')
    : SH.FS_SKY;
  const skyP = prog(SH.VS_SKY, skyFS), terrP = prog(SH.VS_TERR, SH.FS_TERR),
    watP = prog(SH.VS_WATER, SH.FS_WATER), brP = prog(SH.VS_POST, SH.FS_BRIGHT),
    blP = prog(SH.VS_POST, SH.FS_BLUR), fisP = prog(SH.VS_POST, SH.FS_FINAL),
    shP = prog(SH.VS_SHADOW, SH.FS_EMPTY), cubeP = prog(SH.VS_CUBE, SH.FS_CUBE);
  const ENV = ['uShadow', 'uIBL', 'uLightVP', 'uCascadeSplit', 'uNight', 'uWet', 'uSand', 'uBakeK', 'uWind'];
  const uSky = U(skyP, ['uInvVP', 'uSky', 'uSun', 'uSunC', 'uSkyC', 'uHazeC', 'uCam', 'uFogD', 'uTime'].concat(ENV));
  const uT = U(terrP, ['uProj', 'uView', 'uSun', 'uSunC', 'uSkyC', 'uHazeC', 'uCam', 'uFogD', 'uTime', 'uMode',
    'uTA', 'uTB', 'uTC', 'uTD', 'uTE', 'uTF', 'uTG', 'uTH'].concat(ENV));
  const uW = U(watP, ['uProj', 'uView', 'uSun', 'uSunC', 'uSkyC', 'uHazeC', 'uCam', 'uFogD', 'uTime',
    'uSky', 'uShore', 'uShoreHalf', 'uDeepC', 'uShallowC'].concat(ENV));
  const uB = U(brP, ['uTex', 'uThresh']), uBl = U(blP, ['uTex', 'uDir']),
    uS = U(shP, ['uLightVP', 'uModel']),
    uC = U(cubeP, ['uSkyTex', 'uFace', 'uRough', 'uGain']),
    uF = U(fisP, ['uColor', 'uBloom', 'uGod', 'uExposure', 'uDepth', 'uLUT', 'uTexel', 'uProj',
      'uSunScreen', 'uParams', 'uParams2', 'uParams3', 'uInvProj']);


  const T = {};
  for (const k in IMGS) { const im = await loadImg(IMGS[k]); T[k] = texFrom(im, k === 'sky'); }

  const C = CFG.idx;
  const camX = PX[C], camZ = PZ[C];
  const span = 820, stp = HM.step * 2.0;
  const m = Math.floor(2 * span / stp) + 1;
  const verts = new Float32Array(m * m * 9);
  const idxArr = new Uint32Array((m - 1) * (m - 1) * 6);
  let pi = 0;
  for (let j = 0; j < m; j++) for (let i = 0; i < m; i++) {
    const x = camX - span + i * stp, z = camZ - span + j * stp;
    const y = heightAt(x, z);
    const yx = heightAt(x + stp, z) - heightAt(x - stp, z);
    const yz = heightAt(x, z + stp) - heightAt(x, z - stp);
    let nx = -yx, ny = 2 * stp, nz = -yz;
    const l = Math.hypot(nx, ny, nz) || 1; nx /= l; ny /= l; nz /= l;
    const o = (j * m + i) * 9;
    verts[o] = x; verts[o + 1] = y; verts[o + 2] = z;
    verts[o + 3] = nx; verts[o + 4] = ny; verts[o + 5] = nz;
    const ci = Math.min(HM.n - 1, Math.max(0, Math.round((x + HM.half) / HM.step)));
    const cj = Math.min(HM.n - 1, Math.max(0, Math.round((z + HM.half) / HM.step)));
    verts[o + 6] = HM.shade[cj * HM.n + ci] / 255; verts[o + 7] = x; verts[o + 8] = z;
  }
  for (let j = 0; j < m - 1; j++) for (let i = 0; i < m - 1; i++) {
    const a = j * m + i, b = a + 1, c2 = a + m, d2 = c2 + 1;
    idxArr[pi++] = a; idxArr[pi++] = c2; idxArr[pi++] = b;
    idxArr[pi++] = b; idxArr[pi++] = c2; idxArr[pi++] = d2;
  }
  const tVao = gl.createVertexArray(); gl.bindVertexArray(tVao);
  const tVbo = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, tVbo);
  gl.bufferData(gl.ARRAY_BUFFER, verts, gl.STATIC_DRAW);
  gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 36, 0);
  gl.enableVertexAttribArray(1); gl.vertexAttribPointer(1, 3, gl.FLOAT, false, 36, 12);
  gl.enableVertexAttribArray(2); gl.vertexAttribPointer(2, 1, gl.FLOAT, false, 36, 24);
  gl.enableVertexAttribArray(3); gl.vertexAttribPointer(3, 2, gl.FLOAT, false, 36, 28);
  const tIbo = gl.createBuffer(); gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, tIbo);
  gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, idxArr, gl.STATIC_DRAW);
  gl.bindVertexArray(null);

  const SHN = 512, shore = new Uint8Array(SHN * SHN);
  for (let j = 0; j < SHN; j++) for (let i = 0; i < SHN; i++) {
    const x = camX - span + i * (2 * span / (SHN - 1)), z = camZ - span + j * (2 * span / (SHN - 1));
    let h = heightAt(x, z); if (isNaN(h)) h = 0;
    shore[j * SHN + i] = Math.max(0, Math.min(255, Math.round((h + 24) / 70 * 255)));
  }
  const shoreTex = gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, shoreTex);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.R8, SHN, SHN, 0, gl.RED, gl.UNSIGNED_BYTE, shore);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);

  const wq = new Float32Array([-1950, -1950, 1950, -1950, 1950, 1950, -1950, -1950, 1950, 1950, -1950, 1950]);
  const wVao = gl.createVertexArray(); gl.bindVertexArray(wVao);
  const wVbo = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, wVbo);
  gl.bufferData(gl.ARRAY_BUFFER, wq, gl.STATIC_DRAW);
  gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 8, 0);
  gl.bindVertexArray(null);
  // VAO للسماء: مثلث ملء الشاشة (كما في buildSkyQuad)
  const skyVao = gl.createVertexArray(); gl.bindVertexArray(skyVao);
  const skyVbo = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, skyVbo);
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
  gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0);
  gl.bindVertexArray(null);
  const qVao = gl.createVertexArray();   // بلا سمات (gl_VertexID)

  const W = 1280, Hh = 720;
  const i0 = C, i1 = (C + 22) % N;
  let tx = PX[i1] - PX[i0], tz = PZ[i1] - PZ[i0];
  const tl = Math.hypot(tx, tz); tx /= tl; tz /= tl;
  const nx = -tz, nz = tx;
  const camPos = [PX[i0] - tx * 8.0 + nx * 1.0, PY[i0] + 1.30, PZ[i0] - tz * 8.0 + nz * 1.0];
  const tgt = [PX[i0] + tx * 40, PY[i0] + 0.9, PZ[i0] + tz * 40];
  const proj = persp(66 * Math.PI / 180, W / Hh, 0.25, 4200);
  const view = lookAt(camPos, tgt, [0, 1, 0]);
  const VP = mul(proj, view);

  function mkFbo(w, h) {
    const f = gl.createFramebuffer(); gl.bindFramebuffer(gl.FRAMEBUFFER, f);
    const c = gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, c);
    if (FLOAT_RT) gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA16F, w, h, 0, gl.RGBA, gl.HALF_FLOAT, null);
    else gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA8, w, h, 0, gl.RGBA, gl.UNSIGNED_BYTE, null);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    const dp = gl.createRenderbuffer(); gl.bindRenderbuffer(gl.RENDERBUFFER, dp);
    gl.renderbufferStorage(gl.RENDERBUFFER, gl.DEPTH_COMPONENT24, w, h);
    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, c, 0);
    gl.framebufferRenderbuffer(gl.FRAMEBUFFER, gl.DEPTH_ATTACHMENT, gl.RENDERBUFFER, dp);
    return {f: f, c: c};
  }
  const hdr = mkFbo(W, Hh), bA = mkFbo(W / 4, Hh / 4), bB = mkFbo(W / 4, Hh / 4);

  // ================= ظلال متعددة الطبقات (CSM×3) =================
  const SHADOW = 1024, CASC = 3, R = 760;
  const shadowTex = gl.createTexture();
  gl.bindTexture(gl.TEXTURE_2D_ARRAY, shadowTex);
  gl.texImage3D(gl.TEXTURE_2D_ARRAY, 0, gl.DEPTH_COMPONENT24, SHADOW, SHADOW, CASC, 0,
      gl.DEPTH_COMPONENT, gl.UNSIGNED_INT, null);
  gl.texParameteri(gl.TEXTURE_2D_ARRAY, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D_ARRAY, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D_ARRAY, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_2D_ARRAY, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
  const shFbo = gl.createFramebuffer();
  gl.bindFramebuffer(gl.FRAMEBUFFER, shFbo);
  gl.drawBuffers([gl.NONE]);
  gl.viewport(0, 0, SHADOW, SHADOW);
  gl.enable(gl.DEPTH_TEST); gl.depthMask(true);
  const IDENT = new Float32Array([1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1]);
  const ctr = [camPos[0] + 70, 0, camPos[2] + 70];
  const eyeL = [ctr[0] + SUN[0] * R * 2, SUN[1] * R * 2 + 2, ctr[2] + SUN[2] * R * 2];
  const lv = lookAt(eyeL, ctr, [0, 1, 0]);
  const lp = ortho(-R, R, -R, R, 0.1, R * 5);
  const lvp = mul(lp, lv);
  const lvpArr = new Float32Array(48);
  for (let c = 0; c < CASC; c++) lvpArr.set(lvp, c * 16);
  gl.useProgram(shP);
  gl.uniformMatrix4fv(uS.uModel, false, IDENT);
  gl.uniformMatrix4fv(uS.uLightVP, false, lvp);
  for (let c = 0; c < CASC; c++) {
    gl.framebufferTextureLayer(gl.FRAMEBUFFER, gl.DEPTH_ATTACHMENT, shadowTex, 0, c);
    gl.clearDepth(1.0); gl.clear(gl.DEPTH_BUFFER_BIT);
    gl.bindVertexArray(tVao);
    gl.drawElements(gl.TRIANGLES, idxArr.length, gl.UNSIGNED_INT, 0);
  }
  gl.bindVertexArray(null);

  // ================= بيئة IBL مسبقة الترشيح =================
  const iblTex = gl.createTexture();
  gl.bindTexture(gl.TEXTURE_CUBE_MAP, iblTex);
  for (let f = 0; f < 6; f++)
    gl.texImage2D(gl.TEXTURE_CUBE_MAP_POSITIVE_X + f, 0, gl.RGBA8, 128, 128, 0, gl.RGBA, gl.UNSIGNED_BYTE, null);
  gl.texParameteri(gl.TEXTURE_CUBE_MAP, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
  gl.texParameteri(gl.TEXTURE_CUBE_MAP, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_CUBE_MAP, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_CUBE_MAP, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
  const iblFbo = gl.createFramebuffer();
  gl.bindFramebuffer(gl.FRAMEBUFFER, iblFbo);
  gl.useProgram(cubeP);
  gl.activeTexture(gl.TEXTURE0 + 9); gl.bindTexture(gl.TEXTURE_2D, T.sky);
  gl.uniform1i(uC.uSkyTex, 9); gl.uniform1f(uC.uRough, 0.0); gl.uniform1f(uC.uGain, 1.45);
  gl.viewport(0, 0, 128, 128); gl.disable(gl.DEPTH_TEST);
  for (let f = 0; f < 6; f++) {
    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0,
        gl.TEXTURE_CUBE_MAP_POSITIVE_X + f, iblTex, 0);
    gl.uniform1i(uC.uFace, f);
    gl.bindVertexArray(qVao); gl.drawArrays(gl.TRIANGLES, 0, 3);
  }
  gl.bindVertexArray(null);
  gl.bindTexture(gl.TEXTURE_CUBE_MAP, iblTex);
  gl.generateMipmap(gl.TEXTURE_CUBE_MAP);

  // ================= LUT ثلاثي الأبعاد 16³ =================
  const LUTN = 16, lutData = new Uint8Array(LUTN * LUTN * LUTN * 3);
  let li = 0;
  for (let b = 0; b < LUTN; b++) for (let g = 0; g < LUTN; g++) for (let r = 0; r < LUTN; r++) {
    let rr = r / (LUTN - 1), gg = g / (LUTN - 1), bb = b / (LUTN - 1);
    // منحنى S لطيف + دفء في الظلال + برودة في الإضاءة (تدريج سينمائي)
    const sc = v => Math.min(1, Math.max(0, v * v * (3 - 2 * v) * 0.88 + v * 0.12));
    rr = sc(rr); gg = sc(gg); bb = sc(bb);
    rr = Math.min(1, rr * 1.035 + 0.006); gg = Math.min(1, gg * 1.005);
    bb = Math.min(1, bb * 0.975 + 0.004);
    lutData[li++] = Math.round(rr * 255); lutData[li++] = Math.round(gg * 255); lutData[li++] = Math.round(bb * 255);
  }
  const lutTex = gl.createTexture();
  gl.bindTexture(gl.TEXTURE_3D, lutTex);
  gl.texImage3D(gl.TEXTURE_3D, 0, gl.RGB8, LUTN, LUTN, LUTN, 0, gl.RGB, gl.UNSIGNED_BYTE, lutData);
  gl.texParameteri(gl.TEXTURE_3D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_3D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_3D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_3D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_3D, gl.TEXTURE_WRAP_R, gl.CLAMP_TO_EDGE);

  // نسيج 1×1 مساعد (تعريض/أشعة/عمق وهمي)
  function oneByOne(internal, fmt, type, px) {
    const t = gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, t);
    gl.texImage2D(gl.TEXTURE_2D, 0, internal, 1, 1, 0, fmt, type, px);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    return t;
  }
  const expoTex = oneByOne(gl.RGBA8, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array([255, 255, 255, 255]));
  const godTex = oneByOne(gl.RGBA8, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array([0, 0, 0, 255]));
  const depthTex = oneByOne(gl.R8, gl.RED, gl.UNSIGNED_BYTE, new Uint8Array([255]));

  function bindEnv(u) {
    gl.activeTexture(gl.TEXTURE0 + 8); gl.bindTexture(gl.TEXTURE_2D_ARRAY, shadowTex);
    gl.uniform1i(u.uShadow, 8);
    gl.activeTexture(gl.TEXTURE0 + 9); gl.bindTexture(gl.TEXTURE_CUBE_MAP, iblTex);
    gl.uniform1i(u.uIBL, 9);
    gl.uniformMatrix4fv(u.uLightVP, false, lvpArr);
    gl.uniform4f(u.uCascadeSplit, 240, 520, R, CASC);
    gl.uniform1f(u.uNight, 0.0); gl.uniform1f(u.uWet, 0.0); gl.uniform1f(u.uSand, 0.0);
    gl.uniform1f(u.uBakeK, 1.0); gl.uniform3f(u.uWind, 2.2, 0.0, 0.9);
    gl.activeTexture(gl.TEXTURE0);
  }


  gl.bindFramebuffer(gl.FRAMEBUFFER, hdr.f); gl.viewport(0, 0, W, Hh);
  gl.clearColor(0, 0, 0, 1); gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
  gl.enable(gl.DEPTH_TEST);

  gl.disable(gl.DEPTH_TEST); gl.depthMask(false);
  gl.useProgram(skyP);
  gl.uniformMatrix4fv(uSky.uInvVP, false, invert(VP));
  gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, T.sky); gl.uniform1i(uSky.uSky, 0);
  gl.uniform3fv(uSky.uSun, SUN); gl.uniform3fv(uSky.uSunC, SUNC); gl.uniform3fv(uSky.uSkyC, SKYC);
  gl.uniform3fv(uSky.uHazeC, HAZE); gl.uniform3fv(uSky.uCam, camPos); gl.uniform1f(uSky.uFogD, FOGD);
  gl.uniform1f(uSky.uTime, 12.0);
  bindEnv(uSky);
  gl.bindVertexArray(skyVao); gl.drawArrays(gl.TRIANGLES, 0, 3);
  gl.enable(gl.DEPTH_TEST); gl.depthMask(true);

  gl.useProgram(terrP);
  gl.uniformMatrix4fv(uT.uProj, false, proj); gl.uniformMatrix4fv(uT.uView, false, view);
  gl.uniform3fv(uT.uSun, SUN); gl.uniform3fv(uT.uSunC, SUNC); gl.uniform3fv(uT.uSkyC, SKYC);
  gl.uniform3fv(uT.uHazeC, HAZE); gl.uniform3fv(uT.uCam, camPos); gl.uniform1f(uT.uFogD, FOGD);
  gl.uniform1f(uT.uTime, 12.0); gl.uniform1f(uT.uMode, 0);
  const binds = [[T.gndA, 'uTA'], [T.gndN, 'uTB'], [T.rockA, 'uTC'], [T.rockN, 'uTD'],
    [T.roadA, 'uTE'], [T.roadN, 'uTF'], [T.sandA, 'uTG'], [T.sandN, 'uTH']];
  binds.forEach((b, i) => { gl.activeTexture(gl.TEXTURE0 + i); gl.bindTexture(gl.TEXTURE_2D, b[0]); gl.uniform1i(uT[b[1]], i); });
  bindEnv(uT);
  gl.bindVertexArray(tVao); gl.drawElements(gl.TRIANGLES, idxArr.length, gl.UNSIGNED_INT, 0);
  gl.bindVertexArray(null);

  gl.useProgram(watP);
  gl.uniformMatrix4fv(uW.uProj, false, proj); gl.uniformMatrix4fv(uW.uView, false, view);
  gl.uniform3fv(uW.uSun, SUN); gl.uniform3fv(uW.uSunC, SUNC); gl.uniform3fv(uW.uSkyC, SKYC);
  gl.uniform3fv(uW.uHazeC, HAZE); gl.uniform3fv(uW.uCam, camPos); gl.uniform1f(uW.uFogD, FOGD);
  gl.uniform1f(uW.uTime, 12.0);
  gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, T.sky); gl.uniform1i(uW.uSky, 0);
  gl.activeTexture(gl.TEXTURE1); gl.bindTexture(gl.TEXTURE_2D, shoreTex); gl.uniform1i(uW.uShore, 1);
  gl.uniform1f(uW.uShoreHalf, span);
  gl.uniform3f(uW.uDeepC, 0.020, 0.075, 0.115); gl.uniform3f(uW.uShallowC, 0.085, 0.330, 0.340);
  bindEnv(uW);
  gl.bindVertexArray(wVao); gl.drawArrays(gl.TRIANGLES, 0, 6);
  gl.bindVertexArray(null);

  gl.disable(gl.DEPTH_TEST);
  gl.bindFramebuffer(gl.FRAMEBUFFER, bA.f); gl.viewport(0, 0, W / 4, Hh / 4);
  gl.useProgram(brP); gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, hdr.c);
  gl.uniform1i(uB.uTex, 0); gl.uniform1f(uB.uThresh, 0.85);
  gl.bindVertexArray(qVao); gl.drawArrays(gl.TRIANGLES, 0, 3);
  gl.useProgram(blP); gl.uniform1i(uBl.uTex, 0);
  gl.bindFramebuffer(gl.FRAMEBUFFER, bB.f); gl.bindTexture(gl.TEXTURE_2D, bA.c);
  gl.uniform2f(uBl.uDir, 1 / (W / 4), 0); gl.drawArrays(gl.TRIANGLES, 0, 3);
  gl.bindFramebuffer(gl.FRAMEBUFFER, bA.f); gl.bindTexture(gl.TEXTURE_2D, bB.c);
  gl.uniform2f(uBl.uDir, 0, 1 / (Hh / 4)); gl.drawArrays(gl.TRIANGLES, 0, 3);

  gl.bindFramebuffer(gl.FRAMEBUFFER, null); gl.viewport(0, 0, W, Hh);
  gl.useProgram(fisP);
  gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, hdr.c); gl.uniform1i(uF.uColor, 0);
  gl.activeTexture(gl.TEXTURE1); gl.bindTexture(gl.TEXTURE_2D, bA.c); gl.uniform1i(uF.uBloom, 1);
  gl.activeTexture(gl.TEXTURE2); gl.bindTexture(gl.TEXTURE_2D, godTex); gl.uniform1i(uF.uGod, 2);
  gl.activeTexture(gl.TEXTURE3); gl.bindTexture(gl.TEXTURE_2D, expoTex); gl.uniform1i(uF.uExposure, 3);
  gl.activeTexture(gl.TEXTURE0 + 11); gl.bindTexture(gl.TEXTURE_2D, depthTex); gl.uniform1i(uF.uDepth, 11);
  gl.activeTexture(gl.TEXTURE0 + 13); gl.bindTexture(gl.TEXTURE_3D, lutTex); gl.uniform1i(uF.uLUT, 13);
  gl.uniform2f(uF.uTexel, 1 / W, 1 / Hh);
  gl.uniformMatrix4fv(uF.uProj, false, proj);
  gl.uniformMatrix4fv(uF.uInvProj, false, invert(proj));
  gl.uniform3f(uF.uSunScreen, 0.62, 0.60, 0.85);
  gl.uniform4f(uF.uParams, 0.62, 0.55, 0.0, 0.0009);
  gl.uniform4f(uF.uParams2, 0.42, 0.012, 1.10, 0.0);
  gl.uniform4f(uF.uParams3, 60.0, 40.0, 0.0, 0.0);
  gl.bindVertexArray(qVao); gl.drawArrays(gl.TRIANGLES, 0, 3);
  gl.bindVertexArray(null);
  let nanCount = 0;
  for (let i = 0; i < verts.length; i++) if (!isFinite(verts[i])) nanCount++;
  console.log('CAM ' + JSON.stringify(camPos) + ' roadY=' + PY[C].toFixed(2) +
      ' hAtCam=' + heightAt(camPos[0], camPos[2]).toFixed(2) +
      ' nanVerts=' + nanCount + ' tris=' + (idxArr.length / 3) +
      ' hRange=' + Math.min.apply(null, PY.filter(v => isFinite(v))).toFixed(1) + '..' +
      Math.max.apply(null, PY.filter(v => isFinite(v))).toFixed(1));
  window.__done = 1;
}
