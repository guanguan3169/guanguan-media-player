package xyz.doikki.videoplayer.mpv;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.os.Build;
import android.view.Surface;
import android.view.SurfaceHolder;

import java.util.Map;

import xyz.doikki.videoplayer.player.AbstractPlayer;

/**
 * MPV 内核（个人版）：libmpv.so 取自道长 dsplayer-plugin 的 mpv 插件包，
 * JNI 桥在 app-mobile 的 mpv_bridge.cpp，运行时 dlopen 加载。
 * 只有 arm64-v8a 有 libmpv，32 位设备上 isAvailable() 为 false。
 */
public class MpvPlayer extends AbstractPlayer {
    private static boolean bridgeLoaded;
    private static boolean bridgeFailed;

    static {
        try {
            System.loadLibrary("mpv_bridge");
            bridgeLoaded = true;
        } catch (Throwable t) {
            bridgeFailed = true;
        }
    }

    public static boolean isAvailable() {
        if (bridgeFailed || !bridgeLoaded) return false;
        for (String abi : Build.SUPPORTED_ABIS) {
            if ("arm64-v8a".equals(abi)) return nativeAvailable();
        }
        return false;
    }

    private long handle;
    private String dataSource;
    private Map<String, String> headers;
    private Surface surface;
    private volatile boolean released;
    private volatile boolean prepared;
    private volatile boolean completed;
    private volatile boolean buffering;
    private volatile int videoWidth;
    private volatile int videoHeight;
    private Thread pollThread;
    private float speed = 1f;
    private boolean looping;

    public MpvPlayer(Context context) {
    }

    @Override
    public void initPlayer() {
        if (handle != 0) return;
        handle = nativeCreate(surface);
        if (handle == 0 && mPlayerEventListener != null) mPlayerEventListener.onError();
    }

    @Override
    public void setDataSource(String path, Map<String, String> headers) {
        this.dataSource = path;
        this.headers = headers;
    }

    @Override
    public void setDataSource(AssetFileDescriptor fd) {
        // MPV 内核不支持 asset 数据源
        if (mPlayerEventListener != null) mPlayerEventListener.onError();
    }

    @Override
    public void prepareAsync() {
        if (handle == 0) initPlayer();
        if (handle == 0 || dataSource == null) {
            if (mPlayerEventListener != null) mPlayerEventListener.onError();
            return;
        }
        prepared = false;
        completed = false;
        StringBuilder headerFields = new StringBuilder();
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) continue;
                if ("User-Agent".equalsIgnoreCase(e.getKey())) {
                    nativeSetOption(handle, "user-agent", e.getValue());
                } else {
                    if (headerFields.length() > 0) headerFields.append(',');
                    headerFields.append(e.getKey()).append(": ").append(e.getValue().replace(",", "\\,"));
                }
            }
        }
        if (headerFields.length() > 0) nativeSetOption(handle, "http-header-fields", headerFields.toString());
        nativeSetOption(handle, "loop-file", looping ? "inf" : "no");
        if (!nativeLoad(handle, dataSource)) {
            if (mPlayerEventListener != null) mPlayerEventListener.onError();
            return;
        }
        startPolling();
    }

    private void startPolling() {
        if (pollThread != null && pollThread.isAlive()) return;
        pollThread = new Thread(() -> {
            while (!released && handle != 0) {
                try { Thread.sleep(250); } catch (InterruptedException e) { return; }
                if (released || handle == 0) return;
                int w = (int) nativeGetPropertyDouble(handle, "dwidth");
                int h = (int) nativeGetPropertyDouble(handle, "dheight");
                if (w > 0 && h > 0 && (w != videoWidth || h != videoHeight)) {
                    videoWidth = w; videoHeight = h;
                    if (mPlayerEventListener != null) mPlayerEventListener.onVideoSizeChanged(w, h);
                }
                boolean cache = nativeGetPropertyFlag(handle, "paused-for-cache");
                if (cache != buffering) {
                    buffering = cache;
                    if (mPlayerEventListener != null) {
                        mPlayerEventListener.onInfo(cache ? MEDIA_INFO_BUFFERING_START : MEDIA_INFO_BUFFERING_END, 0);
                    }
                }
                if (!prepared) {
                    double dur = nativeGetPropertyDouble(handle, "duration");
                    boolean idle = nativeGetPropertyFlag(handle, "core-idle");
                    if (dur > 0 || (w > 0 && !idle)) {
                        prepared = true;
                        long start = getStartPosition();
                        if (start > 0 && !isStartPositionApplied()) {
                            nativeSeek(handle, start / 1000.0);
                            markStartPositionApplied();
                        }
                        if (mPlayerEventListener != null) {
                            mPlayerEventListener.onPrepared();
                            mPlayerEventListener.onInfo(MEDIA_INFO_RENDERING_START, 0);
                        }
                    }
                }
                if (prepared && !completed && nativeGetPropertyFlag(handle, "eof-reached")) {
                    completed = true;
                    if (mPlayerEventListener != null) mPlayerEventListener.onCompletion();
                }
            }
        }, "mpv-poll");
        pollThread.setDaemon(true);
        pollThread.start();
    }

    @Override public void start() { if (handle != 0) nativeSetPause(handle, false); }
    @Override public void pause() { if (handle != 0) nativeSetPause(handle, true); }
    @Override public void stop() { if (handle != 0) nativeStop(handle); }

    @Override
    public void reset() {
        stop();
        prepared = false;
        completed = false;
        dataSource = null;
    }

    @Override
    public boolean isPlaying() {
        return handle != 0 && prepared && !nativeGetPropertyFlag(handle, "pause")
                && !nativeGetPropertyFlag(handle, "eof-reached");
    }

    @Override public void seekTo(long time) { if (handle != 0) nativeSeek(handle, time / 1000.0); }

    @Override
    public void release() {
        released = true;
        if (pollThread != null) pollThread.interrupt();
        if (handle != 0) { nativeDestroy(handle); handle = 0; }
    }

    @Override
    public long getCurrentPosition() {
        if (handle == 0) return 0;
        double pos = nativeGetPropertyDouble(handle, "time-pos");
        return pos > 0 ? (long) (pos * 1000) : 0;
    }

    @Override
    public long getDuration() {
        if (handle == 0) return 0;
        double dur = nativeGetPropertyDouble(handle, "duration");
        return dur > 0 ? (long) (dur * 1000) : 0;
    }

    @Override
    public int getBufferedPercentage() {
        if (handle == 0) return 0;
        double pct = nativeGetPropertyDouble(handle, "cache-buffering-state");
        if (pct < 0) pct = nativeGetPropertyDouble(handle, "percent-pos");
        return (int) Math.max(0, Math.min(100, pct));
    }

    @Override
    public void setSurface(Surface surface) {
        this.surface = surface;
        if (handle != 0) nativeSetSurface(handle, surface);
    }

    @Override
    public void setDisplay(SurfaceHolder holder) {
        setSurface(holder != null ? holder.getSurface() : null);
    }

    @Override
    public void setVolume(float v1, float v2) {
        if (handle != 0) nativeSetOption(handle, "volume", String.valueOf(Math.max(v1, v2) * 100f));
    }

    @Override public void setLooping(boolean isLooping) { this.looping = isLooping; }
    @Override public void setOptions() { }

    @Override
    public void setSpeed(float speed) {
        this.speed = speed;
        if (handle != 0) nativeSetOption(handle, "speed", String.valueOf(speed));
    }

    /** 诊断信息：vo/hwdec/尺寸/wid 绑定状态，进诊断报告方便截图反馈 */
    public String describePlayerMeta() {
        if (handle == 0) return "MPV 未初始化";
        StringBuilder sb = new StringBuilder();
        sb.append("vo=").append(nativeGetPropertyString(handle, "current-vo"));
        sb.append(", hwdec=").append(nativeGetPropertyString(handle, "hwdec-current"));
        sb.append(", codec=").append(nativeGetPropertyString(handle, "video-codec"));
        sb.append(", size=").append(videoWidth).append('x').append(videoHeight);
        sb.append(", surface=").append(surface != null && surface.isValid() ? "已绑定" : "未绑定");
        sb.append(", ao=").append(nativeGetPropertyString(handle, "current-ao"));
        return sb.toString();
    }

    @Override public float getSpeed() { return speed; }
    @Override public long getTcpSpeed() { return 0; }

    private static native boolean nativeAvailable();
    private native long nativeCreate(Surface surface);
    private native String nativeGetPropertyString(long handle, String name);
    private native void nativeDestroy(long handle);
    private native boolean nativeLoad(long handle, String url);
    private native void nativeStop(long handle);
    private native void nativeSetPause(long handle, boolean pause);
    private native void nativeSeek(long handle, double seconds);
    private native void nativeSetSurface(long handle, Surface surface);
    private native void nativeSetOption(long handle, String name, String value);
    private native double nativeGetPropertyDouble(long handle, String name);
    private native boolean nativeGetPropertyFlag(long handle, String name);
}
