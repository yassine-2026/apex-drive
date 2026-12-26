/* رأس إلزامي لشيدرات ما بعد المعالجة.
   GLSL ES 3.0 يوجب تحديد دقة الفاصلة العائمة في الشيدر المجزّأ؛ غيابه كان
   يمنع ترجمة FS_COPY/FS_FXAA/FS_BLUR/FS_BRIGHT/FS_LUM/FS_COMBINE على أي تعريف صارم. */
precision highp float;
precision highp int;
precision highp sampler2D;
precision highp sampler3D;
precision highp samplerCube;
float hash21(vec2 p){ p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }
vec3 aces(vec3 x){ return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }
