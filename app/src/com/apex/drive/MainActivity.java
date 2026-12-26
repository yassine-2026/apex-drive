package com.apex.drive;

import android.app.Activity;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

public class MainActivity extends Activity implements Choreographer.FrameCallback {

    GLSurfaceView gl;
    HudView hud;
    final Game game = new Game();
    AudioEngine audio;
    boolean paused = false;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // حفظ/تحميل حقيقي على القرص الداخلي للتطبيق
        Save.dir = getFilesDir();
        Save.load(game);
        audio = new AudioEngine();
        audio.setAssets(getAssets());
        game.audio = audio;

        gl = new GLSurfaceView(this);
        gl.setEGLContextClientVersion(3);
        final Renderer rend = new Renderer(game, game.track);
        rend.assets = getAssets();
        game.renderer = rend;
        gl.setEGLConfigChooser(8, 8, 8, 8, 16, 0);
        gl.setRenderer(rend);
        gl.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
        gl.setPreserveEGLContextOnPause(true);

        FrameLayout root = new FrameLayout(this);
        root.addView(gl, new FrameLayout.LayoutParams(-1, -1));
        hud = new HudView(this, game);
        root.addView(hud, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        hideSystemUi();
        // مراقب المقاس: يزوّد المُصيّر بمقاس العرض الحقيقي في كل إطار
        gl.post(new Runnable() {
            @Override public void run() {
                rend.requestedW = gl.getWidth();
                rend.requestedH = gl.getHeight();
                gl.postDelayed(this, 250);
            }
        });
    }

    void hideSystemUi() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    @Override public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) hideSystemUi();
    }

    @Override protected void onResume() {
        super.onResume();
        paused = false;
        gl.onResume();
        if (audio != null) { audio.start(); audio.resume(); }
        game.lastNanos = 0;
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override protected void onPause() {
        paused = true;
        Save.save(game);
        Choreographer.getInstance().removeFrameCallback(this);
        gl.onPause();
        if (audio != null) audio.pause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (audio != null) audio.stop();
        super.onDestroy();
    }

    // الواجهة (Canvas) تُحدَّث 45 مرة/ثانية بدل 60 — يحرّر وقت المعالج لرسم المشهد
    static final long HUD_PERIOD_NS = 1_000_000_000L / 45L;
    long hudLastNs = 0;

    @Override public void doFrame(long ns) {
        if (paused) return;
        showErrorIfAny();
        if (ns - hudLastNs >= HUD_PERIOD_NS) {
            hudLastNs = ns;
            hud.invalidate();
        }
        Choreographer.getInstance().postFrameCallback(this);
    }

    /** إن حدث خطأ في المحرك نعرضه على الشاشة (قابل للتحديد) ونحفظه في ملف بدل الإسقاط الصامت. */
    TextView errView = null;
    void showErrorIfAny() {
        String msg = Renderer.fatalMsg;
        if (msg == null || errView != null) return;
        errView = new TextView(this);
        errView.setText("خطأ في محرك الرسم:\n\n" + msg);
        errView.setTextColor(0xFFFFDDDD);
        errView.setBackgroundColor(0xE6000000);
        errView.setTextSize(11f);
        errView.setPadding(28, 90, 28, 28);
        errView.setTextIsSelectable(true);
        ViewGroup root = (ViewGroup) gl.getParent();
        if (root != null) root.addView(errView, new FrameLayout.LayoutParams(-1, -1));
        try {
            java.io.File f = new java.io.File(getFilesDir(), "crash.txt");
            java.io.FileWriter w = new java.io.FileWriter(f, false);
            w.write(msg);
            w.close();
            android.util.Log.e("APEX-DRIVE", "crash.txt -> " + f.getAbsolutePath());
        } catch (Throwable ignored) { }
    }
}
