#!/usr/bin/env python3
"""يبني صفحة WebGL2 تعرض الشيدرات الحقيقية للعبة مع بيانات التضاريس الحقيقية
لمعاينة النتيجة بصرياً على الحاسوب قبل تصدير APK (نفس GLSL ES 3.00)."""
import json
import os
import re
import shutil

ROOT = "/home/user/apex_mobile"
PREV = os.path.join(ROOT, "docs", "preview")
ASSETS = os.path.join(ROOT, "app", "assets")
os.makedirs(os.path.join(PREV, "tex"), exist_ok=True)

bundle = open(os.path.join(PREV, "shaders.txt"), encoding="utf-8").read()
parts = {}
for m in re.finditer(r"==(\w+)==\n(.*?)(?=\n==\w+==|\Z)", bundle, re.S):
    parts[m.group(1)] = m.group(2).rstrip("\n")

for f in ["heightmap.bin", "heightmap_far.bin", "track_profile.bin"]:
    shutil.copy(os.path.join(ASSETS, "world", f), os.path.join(PREV, f))
for f in os.listdir(os.path.join(ASSETS, "world", "tex")):
    shutil.copy(os.path.join(ASSETS, "world", "tex", f), os.path.join(PREV, "tex", f))

HTML = """<!doctype html><html><head><meta charset="utf-8"><title>APEX terrain preview</title>
<style>html,body{margin:0;background:#000;overflow:hidden}canvas{display:block}</style></head>
<body><canvas id="c" width="1280" height="720"></canvas>
<script>
const GLSL = %(shaders)s;
const cv = document.getElementById('c');
const gl = cv.getContext('webgl2', {antialias:true, preserveDrawingBuffer:true});
if(!gl){ document.title='NO WEBGL2'; }

function sh(type, src){
  const s = gl.createShader(type); gl.shaderSource(s, src); gl.compileShader(s);
  if(!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(s)+"\\n"+src);
  return s;
}
function prog(vs, fs){
  const p = gl.createProgram();
  gl.attachShader(p, sh(gl.VERTEX_SHADER, vs));
  gl.attachShader(p, sh(gl.FRAGMENT_SHADER, fs));
  gl.linkProgram(p);
  if(!gl.getProgramParameter(p, gl.LINK_STATUS)) throw new Error(gl.getProgramInfoLog(p));
  return p;
}
const UNI = new Map();
function u(p, name){ const k=p+'|'+name; if(!UNI.has(k)) UNI.set(k, gl.getUniformLocation(p,name)); return UNI.get(k); }

function mat4(){ return new Float32Array(16); }
function perspective(out, fovy, aspect, near, far){
  const f = 1/Math.tan(fovy/2), nf = 1/(near-far);
  out.fill(0);
  out[0]=f/aspect; out[5]=f; out[10]=(far+near)*nf; out[11]=-1; out[14]=2*far*near*nf;
  return out;
}
function lookAt(out, ex,ey,ez, cx,cy,cz){
  let zx=ex-cx, zy=ey-cy, zz=ez-cz;
  let l=Math.hypot(zx,zy,zz); zx/=l; zy/=l; zz/=l;
  let xx=zz*0-0*zy, xy=0*zx-zx*0, xz=0; // up=(0,1,0) cross z
  xx = 1*zz - 0*zy; xy = 0*zx - 0*zz; xz = 0*zy - 1*zx;
  l=Math.hypot(xx,xy,xz)||1; xx/=l; xy/=l; xz/=l;
  const yx = zy*xz-zz*xy, yy = zz*xx-zx*xz, yz = zx*xy-zy*xx;
  out[0]=xx; out[1]=yx; out[2]=zx; out[3]=0;
  out[4]=xy; out[5]=yy; out[6]=zy; out[7]=0;
  out[8]=xz; out[9]=yz; out[10]=zz; out[11]=0;
  out[12]=-(xx*ex+xy*ey+xz*ez);
  out[13]=-(yx*ex+yy*ey+yz*ez);
  out[14]=-(zx*ex+zy*ey+zz*ez);
  out[15]=1;
  return out;
}
function invert(m){
  const o = new Float32Array(16);
  const a=m;
  const b00=a[0]*a[5]-a[1]*a[4], b01=a[0]*a[6]-a[2]*a[4], b02=a[0]*a[7]-a[3]*a[4],
        b03=a[1]*a[6]-a[2]*a[5], b04=a[1]*a[7]-a[3]*a[5], b05=a[2]*a[7]-a[3]*a[6],
        b06=a[8]*a[13]-a[9]*a[12], b07=a[8]*a[14]-a[10]*a[12], b08=a[8]*a[15]-a[11]*a[12],
        b09=a[9]*a[14]-a[10]*a[13], b10=a[9]*a[15]-a[11]*a[13], b11=a[10]*a[15]-a[11]*a[14];
  let det = b00*b11-b01*b10+b02*b09+b03*b08-b04*b07+b05*b06;
  if(!det) return o;
  det = 1/det;
  o[0]=(a[5]*b11-a[6]*b10+a[7]*b09)*det; o[1]=(a[2]*b10-a[1]*b11-a[3]*b09)*det;
  o[2]=(a[13]*b05-a[14]*b04+a[15]*b03)*det; o[3]=(a[10]*b04-a[9]*b05-a[11]*b03)*det;
  o[4]=(a[6]*b08-a[4]*b11-a[7]*b07)*det; o[5]=(a[0]*b11-a[2]*b08+a[3]*b07)*det;
  o[6]=(a[14]*b02-a[12]*b05-a[15]*b01)*det; o[7]=(a[8]*b05-a[10]*b02+a[11]*b01)*det;
  o[8]=(a[4]*b10-a[5]*b08+a[7]*b06)*det; o[9]=(a[1]*b08-a[0]*b10-a[3]*b06)*det;
  o[10]=(a[12]*b04-a[13]*b02+a[15]*b00)*det; o[11]=(a[9]*b02-a[8]*b04-a[11]*b00)*det;
  o[12]=(a[5]*b07-a[4]*b09-a[6]*b06)*det; o[13]=(a[0]*b09-a[1]*b07+a[2]*b06)*det;
  o[14]=(a[13]*b01-a[12]*b03-a[14]*b00)*det; o[15]=(a[8]*b03-a[9]*b01+a[10]*b00)*det;
  return o;
}

function parseHM(buf){
  const dv = new DataView(buf);
  const n = dv.getInt32(4, true);
  const step = dv.getFloat32(8, true);
  const base = dv.getFloat32(12, true);
  const h = new Float32Array(n*n);
  for(let i=0;i<n*n;i++) h[i] = dv.getInt16(16+i*2, true)/100 + base;
  const shade = new Uint8Array(buf, 16+n*n*2, n*n);
  return {n, step, base, h, shade};
}

function buildTerrain(t, yOff){
  const n = t.n, step = t.step, half = (n-1)*step*0.5;
  const verts = n*n, out = new Float32Array(verts*9);
  for(let jz=0;jz<n;jz++){
    for(let jx=0;jx<n;jx++){
      const gi = jz*n+jx, o = gi*9;
      const px = -half + jx*step, pz = -half + jz*step;
      const gxm = Math.max(0,jx-1), gxp = Math.min(n-1,jx+1);
      const gzm = Math.max(0,jz-1), gzp = Math.min(n-1,jz+1);
      const dhdx = (t.h[jz*n+gxp]-t.h[jz*n+gxm])/((gxp-gxm)*step);
      const dhdz = (t.h[gzp*n+jx]-t.h[gzm*n+jx])/((gzp-gzm)*step);
      let nx=-dhdx, ny=1, nz=-dhdz; const l=Math.hypot(nx,ny,nz);
      out[o]=px; out[o+1]=t.h[gi]+yOff; out[o+2]=pz;
      out[o+3]=nx/l; out[o+4]=ny/l; out[o+5]=nz/l;
      out[o+6]=t.shade[gi]/255;
      out[o+7]=jx*step; out[o+8]=jz*step;
    }
  }
  const idx = new Uint32Array((n-1)*(n-1)*6);
  let k=0;
  for(let jz=0;jz<n-1;jz++) for(let jx=0;jx<n-1;jx++){
    const a=jz*n+jx, b=a+1, c=a+n, d=c+1;
    idx[k++]=a; idx[k++]=c; idx[k++]=b;
    idx[k++]=b; idx[k++]=c; idx[k++]=d;
  }
  const vao = gl.createVertexArray();
  gl.bindVertexArray(vao);
  const vbo = gl.createBuffer();
  gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
  gl.bufferData(gl.ARRAY_BUFFER, out, gl.STATIC_DRAW);
  const S = 9*4;
  gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0,3,gl.FLOAT,false,S,0);
  gl.enableVertexAttribArray(1); gl.vertexAttribPointer(1,3,gl.FLOAT,false,S,12);
  gl.enableVertexAttribArray(2); gl.vertexAttribPointer(2,1,gl.FLOAT,false,S,24);
  gl.enableVertexAttribArray(3); gl.vertexAttribPointer(3,2,gl.FLOAT,false,S,28);
  const ibo = gl.createBuffer();
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ibo);
  gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, idx, gl.STATIC_DRAW);
  gl.bindVertexArray(null);
  return {vao, count: idx.length, tris: idx.length/3};
}

// ---- الحلبة (مطابقة Core.Track)
function trackPoints(){
  const RAW=2400, TAU=Math.PI*2;
  const rx=new Float64Array(RAW), rz=new Float64Array(RAW), rd=new Float64Array(RAW);
  for(let i=0;i<RAW;i++){
    const th=TAU*i/RAW;
    const r=615+138*Math.sin(3*th)+66*Math.sin(5*th+1.15)+34*Math.cos(2*th-0.4)+18*Math.sin(9*th+2.1);
    rx[i]=Math.cos(th)*r; rz[i]=Math.sin(th)*r;
  }
  let total=0;
  for(let i=0;i<RAW;i++){ const j=(i+1)%%RAW; rd[i]=Math.hypot(rx[j]-rx[i], rz[j]-rz[i]); total+=rd[i]; }
  const N=Math.max(64, Math.floor(total/2.0)), step=total/N;
  const PX=new Float32Array(N), PZ=new Float32Array(N), TX=new Float32Array(N), TZ=new Float32Array(N),
        NX=new Float32Array(N), NZ=new Float32Array(N);
  let seg=0, segPos=0;
  for(let i=0;i<N;i++){
    const tg=i*step;
    while(segPos+rd[seg]<tg){ segPos+=rd[seg]; seg=(seg+1)%%RAW; }
    const j=(seg+1)%%RAW, t=(tg-segPos)/Math.max(rd[seg],1e-4);
    PX[i]=rx[seg]+(rx[j]-rx[seg])*t; PZ[i]=rz[seg]+(rz[j]-rz[seg])*t;
  }
  for(let i=0;i<N;i++){
    const i0=(i-1+N)%%N, i1=(i+1)%%N;
    let tx=PX[i1]-PX[i0], tz=PZ[i1]-PZ[i0], L=Math.hypot(tx,tz)||1;
    TX[i]=tx/L; TZ[i]=tz/L; NX[i]=-TZ[i]; NZ[i]=TX[i];
  }
  return {N, step, length: step*N, PX, PZ, TX, TZ, NX, NZ};
}

function bilinear(t, x, z){
  const half=(t.n-1)*t.step*0.5;
  const fx=(x+half)/t.step, fz=(z+half)/t.step;
  if(fx<0||fz<0||fx>=t.n-1||fz>=t.n-1) return null;
  const ix=Math.floor(fx), iz=Math.floor(fz), ax=fx-ix, az=fz-iz;
  const i0=iz*t.n+ix;
  return t.h[i0]*(1-ax)*(1-az)+t.h[i0+1]*ax*(1-az)+t.h[i0+t.n]*(1-ax)*az+t.h[i0+t.n+1]*ax*az;
}

function loadTex(url, srgb){
  return new Promise((res)=>{
    const img = new Image();
    img.onload = ()=>{
      const tx = gl.createTexture();
      gl.bindTexture(gl.TEXTURE_2D, tx);
      gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, img);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.REPEAT);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.REPEAT);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
      const anx = gl.getExtension("EXT_texture_filter_anisotropic");
      if(anx) gl.texParameterf(gl.TEXTURE_2D, anx.TEXTURE_MAX_ANISOTROPY_EXT, Math.min(8, gl.getParameter(anx.MAX_TEXTURE_MAX_ANISOTROPY_EXT)));
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
      gl.generateMipmap(gl.TEXTURE_2D);
      res(tx);
    };
    img.onerror = ()=>res(0);
    img.src = url;
  });
}

const STATE = {};
async function boot(){
  const buf = await (await fetch('heightmap.bin')).arrayBuffer();
  const t = parseHM(buf);
  const fbuf = await (await fetch('heightmap_far.bin')).arrayBuffer();
  const tf = parseHM(fbuf);
  const prof = new Float32Array(await (await fetch('track_profile.bin')).arrayBuffer(), 12);
  STATE.t=t; STATE.tf=tf; STATE.prof=prof;
  STATE.terr = buildTerrain(t, 0);
  STATE.far = buildTerrain(tf, -2.5);
  STATE.trk = trackPoints();
  // ‏ارتفاع الطريق من الملف الحقيقي
  const trk = STATE.trk;
  trk.PY = new Float32Array(trk.N);
  for(let i=0;i<trk.N;i++){
    const f=i/trk.N*prof.length, j=Math.floor(f)%%prof.length, j1=(j+1)%%prof.length;
    trk.PY[i]=prof[j]*(1-(f-j))+prof[j1]*(f-j);
  }
  const names = ['ground_albedo.jpg','ground_normal.jpg','rock_albedo.jpg','rock_normal.jpg','road_albedo.jpg','road_normal.jpg'];
  STATE.tex = [];
  for(const nme of names) STATE.tex.push(await loadTex('tex/'+nme, true));
  STATE.sky = await loadTex('tex/sky.jpg', true);

  STATE.pTerr = prog(GLSL.VS_TERR, GLSL.FS_TERR);
  STATE.pSky = prog(GLSL.VS_SKY, GLSL.FS_SKY);

  // ‏شبكة الطريق
  STATE.road = buildRoad(trk);
  window.READY = true;
  document.title = 'READY tris=' + (STATE.terr.tris + STATE.far.tris + STATE.road.tris);
  render();
}

function buildRoad(trk){
  const N=trk.N, half=8.35;
  const n=N*2;
  const verts=new Float32Array(n*2*9);
  const idx=new Uint16Array(n*2*3);
  let vp=0, ip=0, arc=0;
  const sx=new Float32Array(n), sz=new Float32Array(n), sy=new Float32Array(n),
        snx=new Float32Array(n), snz=new Float32Array(n), sv=new Float32Array(n);
  for(let k=0;k<n;k++){
    const i=Math.floor(k/2), f=(k%%2===0)?0:0.5, i1=(i+1)%%N;
    sx[k]=trk.PX[i]+(trk.PX[i1]-trk.PX[i])*f;
    sz[k]=trk.PZ[i]+(trk.PZ[i1]-trk.PZ[i])*f;
    sy[k]=trk.PY[i]+(trk.PY[i1]-trk.PY[i])*f+0.06;
    let nx=trk.NX[i]+(trk.NX[i1]-trk.NX[i])*f, nz=trk.NZ[i]+(trk.NZ[i1]-trk.NZ[i])*f;
    const l=Math.hypot(nx,nz)||1; snx[k]=nx/l; snz[k]=nz/l;
    sv[k]=arc/18; if(k%%2===1) arc+=trk.step;
  }
  for(let k=0;k<n;k++){
    for(let side=0;side<2;side++){
      const sg = side===0?1:-1;
      verts[vp]=sx[k]+snx[k]*half*sg; verts[vp+1]=sy[k]; verts[vp+2]=sz[k]+snz[k]*half*sg;
      verts[vp+3]=0; verts[vp+4]=1; verts[vp+5]=0; verts[vp+6]=1;
      verts[vp+7]= side===0?1:0; verts[vp+8]=sv[k];
      vp+=9;
    }
  }
  for(let k=0;k<n;k++){
    const k1=(k+1)%%n, a=k*2, b=k*2+1, c=k1*2, d=k1*2+1;
    idx[ip++]=a; idx[ip++]=c; idx[ip++]=b; idx[ip++]=b; idx[ip++]=c; idx[ip++]=d;
  }
  const vao=gl.createVertexArray();
  gl.bindVertexArray(vao);
  const vbo=gl.createBuffer();
  gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
  gl.bufferData(gl.ARRAY_BUFFER, verts, gl.STATIC_DRAW);
  const S=9*4;
  gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0,3,gl.FLOAT,false,S,0);
  gl.enableVertexAttribArray(1); gl.vertexAttribPointer(1,3,gl.FLOAT,false,S,12);
  gl.enableVertexAttribArray(2); gl.vertexAttribPointer(2,1,gl.FLOAT,false,S,24);
  gl.enableVertexAttribArray(3); gl.vertexAttribPointer(3,2,gl.FLOAT,false,S,28);
  const ibo=gl.createBuffer();
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ibo);
  gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, idx, gl.STATIC_DRAW);
  gl.bindVertexArray(null);
  return {vao, count: ip, tris: ip/3};
}

const SUN=[0.437,0.670,-0.599], FOG=[0.60,0.65,0.70], FOGD=0.00040;

function render(){
  const trk=STATE.trk, t=STATE.t;
  const mode = location.hash.replace('#','') || 'driver';
  const i0 = 120;
  let camx, camy, camz, tx, ty, tz;
  const cx=trk.PX[i0], cz=trk.PZ[i0], cy=trk.PY[i0];
  if(mode==='chase'){
    camx = cx - trk.TX[i0]*11; camz = cz - trk.TZ[i0]*11; camy = cy + 4.2;
    tx = cx + trk.TX[i0]*55; tz = cz + trk.TZ[i0]*55; ty = cy + 1.5;
  } else if(mode==='aerial'){
    camx = cx - trk.TX[i0]*260 + trk.NX[i0]*120; camz = cz - trk.TZ[i0]*260 + trk.NZ[i0]*120;
    camy = cy + 150;
    tx = cx + trk.TX[i0]*120; tz = cz + trk.TZ[i0]*120; ty = cy;
  } else {
    camx = cx - trk.TX[i0]*9; camz = cz - trk.TZ[i0]*9; camy = cy + 1.35;
    tx = cx + trk.TX[i0]*60; tz = cz + trk.TZ[i0]*60; ty = cy + 1.1;
  }
  const P=perspective(mat4(), 62*Math.PI/180, cv.width/cv.height, 0.25, 5000);
  const V=lookAt(mat4(), camx,camy,camz, tx,ty,tz);

  gl.viewport(0,0,cv.width,cv.height);
  gl.clearColor(FOG[0],FOG[1],FOG[2],1);
  gl.enable(gl.DEPTH_TEST);
  gl.depthMask(true);
  gl.clear(gl.COLOR_BUFFER_BIT|gl.DEPTH_BUFFER_BIT);

  // sky
  const VPM = mat4();
  // multiply P*V
  for(let r=0;r<4;r++)for(let c=0;c<4;c++){let s=0;for(let k=0;k<4;k++)s+=P[k*4+r]*V[c*4+k];VPM[c*4+r]=s;}
  const IVP = invert(VPM);
  gl.disable(gl.DEPTH_TEST); gl.depthMask(false);
  gl.useProgram(STATE.pSky);
  gl.uniformMatrix4fv(u(STATE.pSky,'uInvVP'), false, IVP);
  gl.uniform3f(u(STATE.pSky,'uSunDir'), SUN[0],SUN[1],SUN[2]);
  gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, STATE.sky);
  gl.uniform1i(u(STATE.pSky,'uSky'), 0);
  gl.bindVertexArray(STATE.skyQuad);
  gl.drawArrays(gl.TRIANGLES,0,3);
  gl.enable(gl.DEPTH_TEST); gl.depthMask(true);

  // terrain
  const p=STATE.pTerr;
  gl.useProgram(p);
  gl.uniformMatrix4fv(u(p,'uProj'), false, P);
  gl.uniformMatrix4fv(u(p,'uView'), false, V);
  gl.uniform3f(u(p,'uSun'), SUN[0],SUN[1],SUN[2]);
  gl.uniform3f(u(p,'uCam'), camx,camy,camz);
  gl.uniform3f(u(p,'uFogC'), FOG[0],FOG[1],FOG[2]);
  gl.uniform1f(u(p,'uFogD'), FOGD);
  const names=['uTA','uTB','uTC','uTD','uTE','uTF'];
  for(let k=0;k<6;k++){
    gl.activeTexture(gl.TEXTURE0+k);
    gl.bindTexture(gl.TEXTURE_2D, STATE.tex[k]);
    gl.uniform1i(u(p,names[k]), k);
  }
  gl.uniform1f(u(p,'uMode'), 0);
  gl.bindVertexArray(STATE.far.vao); gl.drawElements(gl.TRIANGLES, STATE.far.count, gl.UNSIGNED_INT, 0);
  gl.bindVertexArray(STATE.terr.vao); gl.drawElements(gl.TRIANGLES, STATE.terr.count, gl.UNSIGNED_INT, 0);
  gl.uniform1f(u(p,'uMode'), 1);
  gl.bindVertexArray(STATE.road.vao); gl.drawElements(gl.TRIANGLES, STATE.road.count, gl.UNSIGNED_SHORT, 0);
  gl.bindVertexArray(null);
  window.RENDERED = true;
}

// quad للسماء
function initSkyQuad(){
  const vao=gl.createVertexArray(); gl.bindVertexArray(vao);
  const vbo=gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1,-1, 3,-1, -1,3]), gl.STATIC_DRAW);
  gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0,2,gl.FLOAT,false,0,0);
  gl.bindVertexArray(null);
  return vao;
}
STATE.skyQuad = null;
window.addEventListener('load', ()=>{
  STATE.skyQuad = initSkyQuad();
  boot().catch(e=>{ document.title='ERROR '+e.message; console.error(e); });
});
</script></body></html>
"""

open(os.path.join(PREV, "terrain.html"), "w", encoding="utf-8").write(
    HTML % {"shaders": json.dumps(parts)})
print("كتب docs/preview/terrain.html")
