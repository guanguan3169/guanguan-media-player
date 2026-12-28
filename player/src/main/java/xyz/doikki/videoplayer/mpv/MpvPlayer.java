package xyz.doikki.videoplayer.mpv;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import android.view.SurfaceHolder;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

import dev.jdtech.mpv.MPVLib;
import xyz.doikki.videoplayer.player.AbstractPlayer;

/**
 * MPV 内核（个人版）：dev.jdtech.mpv:libmpv 0.4.1（mpv-android 官方系，Marco 同款）。
 * 本地 AAR 为改名版：其 libplayer.so 与 IJK 的 libplayer.so 同名、ffmpeg 库与
 * Media3 的同名不同版本，故改名为 libmlayer/libmv* 并同步 DT_NEEDED/SONAME。
 * 对接规矩照 Marco：init 前 vo=null，attachSurface 后才切 vo，detach 前先 vo=null。
 * MPVLib 是静态单例，同一时刻只允许一个实例，全部操作走主线程。
 */
public class MpvPlayer extends AbstractPlayer {
    private static MpvPlayer activeInstance;
    private static volatile Boolean available;

    public static boolean isAvailable() {
        Boolean cached = available;
        if (cached != null) return cached;
        synchronized (MpvPlayer.class) {
            if (available == null) {
                try {
                    Class.forName("dev.jdtech.mpv.MPVLib");
                    available = Boolean.TRUE;
                } catch (Throwable t) {
                    available = Boolean.FALSE;
                }
            }
            return available;
        }
    }

    private final Context appContext;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean nativeCreated;
    private boolean initialized;
    private boolean surfaceAttached;
    private Surface attachedSurface;
    private Surface pendingSurface;
    private int lastSurfaceWidth;
    private int lastSurfaceHeight;
    private int renderMode;
    private long voMissingSince;
    private volatile boolean everPlayed;
    private long lastSeenPosition;
    private String dataSource;
    private Map<String, String> headers;
    private volatile boolean released;
    private volatile boolean prepared;
    private volatile boolean completed;
    private volatile boolean buffering;
    private volatile boolean errorReported;
    private volatile int videoWidth;
    private volatile int videoHeight;
    private Thread pollThread;
    private float speed = 1f;
    private boolean looping;

    private final MPVLib.EventObserver observer = new MPVLib.EventObserver() {
        @Override public void eventProperty(String property) { }
        @Override public void eventProperty(String property, long value) {
            if (released) return;
            if ("dwidth".equals(property)) videoWidth = (int) Math.max(0, value);
            else if ("dheight".equals(property)) videoHeight = (int) Math.max(0, value);
            if (videoWidth > 0 && videoHeight > 0 && mPlayerEventListener != null) {
                mPlayerEventListener.onVideoSizeChanged(videoWidth, videoHeight);
            }
        }
        @Override public void eventProperty(String property, double value) { }
        @Override public void eventProperty(String property, boolean value) { }
        @Override public void eventProperty(String property, String value) { }
        @Override public void event(int eventId) {
            if (released) return;
            if (eventId == MPVLib.MPV_EVENT_FILE_LOADED) {
                main.post(() -> {
                    if (released || prepared) return;
                    prepared = true;
                    long start = getStartPosition();
                    if (start > 0 && !isStartPositionApplied()) {
                        MPVLib.command(new String[]{"seek", String.valueOf(start / 1000.0), "absolute"});
                        markStartPositionApplied();
                    }
                    if (mPlayerEventListener != null) {
                        mPlayerEventListener.onPrepared();
                        mPlayerEventListener.onInfo(MEDIA_INFO_RENDERING_START, 0);
                    }
                });
            } else if (eventId == MPVLib.MPV_EVENT_END_FILE) {
                main.post(() -> {
                    if (released) return;
                    if (prepared && isEof()) {
                        if (!completed) {
                            completed = true;
                            if (mPlayerEventListener != null) mPlayerEventListener.onCompletion();
                        }
                    } else if (!errorReported) {
                        errorReported = true;
                        if (mPlayerEventListener != null) mPlayerEventListener.onError();
                    }
                });
            }
        }
    };

    private boolean isEof() {
        try {
            Boolean eof = MPVLib.getPropertyBoolean("eof-reached");
            return eof != null && eof;
        } catch (Throwable t) { return false; }
    }

    public MpvPlayer(Context context) {
        appContext = context != null ? context.getApplicationContext() : null;
        installCrashLogger();
        loadCrashBridge();
    }

    private static volatile boolean crashBridgeLoaded;
    /** 崩溃信号落盘桥（只剩信号处理，不再做 MPV 对接）。 */
    private void loadCrashBridge() {
        if (appContext == null) return;
        try {
            if (!crashBridgeLoaded) {
                System.loadLibrary("mpv_bridge");
                crashBridgeLoaded = true;
            }
            nativeSetCrashLogPath(new File(appContext.getFilesDir(), "mpv-crash.log").getAbsolutePath());
        } catch (Throwable ignored) { }
    }

    private static volatile boolean crashLoggerInstalled;
    private void installCrashLogger() {
        if (crashLoggerInstalled || appContext == null) return;
        crashLoggerInstalled = true;
        Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                try (FileWriter fw = new FileWriter(new File(appContext.getFilesDir(), "mpv-crash.log"), true)) {
                    fw.write(System.currentTimeMillis() + " thread=" + t.getName() + "\n" + sw + "\n");
                }
            } catch (Throwable ignored) { }
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    private <T> T onMain(Callable<T> work) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            try { return work.call(); }
            catch (RuntimeException e) { throw e; }
            catch (Exception e) { throw new IllegalStateException(e); }
        }
        FutureTask<T> task = new FutureTask<>(work);
        if (!main.post(task)) throw new IllegalStateException("Main looper unavailable");
        try { return task.get(); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    private String configuredVo() {
        return renderMode == 1 ? "gpu" : "gpu-next";
    }
    private String configuredHwdec() {
        return renderMode == 0 ? "mediacodec,mediacodec-copy" : "no";
    }

    @Override
    public void initPlayer() {
        onMain(() -> {
            if (initialized || released) return null;
            if (activeInstance != null && activeInstance != this) activeInstance.releaseInternal();
            activeInstance = this;
            createNative();
            return null;
        });
        if (!initialized && mPlayerEventListener != null) mPlayerEventListener.onError();
    }

    private void createNative() {
        try {
            // marker 在 create 之前写：初始化阶段崩溃也能被下次启动识别并回退 EXO
            if (appContext != null) {
                try { new FileWriter(new File(appContext.getFilesDir(), "mpv-running.marker")).close(); } catch (Throwable ignored) { }
            }
            MPVLib.create(appContext);
            nativeCreated = true;
            // Surface 附着前启用 gpu/gpu-next（wid=0）会在部分驱动 EGL abort，先 vo=null
            MPVLib.setOptionString("vo", "null");
            MPVLib.setOptionString("gpu-context", "android");
            MPVLib.setOptionString("opengl-es", "yes");
            MPVLib.setOptionString("ao", "audiotrack,opensles");
            MPVLib.setOptionString("hwdec", configuredHwdec());
            MPVLib.setOptionString("hwdec-codecs", "all");
            MPVLib.setOptionString("tls-verify", "no");
            MPVLib.setOptionString("cache", "yes");
            MPVLib.setOptionString("idle", "yes");
            MPVLib.setOptionString("force-window", "no");
            MPVLib.setOptionString("ytdl", "no");
            MPVLib.setOptionString("save-position-on-quit", "no");
            MPVLib.setOptionString("msg-level", "all=info"); // 定版：去掉实验期 vo/vd 详细日志，崩溃尾巴仍保留 info 级
            MPVLib.init();
            initialized = true;
            wasInitialized = true;
            MPVLib.addObserver(observer);
            MPVLib.observeProperty("dwidth", MPVLib.MPV_FORMAT_INT64);
            MPVLib.observeProperty("dheight", MPVLib.MPV_FORMAT_INT64);
            updateCrashContext();
            if (pendingSurface != null) attachSurfaceInternal(pendingSurface);
        } catch (Throwable t) {
            releaseInternal();
        }
    }

    private void updateCrashContext() {
        if (!crashBridgeLoaded) return;
        try {
            nativeSetCrashContext("mode=" + renderMode + " vo=" + configuredVo()
                    + " hwdec=" + configuredHwdec() + " lib=jdtech-0.4.1\n");
        } catch (Throwable ignored) { }
    }

    private void attachSurfaceInternal(Surface surface) {
        if (!initialized || surface == null || !surface.isValid()) return;
        if (surfaceAttached && attachedSurface == surface) return;
        if (surfaceAttached) {
            MPVLib.setPropertyString("vo", "null");
            MPVLib.detachSurface();
            surfaceAttached = false;
            attachedSurface = null;
        }
        MPVLib.attachSurface(surface);
        attachedSurface = surface;
        surfaceAttached = true;
        // Marco 同款：attach 后、切 vo 前告知 surface 尺寸；不给的话 MPV 按
        // attach 时的旧尺寸（竖屏小窗）渲染，全屏后画面很小居中。
        if (lastSurfaceWidth > 0 && lastSurfaceHeight > 0) {
            MPVLib.setPropertyString("android-surface-size",
                    lastSurfaceWidth + "x" + lastSurfaceHeight);
        }
        MPVLib.setPropertyString("vo", configuredVo());
    }

    @Override
    public void setDataSource(String path, Map<String, String> headers) {
        this.dataSource = path;
        this.headers = headers;
    }

    @Override
    public void setDataSource(AssetFileDescriptor fd) {
        if (mPlayerEventListener != null) mPlayerEventListener.onError();
    }

    @Override
    public void prepareAsync() {
        onMain(() -> {
            if (released) return null;
            if (!initialized) {
                if (activeInstance != null && activeInstance != this) activeInstance.releaseInternal();
                activeInstance = this;
                createNative();
            }
            if (!initialized || dataSource == null) {
                if (mPlayerEventListener != null) mPlayerEventListener.onError();
                return null;
            }
            prepared = false;
            completed = false;
            errorReported = false;
            voMissingSince = 0;
            everPlayed = false;
            lastSeenPosition = 0;
            applyHeaders();
            MPVLib.setPropertyString("loop-file", looping ? "inf" : "no");
            MPVLib.setPropertyDouble("speed", (double) speed);
            MPVLib.command(new String[]{"loadfile", dataSource, "replace"});
            startPolling();
            return null;
        });
    }

    private void startPolling() {
        if (pollThread != null && pollThread.isAlive()) return;
        pollThread = new Thread(() -> {
            while (!released) {
                try { Thread.sleep(250); } catch (InterruptedException e) { return; }
                if (released) return;
                main.post(() -> {
                    if (released || !initialized) return;
                    try {
                        Boolean cache = MPVLib.getPropertyBoolean("paused-for-cache");
                        boolean c = cache != null && cache;
                        if (c != buffering) {
                            buffering = c;
                            if (mPlayerEventListener != null) {
                                mPlayerEventListener.onInfo(c ? MEDIA_INFO_BUFFERING_START : MEDIA_INFO_BUFFERING_END, 0);
                            }
                        }
                        // 已出画面/进度在走 = 播放正常，永久禁用降级重建（误触发会销毁重建崩溃）
                        long posNow = getCurrentPosition();
                        if (videoWidth > 0 && videoHeight > 0) everPlayed = true;
                        if (posNow > 0 && lastSeenPosition > 0 && posNow != lastSeenPosition) everPlayed = true;
                        if (posNow > 0) lastSeenPosition = posNow;
                        // 渲染降级：仅从未出帧时，current-vo 持续为空超 3 秒才重建下一档
                        if (prepared && !everPlayed && surfaceAttached && !errorReported && renderMode < 2) {
                            String vo = MPVLib.getPropertyString("current-vo");
                            if (vo == null || vo.isEmpty()) {
                                if (voMissingSince == 0) voMissingSince = System.currentTimeMillis();
                                else if (System.currentTimeMillis() - voMissingSince > 3000) {
                                    voMissingSince = 0;
                                    fallbackRenderMode();
                                }
                            } else voMissingSince = 0;
                        }
                    } catch (Throwable ignored) { }
                });
            }
        }, "mpv-poll");
        pollThread.setDaemon(true);
        pollThread.start();
    }

    private void applyHeaders() {
        StringBuilder headerFields = new StringBuilder();
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) continue;
                if ("User-Agent".equalsIgnoreCase(e.getKey())) {
                    MPVLib.setPropertyString("user-agent", e.getValue());
                } else {
                    if (headerFields.length() > 0) headerFields.append(',');
                    headerFields.append(e.getKey()).append(": ").append(e.getValue().replace(",", "\\,"));
                }
            }
        }
        MPVLib.setPropertyString("http-header-fields", headerFields.toString());
    }

    // 降级档位（定版）：0=gpu-next+硬解 1=gpu+软解 2=gpu-next+软解，仅从未出帧时触发
    private void fallbackRenderMode() {
        long pos = getCurrentPosition();
        boolean wasPaused = false;
        try {
            Boolean p = MPVLib.getPropertyBoolean("pause");
            wasPaused = p != null && p;
        } catch (Throwable ignored) { }
        destroyNative();
        renderMode++;
        prepared = false;
        completed = false;
        videoWidth = 0; videoHeight = 0;
        createNative();
        if (!initialized || dataSource == null) {
            if (mPlayerEventListener != null) mPlayerEventListener.onError();
            return;
        }
        applyHeaders(); // 降级重建后恢复 headers，否则带鉴权头的源重建后打不开
        MPVLib.setPropertyString("loop-file", looping ? "inf" : "no");
        MPVLib.setPropertyDouble("speed", (double) speed);
        MPVLib.command(new String[]{"loadfile", dataSource, "replace"});
        if (pos > 0) MPVLib.command(new String[]{"seek", String.valueOf(pos / 1000.0), "absolute"});
        if (wasPaused) MPVLib.setPropertyBoolean("pause", Boolean.TRUE);
    }

    private void destroyNative() {
        if (initialized) {
            initialized = false;
            try { MPVLib.removeObserver(observer); } catch (Throwable ignored) { }
            try { MPVLib.setPropertyBoolean("pause", Boolean.TRUE); } catch (Throwable ignored) { }
            try { MPVLib.command(new String[]{"stop"}); } catch (Throwable ignored) { }
            if (surfaceAttached) {
                surfaceAttached = false;
                attachedSurface = null;
                try { MPVLib.setPropertyString("vo", "null"); } catch (Throwable ignored) { }
                try { MPVLib.detachSurface(); } catch (Throwable ignored) { }
            }
        }
        // destroy() 只能在 init() 后调用，未 init 时 libplayer 会 abort（Marco 注释）
        if (nativeCreated) {
            nativeCreated = false;
            // 只有真正 init 过才 destroy，未 init 时 destroy 会 abort
            if (wasInitialized) {
                try { MPVLib.destroy(); } catch (Throwable ignored) { }
            }
            wasInitialized = false;
        }
    }
    private boolean wasInitialized;

    @Override public void start() {
        onMain(() -> {
            if (initialized && !released) MPVLib.setPropertyBoolean("pause", Boolean.FALSE);
            return null;
        });
    }
    @Override public void pause() {
        onMain(() -> {
            if (initialized && !released) MPVLib.setPropertyBoolean("pause", Boolean.TRUE);
            return null;
        });
    }
    @Override public void stop() {
        onMain(() -> {
            if (initialized && !released) MPVLib.command(new String[]{"stop"});
            return null;
        });
    }

    @Override
    public void reset() {
        stop();
        prepared = false;
        completed = false;
        dataSource = null;
    }

    @Override
    public boolean isPlaying() {
        if (!initialized || released || !prepared) return false;
        try {
            Boolean p = MPVLib.getPropertyBoolean("pause");
            return (p == null || !p) && !isEof();
        } catch (Throwable t) { return false; }
    }

    @Override public void seekTo(long time) {
        onMain(() -> {
            if (initialized && !released) {
                MPVLib.command(new String[]{"seek", String.valueOf(time / 1000.0), "absolute"});
            }
            return null;
        });
    }

    @Override
    public void release() {
        onMain(() -> { releaseInternal(); return null; });
    }

    private void releaseInternal() {
        if (released) return;
        released = true;
        if (pollThread != null) pollThread.interrupt();
        destroyNative();
        if (activeInstance == this) activeInstance = null;
        if (appContext != null) {
            try { new File(appContext.getFilesDir(), "mpv-running.marker").delete(); } catch (Throwable ignored) { }
        }
    }

    @Override
    public long getCurrentPosition() {
        if (!initialized || released) return 0;
        try {
            Double pos = MPVLib.getPropertyDouble("time-pos");
            return pos != null && pos > 0 ? (long) (pos * 1000) : 0;
        } catch (Throwable t) { return 0; }
    }

    @Override
    public long getDuration() {
        if (!initialized || released) return 0;
        try {
            Double dur = MPVLib.getPropertyDouble("duration");
            return dur != null && dur > 0 ? (long) (dur * 1000) : 0;
        } catch (Throwable t) { return 0; }
    }

    @Override
    public int getBufferedPercentage() {
        if (!initialized || released) return 0;
        try {
            Double pct = MPVLib.getPropertyDouble("cache-buffering-state");
            if (pct == null || pct < 0) pct = MPVLib.getPropertyDouble("percent-pos");
            return pct == null ? 0 : (int) Math.max(0, Math.min(100, pct));
        } catch (Throwable t) { return 0; }
    }

    @Override
    public void setSurface(Surface surface) {
        pendingSurface = surface;
        onMain(() -> {
            if (released) return null;
            if (surface != null && surface.isValid()) {
                attachSurfaceInternal(surface);
            } else if (surfaceAttached) {
                MPVLib.setPropertyString("vo", "null");
                MPVLib.detachSurface();
                surfaceAttached = false;
                attachedSurface = null;
            }
            return null;
        });
    }

    @Override
    public void setDisplay(SurfaceHolder holder) {
        setSurface(holder != null ? holder.getSurface() : null);
    }

    @Override
    public void setSurfaceSize(int width, int height) {
        if (width <= 0 || height <= 0) return;
        onMain(() -> {
            if (lastSurfaceWidth == width && lastSurfaceHeight == height) return null;
            lastSurfaceWidth = width;
            lastSurfaceHeight = height;
            if (!released && initialized) {
                MPVLib.setPropertyString("android-surface-size", width + "x" + height);
            }
            return null;
        });
    }

    @Override
    public void setVolume(float v1, float v2) {
        onMain(() -> {
            if (initialized && !released) {
                MPVLib.setPropertyInt("volume", (int) (Math.max(v1, v2) * 100f));
            }
            return null;
        });
    }

    @Override public void setLooping(boolean isLooping) { this.looping = isLooping; }
    @Override public void setOptions() { }

    @Override
    public void setSpeed(float speed) {
        this.speed = speed;
        onMain(() -> {
            if (initialized && !released) MPVLib.setPropertyDouble("speed", (double) speed);
            return null;
        });
    }

    /** 诊断信息：vo/hwdec/尺寸/surface 状态，进诊断报告方便截图反馈 */
    public String describePlayerMeta() {
        StringBuilder sb = new StringBuilder();
        if (!initialized) {
            sb.append("MPV 未初始化, mode=").append(renderMode);
        } else {
            try {
                sb.append("vo=").append(MPVLib.getPropertyString("current-vo"));
                sb.append(", hwdec=").append(MPVLib.getPropertyString("hwdec-current"));
                sb.append(", codec=").append(MPVLib.getPropertyString("video-codec"));
                sb.append(", size=").append(videoWidth).append('x').append(videoHeight);
                sb.append(", surface=").append(surfaceAttached ? "已绑定" : "未绑定");
                sb.append(", ao=").append(MPVLib.getPropertyString("current-ao"));
                sb.append(", mode=").append(renderMode);
                sb.append(", vid=").append(MPVLib.getPropertyString("vid"));
                sb.append(", lib=jdtech-0.4.1");
            } catch (Throwable t) {
                sb.append("MPV 诊断读取失败: ").append(t);
            }
        }
        if (appContext != null) {
            try {
                File f = new File(appContext.getFilesDir(), "mpv-crash.log");
                if (f.isFile() && f.length() > 0) {
                    byte[] buf = new byte[(int) Math.min(f.length(), 4096)];
                    try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                        in.skip(Math.max(0, f.length() - buf.length));
                        int n = in.read(buf);
                        if (n > 0) sb.append("\n【崩溃日志】\n").append(new String(buf, 0, n));
                    }
                }
            } catch (Throwable ignored) { }
        }
        return sb.toString();
    }

    @Override public float getSpeed() { return speed; }
    @Override public long getTcpSpeed() { return 0; }

    private static native void nativeSetCrashLogPath(String path);
    private static native void nativeSetCrashContext(String context);
}
