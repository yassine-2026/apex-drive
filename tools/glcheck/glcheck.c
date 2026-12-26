/* glcheck — يترجم كل برامج APEX DRIVE على سياق EGL+GLES3 حقيقي (Mesa llvmpipe)
   ويطبع سجل المُترجم لكل شيدر. هذا ليس محاكاة: نفس تعليمات GLES3 التي ينفذها الهاتف. */
typedef void* EGLDisplay; typedef void* EGLConfig; typedef void* EGLContext; typedef void* EGLSurface;
typedef int EGLint; typedef unsigned int EGLBoolean; typedef unsigned int EGLenum;
typedef unsigned int GLuint; typedef unsigned int GLenum; typedef int GLint; typedef int GLsizei;
typedef char GLchar;

extern void* eglGetProcAddress(const char*);
extern EGLDisplay eglGetDisplay(void*);
extern EGLBoolean eglInitialize(EGLDisplay, EGLint*, EGLint*);
extern EGLBoolean eglChooseConfig(EGLDisplay, const EGLint*, EGLConfig*, EGLint, EGLint*);
extern EGLBoolean eglBindAPI(EGLenum);
extern EGLContext eglCreateContext(EGLDisplay, EGLConfig, EGLContext, const EGLint*);
extern EGLSurface eglCreatePbufferSurface(EGLDisplay, EGLConfig, const EGLint*);
extern EGLBoolean eglMakeCurrent(EGLDisplay, EGLSurface, EGLSurface, EGLContext);
extern int eglGetError(void);
extern unsigned char* glGetString(unsigned int);
extern GLuint glCreateShader(GLenum);
extern void glShaderSource(GLuint, GLsizei, const GLchar* const*, const GLint*);
extern void glCompileShader(GLuint);
extern void glGetShaderiv(GLuint, GLenum, GLint*);
extern void glGetShaderInfoLog(GLuint, GLsizei, GLsizei*, GLchar*);
extern GLuint glCreateProgram(void);
extern void glAttachShader(GLuint, GLuint);
extern void glLinkProgram(GLuint);
extern void glGetProgramiv(GLuint, GLenum, GLint*);
extern void glGetProgramInfoLog(GLuint, GLsizei, GLsizei*, GLchar*);
extern void glDeleteShader(GLuint);
extern void glDeleteProgram(GLuint);

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

typedef EGLDisplay (*PFNGPD)(EGLenum, void*, const EGLint*);

static char* slurp(const char* p, long* len) {
    FILE* f = fopen(p, "rb");
    if (!f) { printf("cannot open %s\n", p); exit(2); }
    fseek(f, 0, SEEK_END); long n = ftell(f); fseek(f, 0, SEEK_SET);
    char* b = malloc(n + 1); if (fread(b, 1, n, f) != (size_t)n) { printf("short read\n"); exit(2); }
    b[n] = 0; fclose(f); if (len) *len = n; return b;
}

int main(int argc, char** argv) {
    if (argc < 2) { printf("usage: glcheck manifest.txt\n"); return 2; }
    PFNGPD gpd = (PFNGPD)eglGetProcAddress("eglGetPlatformDisplayEXT");
    EGLDisplay d = gpd ? gpd(0x31DD, 0, 0) : eglGetDisplay(0);
    EGLint ma, mi;
    if (!eglInitialize(d, &ma, &mi)) { printf("EGL init failed\n"); return 2; }
    EGLint cfga[] = {0x3033, 0x0001, 0x3040, 0x0040, 0x3024, 8, 0x3023, 8, 0x3022, 8,
                     0x3021, 8, 0x3025, 24, 0x3038};
    EGLConfig cfg; EGLint n = 0;
    if (!eglChooseConfig(d, cfga, &cfg, 1, &n) || n < 1) { printf("no EGL config\n"); return 2; }
    eglBindAPI(0x30A0);
    EGLint ca[] = {0x3098, 3, 0x30FB, 0, 0x3038};
    EGLContext c = eglCreateContext(d, cfg, 0, ca);
    EGLint pa[] = {0x3057, 256, 0x3056, 256, 0x3038};
    EGLSurface s = eglCreatePbufferSurface(d, cfg, pa);
    if (!c || !s || !eglMakeCurrent(d, s, s, c)) { printf("context failed\n"); return 2; }
    printf("GLES: %s | %s | %s\n\n", glGetString(0x1F02), glGetString(0x1F01), glGetString(0x8B8C));

    FILE* man = fopen(argv[1], "r");
    if (!man) { printf("no manifest\n"); return 2; }
    char vs[256], fs[256];
    int okCnt = 0, badCnt = 0;
    while (fscanf(man, "%255s %255s", vs, fs) == 2) {
        long l1, l2;
        char* src1 = slurp(vs, &l1);
        char* src2 = slurp(fs, &l2);
        GLuint sh1 = glCreateShader(0x8B31), sh2 = glCreateShader(0x8B30);   /* VERTEX, FRAGMENT */
        const char* p1 = src1; const char* p2 = src2;
        glShaderSource(sh1, 1, &p1, NULL);
        glShaderSource(sh2, 1, &p2, NULL);
        glCompileShader(sh1); glCompileShader(sh2);
        GLint st1 = 0, st2 = 0;
        glGetShaderiv(sh1, 0x8B81, &st1);   /* COMPILE_STATUS */
        glGetShaderiv(sh2, 0x8B81, &st2);
        char log1[8192] = {0}, log2[8192] = {0};
        GLsizei sl = 0;
        glGetShaderInfoLog(sh1, sizeof log1, &sl, log1);
        glGetShaderInfoLog(sh2, sizeof log2, &sl, log2);
        int linkOk = 0;
        char log3[8192] = {0};
        if (st1 && st2) {
            GLuint pr = glCreateProgram();
            glAttachShader(pr, sh1); glAttachShader(pr, sh2);
            glLinkProgram(pr);
            GLint ls = 0;
            glGetProgramiv(pr, 0x8B82, &ls);    /* LINK_STATUS */
            glGetProgramInfoLog(pr, sizeof log3, &sl, log3);
            linkOk = ls != 0;
            glDeleteProgram(pr);
        }
        int good = st1 && st2 && linkOk;
        printf("%-8s %-14s %-14s vs=%s fs=%s link=%s\n",
               good ? "PASS" : "FAIL", vs, fs, st1 ? "ok" : "ERR", st2 ? "ok" : "ERR",
               linkOk ? "ok" : "ERR");
        if (log1[0]) printf("   vs: %s\n", log1);
        if (log2[0]) printf("   fs: %s\n", log2);
        if (log3[0]) printf("   link: %s\n", log3);
        if (good) okCnt++; else badCnt++;
        glDeleteShader(sh1); glDeleteShader(sh2);
        free(src1); free(src2);
    }
    fclose(man);
    printf("\nPASS=%d  FAIL=%d\n", okCnt, badCnt);
    return badCnt == 0 ? 0 : 1;
}
