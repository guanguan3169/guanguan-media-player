package com.github.tvbox.osc.api;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.collection.ArrayMap;

import com.github.catvod.net.OkHttp;
import com.github.tvbox.osc.bean.DanmuSearchResult;
import com.github.tvbox.osc.util.DanmuHelper;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.LOG;
import com.github.catvod.crawler.js.Trans;
import com.orhanobut.hawk.Hawk;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Response;

public class DanmakuApi {
    private static final String TAG = DanmakuApi.class.getSimpleName();
    // personal.42: 6 秒太短——newbox 自带两条自定义接口实测响应 9.5~11 秒，
    // 还没回包就被掐成 timeout；放宽到 15 秒（竞速并行，慢接口不拖快接口）
    private static final long BUILTIN_TIMEOUT = TimeUnit.SECONDS.toMillis(25);
    private static final int BUILTIN_MAX_RETRY = 2;
    private static final int EPISODE_QUERY_FULL = 0;
    private static final int EPISODE_QUERY_NUMBER = 1;
    private static final int EPISODE_QUERY_EMPTY = 2;
    /** 内置弹幕接口兜底（与微光/寻影同款 LogVar 服务），自定义/接口配置优先 */
    public static final String BUILTIN_API = DanmakuMirrors.MIRRORS[DanmakuMirrors.MIRRORS.length - 1];
    /** 内置弹幕镜像组：主接口失败依次轮换，任一成功即用 */
    public static final String[] BUILTIN_MIRRORS = DanmakuMirrors.MIRRORS;
    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static final AtomicInteger searchSeq = new AtomicInteger();
    /** 最近一次内置匹配的诊断：搜到几部/几集、卡在哪步，失败 toast 用 */
    private static volatile String lastMatchDiag = "";

    public interface SearchCallback {
        void onFound(String url);

        /** LogVar 接口匹配到的实际剧名/集名，壳层 toast 用；旧实现可以只覆写 onFound(url)。 */
        default void onFound(String url, String animeTitle, String episodeTitle) {
            onFound(url);
        }

        default void onNotFound() {
        }

        /** 匹配失败原因（搜到几部/卡在哪步），壳层 toast 显形用 */
        default void onNotFound(String reason) {
            onNotFound();
        }
    }

    public interface SearchListCallback {
        void onSuccess(List<DanmuSearchResult> results);

        void onError(String message);
    }

    public interface SearchResultCallback {
        void onSuccess(String danmu);

        void onError(String message);
    }

    public static boolean canSearch() {
        return DanmuHelper.isOpen() && !TextUtils.isEmpty(getApiUrl());
    }

    public static boolean hasCustomApi() {
        String custom = Hawk.get(HawkConfig.DANMU_API, "");
        return !TextUtils.isEmpty(custom) && !TextUtils.isEmpty(custom.trim());
    }

    /** 内置弹幕开关（设置→弹幕外观→弹幕来源），默认开 */
    public static boolean isBuiltinEnabled() {
        return Hawk.get(HawkConfig.DANMU_BUILTIN, true);
    }

    public static void setBuiltinEnabled(boolean enabled) {
        Hawk.put(HawkConfig.DANMU_BUILTIN, enabled);
    }

    /** 自定义弹幕开关：管自定义弹幕 API 与接口配置自带弹幕地址，默认开 */
    public static boolean isCustomEnabled() {
        return Hawk.get(HawkConfig.DANMU_CUSTOM, true);
    }

    public static void setCustomEnabled(boolean enabled) {
        Hawk.put(HawkConfig.DANMU_CUSTOM, enabled);
    }

    public static String getDisplayApiUrl() {
        if (isCustomEnabled()) {
            List<String> customs = DanmakuMirrors.parseCustomApis(Hawk.get(HawkConfig.DANMU_API, ""));
            if (!customs.isEmpty()) return customs.size() > 1 ? customs.get(0) + " 等" + customs.size() + "个" : customs.get(0);
            String config = ApiConfig.get().getDanmaku().trim();
            if (!TextUtils.isEmpty(config)) return config;
        }
        return isBuiltinEnabled() ? "内置接口" : "";
    }

    public static void setCustomApi(String api) {
        Hawk.put(HawkConfig.DANMU_API, api);
    }

    public static void search(String name, String episode, SearchCallback callback) {
        String apiUrl = getApiUrl();
        if (callback == null) return;
        if (TextUtils.isEmpty(apiUrl)) { callback.onNotFound("弹幕接口为空（内置/自定义均未启用）"); return; }
        try {
            OkHttp.cancel(TAG);
            lastMatchDiag = "";
            int seq = searchSeq.incrementAndGet();
//            LOG.i("echo-danmaku search title: " + safeLog(name) + ", episode: " + safeLog(episode));
            if (!hasPlaceholder(apiUrl) && !isDanmakuSearchApi(apiUrl)) {
                List<String> candidates = resolveCandidates();
                if (candidates.isEmpty()) { notifyNotFound(callback, seq); return; }
                // personal.40: 镜像并行竞速，任一成功即用；串行最坏 5 接口×6 请求×20 秒静默数分钟
                RaceState race = new RaceState(candidates.size());
                for (int i = 0; i < candidates.size(); i++) {
                    searchBuiltin(new BuiltinSearch(candidates, i, name, episode, callback, seq, race), 0, EPISODE_QUERY_NUMBER);
                }
                return;
            }
            newCall(apiUrl, name, episode).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    if (!isCurrentSearch(seq)) return;
                    LOG.e("echo-danmaku search error: " + e.getMessage());
                    notifyNotFound(callback, seq);
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    if (!isCurrentSearch(seq)) return;
                    try {
                        String body = response.body() == null ? "" : response.body().string();
                        String url = parseUrl(body);
                        if (!TextUtils.isEmpty(url) && isCurrentSearch(seq)) {
                            handler.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (isCurrentSearch(seq)) callback.onFound(url);
                                }
                            });
                        } else {
                            notifyNotFound(callback, seq);
                        }
                    } catch (Throwable th) {
                        LOG.e("echo-danmaku search parse error: " + th.getMessage());
                        notifyNotFound(callback, seq);
                    }
                }
            });
        } catch (Throwable th) {
            LOG.e("echo-danmaku search start error: " + th.getMessage());
            notifyNotFound(callback, searchSeq.get());
        }
    }

    public static void searchList(String name, String episode, SearchListCallback callback) {
        if (callback == null) return;
        OkHttp.cancel(TAG);
        int seq = searchSeq.incrementAndGet();
        String apiUrl = getApiUrl();
        if (TextUtils.isEmpty(apiUrl)) {
            notifySearchListError(callback, seq, "弹幕搜索接口为空");
            return;
        }
        if (!hasPlaceholder(apiUrl) && !isDanmakuSearchApi(apiUrl)) {
            List<String> candidates = resolveCandidates();
            if (candidates.isEmpty()) {
                notifySearchListError(callback, seq, "弹幕搜索接口为空");
                return;
            }
            searchBuiltinList(candidates, name, callback, seq);
            return;
        }
        try {
            newCall(apiUrl, name, episode).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    notifySearchListError(callback, seq, getErrorMessage(e));
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        if (!response.isSuccessful()) throw new IOException("HTTP " + response.code());
                        String body = response.body() == null ? "" : response.body().string();
                        notifySearchListSuccess(callback, seq, parseSearchList(body));
                    } catch (Throwable th) {
                        notifySearchListError(callback, seq, getErrorMessage(th));
                    } finally {
                        response.close();
                    }
                }
            });
        } catch (Throwable th) {
            notifySearchListError(callback, seq, getErrorMessage(th));
        }
    }

    public static void loadSearchResult(DanmuSearchResult result, SearchResultCallback callback) {
        if (callback == null) return;
        OkHttp.cancel(TAG);
        int seq = searchSeq.incrementAndGet();
        if (result == null || TextUtils.isEmpty(result.getUrl())) {
            notifySearchResultError(callback, seq, "弹幕地址为空");
            return;
        }
        if (!result.isBuiltIn()) {
            notifySearchResultSuccess(callback, seq, result.getUrl());
            return;
        }
        OkHttp.newCall(OkHttp.client(BUILTIN_TIMEOUT), result.getUrl(), TAG).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                notifySearchResultError(callback, seq, getErrorMessage(e));
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                try {
                    if (!response.isSuccessful()) throw new IOException("HTTP " + response.code());
                    String body = response.body() == null ? "" : response.body().string();
                    String danmu = commentJsonToXml(body);
                    if (TextUtils.isEmpty(danmu)) throw new IOException("未获取到弹幕内容");
                    notifySearchResultSuccess(callback, seq, danmu);
                } catch (Throwable th) {
                    notifySearchResultError(callback, seq, getErrorMessage(th));
                } finally {
                    response.close();
                }
            }
        });
    }

    public static void cancel() {
        searchSeq.incrementAndGet();
        OkHttp.cancel(TAG);
    }

    /** 用户自定义的 LogVar 型弹幕服务根地址；占位符/搜索型接口返回空 */
    public static String getCustomDanmakuBaseUrl() {
        String url = "";
        if (isCustomEnabled()) {
            String custom = Hawk.get(HawkConfig.DANMU_API, "");
            url = TextUtils.isEmpty(custom) ? ApiConfig.get().getDanmaku().trim() : custom.trim();
        }
        if (TextUtils.isEmpty(url) && isBuiltinEnabled()) url = BUILTIN_API;
        if (TextUtils.isEmpty(url) || hasPlaceholder(url) || isDanmakuSearchApi(url)) return "";
        return normalizeBaseUrl(url);
    }

    /** 同步 GET，返回响应体；失败抛 IOException，由调用方在 IO 线程处理 */
    public static String httpGetString(String url) throws IOException {
        Call call = OkHttp.newCall(OkHttp.client(BUILTIN_TIMEOUT), url, TAG);
        Response response = call.execute();
        try {
            if (!response.isSuccessful()) throw new IOException("HTTP " + response.code());
            return response.body() == null ? "" : response.body().string();
        } finally {
            response.close();
        }
    }

    /** 手动搜索列表竞速（personal.42）：全部候选并行试，首个有结果胜出；
     *  串行时慢接口（响应 10 秒+）排前面会把后面的快接口拖到超时。
     *  全失败报错逐条写清哪条地址什么错误。 */
    private static void searchBuiltinList(List<String> candidates, String name, SearchListCallback callback, int seq) {
        RaceState race = new RaceState(candidates.size());
        java.util.List<String> errors = java.util.Collections.synchronizedList(new ArrayList<>());
        java.util.concurrent.atomic.AtomicBoolean anyOk = new java.util.concurrent.atomic.AtomicBoolean(false);
        for (String candidate : candidates) {
            String baseUrl = normalizeBaseUrl(candidate);
            String host = hostOf(baseUrl);
            String searchUrl = baseUrl + "/api/v2/search/episodes?anime=" + encode(Trans.t2s(name == null ? "" : name));
            OkHttp.newCall(OkHttp.client(BUILTIN_TIMEOUT), searchUrl, TAG).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    finishListRace(race, anyOk, errors, host + "：" + getErrorMessage(e), callback, seq);
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        if (!response.isSuccessful()) throw new IOException("HTTP " + response.code());
                        String body = response.body() == null ? "" : response.body().string();
                        List<DanmuSearchResult> results = parseBuiltinSearchList(body, baseUrl);
                        if (!results.isEmpty()) {
                            synchronized (race) {
                                if (race.done) return;
                                race.done = true;
                            }
                            OkHttp.cancel(TAG);
                            notifySearchListSuccess(callback, seq, results);
                            return;
                        }
                        anyOk.set(true);
                        finishListRace(race, anyOk, errors, null, callback, seq);
                    } catch (Throwable th) {
                        finishListRace(race, anyOk, errors, host + "：" + getErrorMessage(th), callback, seq);
                    } finally {
                        response.close();
                    }
                }
            });
        }
    }

    private static void finishListRace(RaceState race, java.util.concurrent.atomic.AtomicBoolean anyOk,
                                       java.util.List<String> errors, String error,
                                       SearchListCallback callback, int seq) {
        if (error != null) errors.add(error);
        if (race.done || race.remaining.decrementAndGet() > 0) return;
        synchronized (race) {
            if (race.done) return;
            race.done = true;
        }
        if (!isCurrentSearch(seq)) return;
        if (anyOk.get()) {
            notifySearchListSuccess(callback, seq, new ArrayList<>());
        } else {
            notifySearchListError(callback, seq, "试了" + errors.size() + "个接口均失败：" + TextUtils.join("；", errors));
        }
    }

    private static String hostOf(String url) {
        try {
            String host = new java.net.URL(url).getHost();
            return TextUtils.isEmpty(host) ? url : host;
        } catch (Throwable th) {
            return url;
        }
    }

    /** 一次自动匹配的轮换上下文：当前接口整条链落空就换下一个候选 */
    /** 镜像竞速共享状态：首个成功胜出，其余失败计数，全失败才报未找到 */
    private static class RaceState {
        final java.util.concurrent.atomic.AtomicInteger remaining;
        volatile boolean done;
        RaceState(int total) { remaining = new java.util.concurrent.atomic.AtomicInteger(total); }
    }

    private static class BuiltinSearch {
        final List<String> candidates;
        final int index;
        final String name;
        final String episode;
        final SearchCallback callback;
        final int seq;
        final RaceState race;

        BuiltinSearch(List<String> candidates, int index, String name, String episode, SearchCallback callback, int seq) {
            this(candidates, index, name, episode, callback, seq, new RaceState(1));
        }

        BuiltinSearch(List<String> candidates, int index, String name, String episode, SearchCallback callback, int seq, RaceState race) {
            this.candidates = candidates;
            this.index = index;
            this.name = name;
            this.episode = episode;
            this.callback = callback;
            this.seq = seq;
            this.race = race;
        }

        String apiUrl() {
            return candidates.get(index);
        }

        /** 当前接口失败/无匹配：竞速计数，全接口失败才报未找到（写清试了几个接口） */
        void fail() {
            if (!isCurrentSearch(seq) || race.done) return;
            if (race.remaining.decrementAndGet() > 0) {
                LOG.i("echo-danmaku mirror race fail " + (index + 1) + "/" + candidates.size()
                        + ", diag: " + lastMatchDiag);
                return;
            }
            race.done = true;
            if (candidates.size() > 1) {
                String diag = lastMatchDiag;
                lastMatchDiag = (TextUtils.isEmpty(diag) ? "" : diag + "，") + "试了" + candidates.size() + "个接口";
            }
            notifyNotFound(callback, seq);
        }

        /** 竞速胜出：只认第一个成功，取消其余在途请求 */
        boolean win() {
            if (race.done) return false;
            race.done = true;
            OkHttp.cancel(TAG);
            return true;
        }
    }

    private static void searchBuiltinCandidate(List<String> candidates, int index, String name, String episode, SearchCallback callback, int seq) {
        searchBuiltin(new BuiltinSearch(candidates, index, name, episode, callback, seq), 0, EPISODE_QUERY_NUMBER);
    }

    private static void searchBuiltin(BuiltinSearch ctx, int retry, int queryMode) {
        final String baseUrl = normalizeBaseUrl(ctx.apiUrl());
        final String simpleName = Trans.t2s(ctx.name == null ? "" : ctx.name);
        final String simpleEpisode = Trans.t2s(ctx.episode == null ? "" : ctx.episode);
        final String episodeQuery = getEpisodeQuery(simpleEpisode, queryMode);
        final String searchUrl = baseUrl + "/api/v2/search/episodes?anime=" + encode(simpleName)
                + (TextUtils.isEmpty(episodeQuery) ? "" : "&episode=" + encode(episodeQuery));
        OkHttp.newCall(OkHttp.client(BUILTIN_TIMEOUT), searchUrl, TAG).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                if (!isCurrentSearch(ctx.seq)) return;
                // 有镜像可轮换时不原地重试，快点换下一个
                if (retry < BUILTIN_MAX_RETRY && ctx.candidates.size() == 1) {
                    LOG.e("echo-danmaku builtin search error: " + e.getMessage() + ", retry later");
                    handler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (isCurrentSearch(ctx.seq)) searchBuiltin(ctx, retry + 1, queryMode);
                        }
                    }, 1500L * (retry + 1));
                } else {
                    LOG.e("echo-danmaku builtin search error: " + e.getMessage());
                    lastMatchDiag = "网络错误：" + e.getMessage();
                    ctx.fail();
                }
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                if (!isCurrentSearch(ctx.seq)) return;
                try {
                    String body = response.body() == null ? "" : response.body().string();
                    // 接口本身挂了（502 等）直接轮换镜像，不再同接口走 anime 兜底
                    if (!response.isSuccessful()) { lastMatchDiag = "接口 HTTP " + response.code(); ctx.fail(); return; }
                    EpisodeMatch episodeMatch = findEpisodeFromSearchEpisodes(body, simpleEpisode);
                    if (episodeMatch != null && !TextUtils.isEmpty(episodeMatch.id)) {
                        loadBuiltinComment(ctx, baseUrl, simpleName, simpleEpisode, episodeMatch);
                        return;
                    }
                    if (isSearchEpisodesMovieResult(body)) {
                        LOG.i("echo-danmaku builtin movie result not matched, rotate mirror");
                        ctx.fail();
                        return;
                    }
                    if (tryNextEpisodeQuery(ctx, queryMode)) return;
                    LOG.i("echo-danmaku builtin episode not matched, title: " + safeLog(simpleName) + ", episode: " + safeLog(simpleEpisode));
                    searchBuiltinAnime(ctx, baseUrl, simpleName, simpleEpisode);
                } catch (Throwable th) {
                    LOG.e("echo-danmaku builtin episode parse error: " + th.getMessage());
                    if (tryNextEpisodeQuery(ctx, queryMode)) return;
                    searchBuiltinAnime(ctx, baseUrl, simpleName, simpleEpisode);
                }
            }
        });
    }

    private static boolean tryNextEpisodeQuery(BuiltinSearch ctx, int queryMode) {
        int nextMode = getNextEpisodeQueryMode(Trans.t2s(ctx.episode == null ? "" : ctx.episode), queryMode);
        if (nextMode < 0) return false;
        searchBuiltin(ctx, 0, nextMode);
        return true;
    }

    private static void searchBuiltinAnime(BuiltinSearch ctx, String baseUrl, String name, String episode) {
        final String searchUrl = baseUrl + "/api/v2/search/anime?keyword=" + encode(name);
        LOG.i("echo-danmaku builtin search anime: " + searchUrl);
        OkHttp.newCall(OkHttp.client(BUILTIN_TIMEOUT), searchUrl, TAG).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                if (!isCurrentSearch(ctx.seq)) return;
                lastMatchDiag = "网络错误：" + e.getMessage(); LOG.e("echo-danmaku builtin anime error: " + e.getMessage());
                ctx.fail();
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                if (!isCurrentSearch(ctx.seq)) return;
                try {
                    String body = response.body() == null ? "" : response.body().string();
                    if (!response.isSuccessful()) { lastMatchDiag = "接口 HTTP " + response.code(); ctx.fail(); return; }
                    String animeId = findAnimeId(body, name);
                    if (TextUtils.isEmpty(animeId)) {
                        ctx.fail();
                        return;
                    }
                    loadBuiltinBangumi(ctx, baseUrl, animeId, name, episode);
                } catch (Throwable th) {
                    LOG.e("echo-danmaku builtin anime parse error: " + th.getMessage());
                    ctx.fail();
                }
            }
        });
    }

    private static void loadBuiltinBangumi(BuiltinSearch ctx, String baseUrl, String animeId, String title, String episode) {
        final String bangumiUrl = baseUrl + "/api/v2/bangumi/" + animeId;
        OkHttp.newCall(OkHttp.client(BUILTIN_TIMEOUT), bangumiUrl, TAG).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                if (!isCurrentSearch(ctx.seq)) return;
                LOG.e("echo-danmaku builtin bangumi error: " + e.getMessage());
                lastMatchDiag = "网络错误：" + e.getMessage();
                ctx.fail();
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                if (!isCurrentSearch(ctx.seq)) return;
                try {
                    String body = response.body() == null ? "" : response.body().string();
                    if (!response.isSuccessful()) { lastMatchDiag = "接口 HTTP " + response.code(); ctx.fail(); return; }
                    EpisodeMatch episodeMatch = findEpisode(body, episode);
                    if (episodeMatch != null && !TextUtils.isEmpty(episodeMatch.id)) {
                        loadBuiltinComment(ctx, baseUrl, title, episode, episodeMatch);
                    } else {
                        ctx.fail();
                    }
                } catch (Throwable th) {
                    LOG.e("echo-danmaku builtin bangumi parse error: " + th.getMessage());
                    ctx.fail();
                }
            }
        });
    }

    private static void loadBuiltinComment(BuiltinSearch ctx, String baseUrl, String title, String episode, EpisodeMatch episodeMatch) {
        loadBuiltinComment(ctx, baseUrl, title, episode, episodeMatch, 0);
    }

    private static void loadBuiltinComment(BuiltinSearch ctx, String baseUrl, String title, String episode, EpisodeMatch episodeMatch, int retry) {
        final String commentUrl = baseUrl + "/api/v2/comment/" + episodeMatch.id + "?format=json&duration=true";
        LOG.i("echo-danmaku builtin load title: " + safeLog(title)
                + ", request episode: " + safeLog(episode)
                + ", matched episode: " + safeLog(episodeMatch.title)
                + ", matched number: " + episodeMatch.number
                + ", episodeId: " + episodeMatch.id);
        LOG.i("echo-danmaku builtin comment: " + commentUrl);
        OkHttp.newCall(OkHttp.client(BUILTIN_TIMEOUT), commentUrl, TAG).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                if (!isCurrentSearch(ctx.seq)) return;
                LOG.e("echo-danmaku builtin comment error: " + e.getMessage());
                lastMatchDiag = "网络错误：" + e.getMessage();
                ctx.fail();
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                if (!isCurrentSearch(ctx.seq)) return;
                try {
                    String body = response.body() == null ? "" : response.body().string();
                    if (!response.isSuccessful()) {
                        // comment 404 常见于服务端弹幕还没生成/缓存未就绪，隔 3 秒重试一次
                        if (response.code() == 404 && retry < 1) {
                            handler.postDelayed(new Runnable() {
                                @Override public void run() {
                                    if (isCurrentSearch(ctx.seq) && !ctx.race.done)
                                        loadBuiltinComment(ctx, baseUrl, title, episode, episodeMatch, retry + 1);
                                }
                            }, 3000L);
                            return;
                        }
                        lastMatchDiag = hostOf(baseUrl) + " 接口 HTTP " + response.code(); ctx.fail(); return;
                    }
                    final String xml = commentJsonToXml(body);
                    if (TextUtils.isEmpty(xml)) {
                        ctx.fail();
                        return;
                    }
                    if (!isCurrentSearch(ctx.seq) || !ctx.win()) return;
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            ctx.callback.onFound(xml, title, episodeMatch.title);
                        }
                    });
                } catch (Throwable th) {
                    LOG.e("echo-danmaku builtin comment parse error: " + th.getMessage());
                    ctx.fail();
                }
            }
        });
    }

    private static void notifyNotFound(SearchCallback callback, int seq) {
        if (callback == null || !isCurrentSearch(seq)) return;
        final String reason = lastMatchDiag;
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (isCurrentSearch(seq)) callback.onNotFound(reason);
            }
        });
    }

    private static boolean isCurrentSearch(int seq) {
        return seq == searchSeq.get();
    }

    private static Call newCall(String apiUrl, String name, String episode) {
        name = Trans.t2s(name == null ? "" : name);
        episode = Trans.t2s(episode == null ? "" : episode);
        if (hasPlaceholder(apiUrl)) {
            return OkHttp.newCall(apiUrl.replace("{name}", name).replace("{episode}", episode), TAG);
        }
        ArrayMap<String, String> params = new ArrayMap<>();
        params.put("name", name);
        params.put("episode", episode);
        return OkHttp.newCall(apiUrl, OkHttp.toBody(params), TAG);
    }

    private static String getCustomApiUrl() {
        List<String> list = getCustomApiUrls();
        return list.isEmpty() ? "" : list.get(0);
    }

    /** 自定义 API 可多条（换行分隔存 danmu_api）；关内置不影响自定义候选 */
    private static List<String> getCustomApiUrls() {
        if (!isCustomEnabled()) return new ArrayList<>();
        List<String> list = DanmakuMirrors.parseCustomApis(Hawk.get(HawkConfig.DANMU_API, ""));
        if (!list.isEmpty()) return list;
        return DanmakuMirrors.parseCustomApis(ApiConfig.get().getDanmaku());
    }

    private static String getApiUrl() {
        String custom = getCustomApiUrl();
        if (!TextUtils.isEmpty(custom)) return custom;
        return isBuiltinEnabled() ? BUILTIN_API : "";
    }

    /** 轮换候选：自定义 API 优先，其后内置镜像；占位符/搜索型自定义不进轮换（调用方已分流） */
    private static List<String> resolveCandidates() {
        return DanmakuMirrors.buildCandidates(getCustomApiUrls(), isBuiltinEnabled());
    }

    private static boolean hasPlaceholder(String apiUrl) {
        return !TextUtils.isEmpty(apiUrl) && (apiUrl.contains("{name}") || apiUrl.contains("{episode}"));
    }

    private static boolean isDanmakuSearchApi(String apiUrl) {
        String url = apiUrl == null ? "" : apiUrl.trim();
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        return url.endsWith("/danmaku");
    }

    private static String normalizeBaseUrl(String apiUrl) {
        // /87654321 是 token 段必须保留再拼 /api/v2/...（personal.43 实测：
        // 自定义接口剥段后 search 能回、comment 回 404；带段拼法为服务主页 buildApiUrl 原样）
        return DanmakuMirrors.normalize(apiUrl);
    }

    /** 当前候选接口域名（面板状态显示，方便截图定位走的哪条接口） */
    public static List<String> candidateHosts() {
        List<String> hosts = new ArrayList<>();
        for (String candidate : resolveCandidates()) hosts.add(hostOf(normalizeBaseUrl(candidate)));
        return hosts;
    }

    private static String encode(String text) {
        try {
            return URLEncoder.encode(text == null ? "" : text, "UTF-8");
        } catch (Throwable th) {
            return text == null ? "" : text;
        }
    }

    private static String getEpisodeQuery(String episode, int queryMode) {
        if (queryMode == EPISODE_QUERY_EMPTY) return "";
        if (queryMode == EPISODE_QUERY_FULL) return episode == null ? "" : episode.trim();
        int number = extractNumber(episode);
        return number > 0 ? String.valueOf(number) : "";
    }

    private static int getNextEpisodeQueryMode(String episode, int queryMode) {
        if (queryMode == EPISODE_QUERY_FULL && !TextUtils.isEmpty(getEpisodeQuery(episode, EPISODE_QUERY_FULL))) {
            return EPISODE_QUERY_NUMBER;
        }
        if (queryMode == EPISODE_QUERY_NUMBER && !TextUtils.isEmpty(getEpisodeQuery(episode, EPISODE_QUERY_NUMBER))) {
            return EPISODE_QUERY_EMPTY;
        }
        return -1;
    }

    private static String findAnimeId(String body, String name) throws Exception {
        JSONObject object = new JSONObject(body);
        JSONArray array = object.optJSONArray("animes");
        if (array == null) array = object.optJSONArray("anime");
        if (array == null) array = object.optJSONArray("data");
        if (array == null || array.length() <= 0) {
            lastMatchDiag = "搜到0部，片名没匹配上";
            return "";
        }
        lastMatchDiag = "搜到" + array.length() + "部";
        String target = normalizeTitle(name);
        String bestId = "";
        int bestScore = -1;
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) continue;
            String id = item.optString("animeId", "");
            if (TextUtils.isEmpty(id)) id = item.optString("id", "");
            if (TextUtils.isEmpty(id)) continue;
            String title = normalizeTitle(firstString(item, "animeTitle", "title", "name"));
            int score = 0;
            if (!TextUtils.isEmpty(target) && title.equals(target)) score = 100;
            else if (!TextUtils.isEmpty(target) && (title.contains(target) || target.contains(title))) score = 60;
            else score = commonPrefix(target, title);
            if (score > bestScore) { bestScore = score; bestId = id; }
        }
        return bestId;
    }

    private static int commonPrefix(String a, String b) {
        int n = Math.min(a.length(), b.length());
        int i = 0;
        while (i < n && a.charAt(i) == b.charAt(i)) i++;
        return i;
    }

    private static EpisodeMatch findEpisode(String body, String episode) throws Exception {
        return findEpisode(body, episode, true);
    }

    private static EpisodeMatch findEpisode(String body, String episode, boolean allowMovieFallback) throws Exception {
        JSONObject object = new JSONObject(body);
        List<EpisodeMatch> candidates = collectEpisodes(object);
        int animeCount = countAnimes(object);
        lastMatchDiag = "搜到" + animeCount + "部/" + candidates.size() + "集";
        if (candidates.isEmpty()) {
            lastMatchDiag += "，无集列表";
            return null;
        }
        EpisodeMatch best = pickBestEpisode(candidates, episode, allowMovieFallback && isMovieType(object));
        if (best == null) lastMatchDiag += "，集号对不上（目标：" + episode + "）";
        return best;
    }

    /** 收集所有番剧下的集（旧实现只看第一部，选错番就全落空） */
    private static List<EpisodeMatch> collectEpisodes(JSONObject object) {
        List<EpisodeMatch> list = new ArrayList<>();
        collectFrom(object, list);
        JSONObject bangumi = object.optJSONObject("bangumi");
        if (bangumi != null) collectFrom(bangumi, list);
        JSONArray animes = object.optJSONArray("animes");
        if (animes == null) animes = object.optJSONArray("anime");
        if (animes == null) animes = object.optJSONArray("data");
        if (animes != null) {
            for (int i = 0; i < animes.length(); i++) {
                JSONObject item = animes.optJSONObject(i);
                if (item == null) continue;
                collectFrom(item, list);
                JSONObject inner = item.optJSONObject("bangumi");
                if (inner != null) collectFrom(inner, list);
            }
        }
        return list;
    }

    private static void collectFrom(JSONObject object, List<EpisodeMatch> list) {
        JSONArray episodes = object.optJSONArray("episodes");
        if (episodes == null) return;
        String animeTitle = firstString(object, "animeTitle", "title", "name");
        for (int i = 0; i < episodes.length(); i++) {
            JSONObject item = episodes.optJSONObject(i);
            if (item == null) continue;
            String id = firstString(item, "episodeId", "id");
            if (TextUtils.isEmpty(id)) continue;
            String title = firstString(item, "episodeTitle", "title", "name");
            int number = parseEpisodeNumber(firstString(item, "episodeNumber", "number", "sort"));
            list.add(new EpisodeMatch(id, title, number, animeTitle));
        }
    }

    private static int countAnimes(JSONObject object) {
        JSONArray animes = object.optJSONArray("animes");
        if (animes == null) animes = object.optJSONArray("anime");
        if (animes == null) animes = object.optJSONArray("data");
        if (animes != null) return animes.length();
        return object.optJSONArray("episodes") != null || object.optJSONObject("bangumi") != null ? 1 : 0;
    }

    /**
     * 打分选集：日期相同最强，其次期数+上中下、标题包含、集号相等；
     * 都对不上时退到集号最接近的一集（同番内），不直接放弃。
     */
    private static EpisodeMatch pickBestEpisode(List<EpisodeMatch> candidates, String episode, boolean movieFallback) {
        if (candidates.isEmpty()) return null;
        if (TextUtils.isEmpty(episode)) return candidates.get(0);
        int target = extractNumber(episode);
        String targetPart = partMark(episode);
        String targetDate = dateKey(episode);
        String targetNorm = normalizeTitle(episode);
        EpisodeMatch best = null;
        int bestScore = -1;
        EpisodeMatch closest = null;
        int closestDiff = Integer.MAX_VALUE;
        for (EpisodeMatch match : candidates) {
            int score = 0;
            String title = match.title == null ? "" : match.title;
            int titleNumber = extractNumber(title);
            String titlePart = partMark(title);
            String titleDate = dateKey(title);
            if (!TextUtils.isEmpty(targetDate) && targetDate.equals(titleDate)) score += 100;
            if (target > 0 && titleNumber == target) score += 60;
            if (target > 0 && match.number == target) score += 40;
            if (!TextUtils.isEmpty(targetPart) && targetPart.equals(titlePart)) score += 30;
            if (!TextUtils.isEmpty(targetPart) && !TextUtils.isEmpty(titlePart) && !targetPart.equals(titlePart)) score -= 50;
            if (!TextUtils.isEmpty(targetNorm) && normalizeTitle(title).contains(targetNorm)) score += 80;
            if (isMandarinTitle(title)) score += 2;
            if (score > bestScore) { bestScore = score; best = match; }
            int num = titleNumber > 0 ? titleNumber : match.number;
            if (target > 0 && num > 0) {
                int diff = Math.abs(num - target);
                if (!TextUtils.isEmpty(targetPart) && !targetPart.equals(titlePart)) diff += 1;
                if (diff < closestDiff) { closestDiff = diff; closest = match; }
            }
        }
        if (bestScore >= 40) return best;
        if (movieFallback) {
            for (EpisodeMatch match : candidates) if (isMandarinTitle(match.title)) return match;
            return candidates.get(0);
        }
        // 容错兜底：集号最接近的一集（差不超过2），宁可差一期也别没弹幕
        if (closest != null && closestDiff <= 2) {
            LOG.i("echo-danmaku closest fallback: " + safeLog(closest.title) + " diff=" + closestDiff);
            return closest;
        }
        return null;
    }

    private static EpisodeMatch findEpisodeFromSearchEpisodes(String body, String episode) throws Exception {
        EpisodeMatch match = findEpisode(body, episode, false);
        if (match != null) return match;
        EpisodeMatch movieFallback = findMovieFallback(new JSONObject(body), episode);
        if (movieFallback != null) {
            LOG.i("echo-danmaku episodes movie fallback episode: " + safeLog(movieFallback.title) + ", episodeId: " + movieFallback.id);
        }
        return movieFallback;
    }

    private static JSONArray findEpisodes(JSONObject object) {
        EpisodeList episodeList = findEpisodeList(object);
        return episodeList == null ? null : episodeList.episodes;
    }

    private static EpisodeList findEpisodeList(JSONObject object) {
        JSONArray array = object.optJSONArray("episodes");
        if (array != null) return new EpisodeList(array, isMovieType(object));
        JSONObject bangumi = object.optJSONObject("bangumi");
        if (bangumi != null) {
            array = bangumi.optJSONArray("episodes");
            if (array != null) return new EpisodeList(array, isMovieType(bangumi));
        }
        JSONArray animes = object.optJSONArray("animes");
        if (animes == null) animes = object.optJSONArray("anime");
        if (animes == null) animes = object.optJSONArray("data");
        if (animes != null) {
            for (int i = 0; i < animes.length(); i++) {
                JSONObject item = animes.optJSONObject(i);
                if (item == null) continue;
                array = item.optJSONArray("episodes");
                if (array != null && array.length() > 0) return new EpisodeList(array, isMovieType(item));
            }
        }
        return null;
    }

    private static boolean isMovieType(JSONObject object) {
        if (object == null) return false;
        if (isMovieTypeText(object.optString("type", ""))) return true;
        if (isMovieTypeText(object.optString("typeDescription", ""))) return true;
        JSONObject bangumi = object.optJSONObject("bangumi");
        if (bangumi != null && isMovieTypeText(bangumi.optString("type", ""))) return true;
        JSONArray animes = object.optJSONArray("animes");
        if (animes == null) animes = object.optJSONArray("anime");
        if (animes == null) animes = object.optJSONArray("data");
        if (animes == null) return false;
        for (int i = 0; i < animes.length(); i++) {
            JSONObject item = animes.optJSONObject(i);
            if (item != null && isMovieTypeText(item.optString("type", ""))) return true;
        }
        return false;
    }

    private static boolean isMovieTypeText(String type) {
        return "\u7535\u5f71".equals(type);
    }

    private static boolean isMandarinTitle(String title) {
        return !TextUtils.isEmpty(title) && (title.contains("\u56fd\u8bed") || title.contains("\u666e\u901a\u8bdd"));
    }

    private static boolean isCantoneseTitle(String title) {
        return !TextUtils.isEmpty(title) && title.contains("\u7ca4\u8bed");
    }

    private static boolean prefersCantonese(String episode) {
        return isCantoneseTitle(episode);
    }

    private static boolean isPreferredLanguageTitle(String title, boolean preferCantonese) {
        return preferCantonese ? isCantoneseTitle(title) : isMandarinTitle(title);
    }

    private static boolean isSearchEpisodesMovieResult(String body) {
        try {
            JSONObject object = new JSONObject(body);
            JSONArray animes = object.optJSONArray("animes");
            if (animes == null) animes = object.optJSONArray("anime");
            if (animes == null) animes = object.optJSONArray("data");
            if (animes == null) return false;
            for (int i = 0; i < animes.length(); i++) {
                JSONObject anime = animes.optJSONObject(i);
                if (anime != null && isMovieType(anime) && anime.optJSONArray("episodes") != null) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static EpisodeMatch findMovieFallback(JSONObject object, String episode) {
        JSONArray animes = object.optJSONArray("animes");
        if (animes == null) animes = object.optJSONArray("anime");
        if (animes == null) animes = object.optJSONArray("data");
        if (animes == null) return null;
        boolean preferCantonese = prefersCantonese(episode);
        EpisodeMatch firstMovie = null;
        for (int i = 0; i < animes.length(); i++) {
            JSONObject anime = animes.optJSONObject(i);
            if (anime == null || !isMovieType(anime)) continue;
            JSONArray episodes = anime.optJSONArray("episodes");
            if (episodes == null) continue;
            for (int j = 0; j < episodes.length(); j++) {
                JSONObject item = episodes.optJSONObject(j);
                if (item == null) continue;
                String id = firstString(item, "episodeId", "id");
                if (TextUtils.isEmpty(id)) continue;
                String title = firstString(item, "episodeTitle", "title", "name");
                EpisodeMatch match = new EpisodeMatch(id, title, parseEpisodeNumber(firstString(item, "episodeNumber", "number", "sort")));
                if (firstMovie == null) firstMovie = match;
                if (isPreferredLanguageTitle(title, preferCantonese)) return match;
            }
        }
        return firstMovie;
    }

    private static int parseEpisodeNumber(String value) {
        try {
            if (TextUtils.isEmpty(value)) return -1;
            return (int) Float.parseFloat(value);
        } catch (Throwable th) {
            return extractNumber(value);
        }
    }

    /**
     * 集号提取（容错）：先认「第N集/期/话」，再摘掉日期（2026-11-05 / 20261105）和年份，
     * 最后取第一个合理数字。旧实现把所有数字拼起来，综艺「2026-11-05 第4期上」会变成 202611054。
     */
    private static int extractNumber(String text) {
        if (TextUtils.isEmpty(text)) return -1;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("第\\s*(\\d{1,4})\\s*[集期话回]").matcher(text);
        if (m.find()) return parseIntSafe(m.group(1));
        String cleaned = text
                .replaceAll("(?:19|20)\\d{2}[-/.年]\\d{1,2}[-/.月]\\d{1,2}日?", " ")
                .replaceAll("(?:19|20)\\d{6}", " ")
                .replaceAll("\\b(?:19|20)\\d{2}\\b", " ")
                .replaceAll("(?i)\\b(?:1080|720|480|2160|4k|8k)p?\\b", " ");
        m = java.util.regex.Pattern.compile("(?i)(?:EP|E)\\s*(\\d{1,4})(?!\\d)").matcher(cleaned);
        if (m.find()) return parseIntSafe(m.group(1));
        m = java.util.regex.Pattern.compile("(?<!\\d)(\\d{1,4})(?!\\d)").matcher(cleaned);
        if (m.find()) return parseIntSafe(m.group(1));
        return -1;
    }

    private static int parseIntSafe(String value) {
        try { return Integer.parseInt(value); } catch (Throwable th) { return -1; }
    }

    /** 上/中/下标记：综艺一期拆上下，集号相同靠它区分；无标记返回空 */
    private static String partMark(String text) {
        if (TextUtils.isEmpty(text)) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("第\\s*\\d{1,4}\\s*[集期话回]\\s*([上中下])").matcher(text);
        if (m.find()) return m.group(1);
        if (text.contains("上集") || text.contains("上期")) return "上";
        if (text.contains("下集") || text.contains("下期")) return "下";
        return "";
    }

    /** 日期键 yyyyMMdd：综艺集名常带日期，弹幕集名也常带，同日期是强信号 */
    private static String dateKey(String text) {
        if (TextUtils.isEmpty(text)) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("((?:19|20)\\d{2})[-/.年](\\d{1,2})[-/.月](\\d{1,2})").matcher(text);
        if (m.find()) return m.group(1) + pad2(m.group(2)) + pad2(m.group(3));
        m = java.util.regex.Pattern.compile("(?<!\\d)((?:19|20)\\d{6})(?!\\d)").matcher(text);
        if (m.find()) return m.group(1);
        return "";
    }

    private static String pad2(String value) {
        return value.length() == 1 ? "0" + value : value;
    }

    private static String normalizeTitle(String text) {
        if (TextUtils.isEmpty(text)) return "";
        return text.replaceAll("[\\s·・:：\\-—_《》【】\\[\\]()（）]", "").toLowerCase();
    }

    private static String commentJsonToXml(String body) throws Exception {
        JSONObject object = new JSONObject(body);
        JSONArray comments = object.optJSONArray("comments");
        if (comments == null) comments = object.optJSONArray("data");
        if (comments == null || comments.length() <= 0) return "";
        StringBuilder builder = new StringBuilder();
        builder.append("<i>");
        for (int i = 0; i < comments.length(); i++) {
            JSONObject item = comments.optJSONObject(i);
            if (item == null) continue;
            String param = item.optString("p", "");
            String text = item.optString("m", "");
            if (TextUtils.isEmpty(text)) text = item.optString("text", "");
            if (TextUtils.isEmpty(param) || TextUtils.isEmpty(text)) continue;
            builder.append("<d p=\"").append(escapeXml(normalizeDanmakuParam(param))).append("\">")
                    .append(escapeXml(text)).append("</d>");
        }
        builder.append("</i>");
        String xml = builder.toString();
        LOG.i("echo-danmaku builtin xml length: " + xml.length());
        return xml;
    }

    private static String normalizeDanmakuParam(String param) {
        String[] values = param.split(",");
        if (values.length < 4) return param;
        String time = values[0];
        String type = values[1];
        String size = values[2];
        String color = values[3];
        if (isColorValue(size)) {
            color = size;
            size = "25";
        } else if (!isColorValue(color)) {
            color = "16777215";
        }
        return time + "," + type + "," + size + "," + normalizeColor(color);
    }

    private static boolean isColorValue(String value) {
        try {
            if (TextUtils.isEmpty(value)) return false;
            String text = value.trim();
            if (text.startsWith("#")) return true;
            if (text.startsWith("0x") || text.startsWith("0X")) return true;
            long color = Long.parseLong(text);
            return color >= 0 && color <= 0x00ffffffL;
        } catch (Throwable th) {
            return false;
        }
    }

    private static String normalizeColor(String color) {
        if (TextUtils.isEmpty(color)) return "16777215";
        String text = color.trim();
        try {
            if (text.startsWith("#")) return String.valueOf(Long.parseLong(text.substring(1), 16));
            if (text.startsWith("0x") || text.startsWith("0X")) return String.valueOf(Long.parseLong(text.substring(2), 16));
        } catch (Throwable ignored) {
        }
        return text;
    }

    private static String firstString(JSONObject object, String... keys) {
        for (String key : keys) {
            String value = object.optString(key, "");
            if (!TextUtils.isEmpty(value)) return value;
        }
        return "";
    }

    private static String safeLog(String text) {
        return TextUtils.isEmpty(text) ? "" : text;
    }

    private static List<DanmuSearchResult> parseSearchList(String body) throws Exception {
        List<DanmuSearchResult> results = new ArrayList<>();
        if (TextUtils.isEmpty(body)) return results;
        String text = body.trim();
        if (text.startsWith("[")) {
            appendSearchResults(results, new JSONArray(text));
            return results;
        }
        if (!text.startsWith("{")) return results;
        JSONObject object = new JSONObject(text);
        JSONArray items = object.optJSONArray("data");
        if (items == null) items = object.optJSONArray("list");
        if (items == null) items = object.optJSONArray("results");
        if (items != null) {
            appendSearchResults(results, items);
            return results;
        }
        String url = object.optString("url", "").trim();
        if (!TextUtils.isEmpty(url)) {
            results.add(new DanmuSearchResult(firstString(object, "name", "title"), url, false));
        }
        return results;
    }

    private static void appendSearchResults(List<DanmuSearchResult> results, JSONArray items) {
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            String url = item.optString("url", "").trim();
            if (TextUtils.isEmpty(url)) continue;
            String name = firstString(item, "name", "title", "episode", "vod_name");
            results.add(new DanmuSearchResult(name, url, false));
        }
    }

    private static List<DanmuSearchResult> parseBuiltinSearchList(String body, String baseUrl) throws Exception {
        List<DanmuSearchResult> results = new ArrayList<>();
        JSONObject object = new JSONObject(body);
        appendBuiltinResults(results, baseUrl, object, "");
        JSONObject bangumi = object.optJSONObject("bangumi");
        if (bangumi != null) appendBuiltinResults(results, baseUrl, bangumi, firstString(bangumi, "animeTitle", "title", "name"));
        appendBuiltinAnimeResults(results, baseUrl, object.optJSONArray("animes"));
        appendBuiltinAnimeResults(results, baseUrl, object.optJSONArray("anime"));
        appendBuiltinAnimeResults(results, baseUrl, object.optJSONArray("data"));
        return results;
    }

    private static void appendBuiltinAnimeResults(List<DanmuSearchResult> results, String baseUrl, JSONArray animes) {
        if (animes == null) return;
        for (int i = 0; i < animes.length(); i++) {
            JSONObject anime = animes.optJSONObject(i);
            if (anime == null) continue;
            appendBuiltinResults(results, baseUrl, anime, firstString(anime, "animeTitle", "title", "name"));
            JSONObject bangumi = anime.optJSONObject("bangumi");
            if (bangumi != null) {
                appendBuiltinResults(results, baseUrl, bangumi, firstString(anime, "animeTitle", "title", "name"));
            }
        }
    }

    private static void appendBuiltinResults(List<DanmuSearchResult> results, String baseUrl, JSONObject object, String animeName) {
        JSONArray episodes = object.optJSONArray("episodes");
        if (episodes == null) return;
        for (int i = 0; i < episodes.length(); i++) {
            JSONObject episode = episodes.optJSONObject(i);
            if (episode == null) continue;
            String id = firstString(episode, "episodeId", "id");
            if (TextUtils.isEmpty(id)) continue;
            String episodeName = firstString(episode, "episodeTitle", "title", "name");
            String name = TextUtils.isEmpty(animeName) ? episodeName : animeName + " " + episodeName;
            if (TextUtils.isEmpty(name)) name = id;
            String url = baseUrl + "/api/v2/comment/" + id + "?format=json";
            results.add(new DanmuSearchResult(name, url, true));
        }
    }

    private static void notifySearchListSuccess(SearchListCallback callback, int seq, List<DanmuSearchResult> results) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (isCurrentSearch(seq)) callback.onSuccess(results);
            }
        });
    }

    private static void notifySearchListError(SearchListCallback callback, int seq, String message) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (isCurrentSearch(seq)) callback.onError(message);
            }
        });
    }

    private static void notifySearchResultSuccess(SearchResultCallback callback, int seq, String danmu) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (isCurrentSearch(seq)) callback.onSuccess(danmu);
            }
        });
    }

    private static void notifySearchResultError(SearchResultCallback callback, int seq, String message) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (isCurrentSearch(seq)) callback.onError(message);
            }
        });
    }

    private static String getErrorMessage(Throwable th) {
        String message = th == null ? "" : th.getMessage();
        return TextUtils.isEmpty(message) ? "弹幕搜索失败" : message;
    }

    private static class EpisodeList {
        final JSONArray episodes;
        final boolean isMovie;

        EpisodeList(JSONArray episodes, boolean isMovie) {
            this.episodes = episodes;
            this.isMovie = isMovie;
        }
    }

    private static class EpisodeMatch {
        final String id;
        final String title;
        final int number;
        final String animeTitle;

        EpisodeMatch(String id, String title, int number) {
            this(id, title, number, "");
        }

        EpisodeMatch(String id, String title, int number, String animeTitle) {
            this.id = id;
            this.title = title;
            this.number = number;
            this.animeTitle = animeTitle;
        }
    }

    private static String escapeXml(String text) {
        if (TextUtils.isEmpty(text)) return "";
        return text.replace("&", "&amp;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;")
                .replace(">", "&gt;")
                .replace("<", "&lt;");
    }

    private static String parseUrl(String body) throws Exception {
        if (TextUtils.isEmpty(body)) return "";
        String text = body.trim();
        if (text.startsWith("[")) {
            JSONArray array = new JSONArray(text);
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.optJSONObject(i);
                if (object == null) continue;
                String url = object.optString("url", "").trim();
                if (!TextUtils.isEmpty(url)) return url;
            }
        } else if (text.startsWith("{")) {
            return new JSONObject(text).optString("url", "").trim();
        } else if (text.startsWith("http") || text.startsWith("file")) {
            return text;
        }
        return "";
    }
}
