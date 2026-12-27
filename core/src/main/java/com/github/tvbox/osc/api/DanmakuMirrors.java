package com.github.tvbox.osc.api;

import java.util.ArrayList;
import java.util.List;

/**
 * 内置弹幕 LogVar 镜像轮换（纯逻辑，无 Android 依赖，可单测）。
 * 镜像组来自 GoodBoy 包里那组远程 LogVar 接口；均为 /87654321 根标识，
 * 拼 /api/v2 前由 DanmakuApi.normalizeBaseUrl 剥段。
 * 主接口（logvardanmu.konfan.cn）2026-12-27 实测剥段后仍回 HTTP 502，
 * 故排在最后，前面四个镜像先试。
 */
public final class DanmakuMirrors {

    public static final String[] MIRRORS = {
            "https://dm.66608880.xyz/87654321",
            "https://logvar.hhht.cc.cd/87654321",
            "https://dm.taotu.ink/87654321",
            "https://dmfl.us.ci/87654321",
            "https://logvardanmu.konfan.cn/87654321",
    };

    private DanmakuMirrors() {
    }

    /**
     * 候选接口顺序：自定义 API 优先，其后内置镜像依次轮换；
     * 按剥段后的根地址去重（自定义填的正好是某个镜像时不重复试）。
     * 自定义为空且内置关时返回空表。
     */
    /** 自定义地址可多条：换行/空格/分号/逗号分隔（newbox 自带两条地址一起粘进来也要能用） */
    public static List<String> parseCustomApis(String raw) {
        List<String> list = new ArrayList<>();
        if (raw == null) return list;
        for (String part : raw.split("[\\s;,]+")) {
            String url = part.trim();
            if (url.isEmpty()) continue;
            boolean duplicate = false;
            for (String existing : list) if (normalize(existing).equals(normalize(url))) duplicate = true;
            if (!duplicate) list.add(url);
        }
        return list;
    }

    public static List<String> buildCandidates(String customApi, boolean builtinEnabled) {
        return buildCandidates(parseCustomApis(customApi), builtinEnabled);
    }

    public static List<String> buildCandidates(List<String> customApis, boolean builtinEnabled) {
        List<String> candidates = new ArrayList<>();
        if (customApis != null) {
            for (String custom : customApis) {
                String url = custom == null ? "" : custom.trim();
                if (!url.isEmpty()) candidates.add(url);
            }
        }
        if (builtinEnabled) {
            for (String mirror : MIRRORS) {
                boolean duplicate = false;
                for (String existing : candidates) {
                    if (normalize(existing).equals(normalize(mirror))) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) candidates.add(mirror);
            }
        }
        return candidates;
    }

    /** 与 DanmakuApi.normalizeBaseUrl 同口径：去尾斜杠、剥 /87654321 段 */
    public static String normalize(String apiUrl) {
        String url = apiUrl == null ? "" : apiUrl.trim();
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        if (url.endsWith("/87654321")) url = url.substring(0, url.length() - "/87654321".length());
        return url;
    }
}
