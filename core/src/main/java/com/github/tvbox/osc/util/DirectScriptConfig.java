package com.github.tvbox.osc.util;

import android.content.Context;
import android.net.Uri;
import android.os.Environment;

import com.orhanobut.hawk.Hawk;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 扫描文件夹 / 单文件导入的直读接口（personal.32）。
 *
 * 此前实现把引用清单写成 generated_configs/<scan|single-哈希>/koreplay-*-generated.json
 * 落在应用外部目录，源文件本身没有复制，但多了一份生成配置文件附加物，
 * 编辑接口时还把内部生成路径露给用户。管管定死：直读原文件、不复制、
 * 不生成接口脚本、不要额外附加物。
 *
 * 现在接口地址直接编码原文件夹 / 原文件路径：
 *   koreplay-scan:///storage/.../文件夹
 *   koreplay-single:///storage/.../文件.py
 * 展示时只显示原路径。引用清单（分类、原路径、源文件列表）只存 Hawk KV，
 * 不在工作目录落文件；加载时现场扫描原文件夹 / 检查原文件，
 * 原文件增删改立即生效。旧 generated_configs 首次启动迁移到新地址后清理。
 */
public final class DirectScriptConfig {
    public static final String SCAN_SCHEME = "koreplay-scan://";
    public static final String SINGLE_SCHEME = "koreplay-single://";

    private static final String REFS_PREFIX = "directScriptRefs:v1:";
    private static final int MAX_SCRIPTS = 4096;
    private static final int MAX_DEPTH = 32;
    private static final int MAX_VISITED = 65536;

    private static volatile boolean migrated;

    private DirectScriptConfig() {}

    public static boolean isDirect(String url) {
        return url != null && (url.startsWith(SCAN_SCHEME) || url.startsWith(SINGLE_SCHEME));
    }

    /** 0 常规，1 扫描文件夹，2 单文件导入；旧生成配置文件地址也认，迁移前分类不乱。 */
    public static int categoryOf(String url) {
        if (url == null) return 0;
        if (url.startsWith(SINGLE_SCHEME) || url.contains("koreplay-single-generated.json")) return 2;
        if (url.startsWith(SCAN_SCHEME) || url.contains("koreplay-scan-generated.json")
                || url.contains("koreplay-generated.json")) return 1;
        return 0;
    }

    public static String makeUrl(int category, File file) {
        String path;
        try {
            path = file.getCanonicalPath();
        } catch (IOException e) {
            path = file.getAbsolutePath();
        }
        return (category == 2 ? SINGLE_SCHEME : SCAN_SCHEME) + Uri.encode(path, "/");
    }

    /** 接口地址里编码的原文件夹 / 原文件路径；非直读地址返回 null。 */
    public static String pathOf(String url) {
        if (!isDirect(url)) return null;
        String encoded = url.substring(url.indexOf("://") + 3);
        return Uri.decode(encoded);
    }

    /** 给用户看的地址：直读接口只露原路径，不露内部 scheme / 生成路径。 */
    public static String displayUrl(String url) {
        String path = pathOf(url);
        return path != null ? path : url;
    }

    /**
     * 与旧版 generated_configs 目录名一致的身份段 scan-<md5(原路径)> /
     * single-<md5(原路径)>，站源编辑覆盖层（置顶/排序/删除）迁移后仍套得上。
     */
    public static String identityOf(String url) {
        String path = pathOf(url);
        if (path == null) return null;
        String canonical = path;
        try {
            canonical = new File(path).getCanonicalPath();
        } catch (IOException ignored) {}
        return (categoryOf(url) == 2 ? "single-" : "scan-") + md5(canonical);
    }

    /** 引用清单只存 KV，不落文件。 */
    public static void register(String url, List<File> scripts) {
        String identity = identityOf(url);
        if (identity == null) return;
        try {
            JSONArray arr = new JSONArray();
            for (File script : scripts) arr.put(script.getAbsolutePath());
            JSONObject obj = new JSONObject();
            obj.put("category", categoryOf(url));
            obj.put("path", pathOf(url));
            obj.put("scripts", arr);
            Hawk.put(REFS_PREFIX + identity, obj.toString());
        } catch (Exception ignored) {}
    }

    public static void unregister(String url) {
        String identity = identityOf(url);
        if (identity != null) {
            try { Hawk.delete(REFS_PREFIX + identity); } catch (Exception ignored) {}
        }
    }

    /**
     * 现场按原路径生成站点配置 JSON（只在内存里，不落文件）：
     * 扫描文件夹递归收集 py/js，单文件只认那一个文件；api 指向原文件
     * file:// 路径直读，原文件改了跟着变。
     */
    public static String buildConfigJson(String url) throws IOException {
        String path = pathOf(url);
        if (path == null) throw new IOException("不是扫描/单文件接口地址");
        File root = new File(path);
        List<File> scripts = new ArrayList<>();
        if (categoryOf(url) == 2) {
            if (!root.isFile()) throw new IOException("源文件不存在或无法读取：" + path);
            if (root.length() == 0) throw new IOException("源文件是空的：" + root.getName());
            scripts.add(root);
        } else {
            if (!root.isDirectory()) throw new IOException("扫描文件夹不存在或无法读取：" + path);
            int[] visited = {0};
            collect(root, 0, scripts, visited);
            if (scripts.isEmpty()) throw new IOException("文件夹里没有可用的 .py/.js 文件源：" + path);
            if (scripts.size() > MAX_SCRIPTS) throw new IOException("文件夹里文件源超过 " + MAX_SCRIPTS + " 个上限");
            Collections.sort(scripts, (a, b) -> a.getAbsolutePath().compareTo(b.getAbsolutePath()));
        }
        register(url, scripts);
        JSONArray sites = new JSONArray();
        try {
            for (File file : scripts) {
                String name = file.getName();
                int dot = name.lastIndexOf('.');
                String base = dot > 0 ? name.substring(0, dot) : name;
                boolean py = name.toLowerCase(java.util.Locale.ROOT).endsWith(".py");
                // 直读原文件：PY 认 file:// 原始路径直接 loadFromDisk；
                // JS 走 file:// 编码路径经本机服务直读，不走 http 缓存。
                String api = py ? "file://" + file.getAbsolutePath()
                        : "file://" + Uri.encode(file.getAbsolutePath(), "/");
                JSONObject site = new JSONObject();
                site.put("key", "local_" + md5(file.getCanonicalPath()).substring(0, 12));
                site.put("name", base);
                site.put("type", 3);
                site.put("api", api);
                site.put("searchable", 1);
                site.put("quickSearch", 1);
                site.put("changeable", 1);
                sites.put(site);
            }
            return new JSONObject().put("sites", sites).toString();
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("生成站源列表失败：" + e.getMessage(), e);
        }
    }

    private static void collect(File dir, int depth, List<File> out, int[] visited) throws IOException {
        if (depth > MAX_DEPTH) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (++visited[0] > MAX_VISITED) throw new IOException("文件夹文件太多，扫描已停止，请选小一点的文件夹");
            if (child.isDirectory()) {
                collect(child, depth + 1, out, visited);
            } else if (child.isFile() && child.length() > 0) {
                String name = child.getName().toLowerCase(java.util.Locale.ROOT);
                if (name.endsWith(".py") || name.endsWith(".js")) out.add(child);
            }
        }
    }

    /**
     * 旧版 generated_configs 迁移：接口列表 / 当前接口里的旧生成配置地址
     * 改写成原路径直读地址，引用清单进 KV，迁移完删掉 generated_configs。
     * 幂等，进程内只跑一次；解析不了的旧条目保留原样、不删它的文件。
     */
    public static synchronized void migrateLegacy(Context context) {
        if (migrated) return;
        migrated = true;
        try {
            ArrayList<String> lines = Hawk.get(HawkConfig.API_LINE_LIST, new ArrayList<String>());
            boolean hasLegacy = false;
            for (String line : lines) {
                if (isLegacyGenerated(HistoryHelper.getApiLineUrl(line))) { hasLegacy = true; break; }
            }
            String active = Hawk.get(HawkConfig.API_URL, "");
            if (!hasLegacy && !isLegacyGenerated(active)) {
                // 没有旧接口也顺手清掉可能残留的空 generated_configs 目录
                deleteTree(generatedRoot(context));
                cleanupLegacyAggregate();
                return;
            }
            ArrayList<String> rewritten = new ArrayList<>();
            boolean changed = false;
            for (String line : lines) {
                String url = HistoryHelper.getApiLineUrl(line);
                String migratedUrl = migrateOne(context, url);
                if (migratedUrl != null && !migratedUrl.equals(url)) {
                    rewritten.add(HistoryHelper.buildApiLine(HistoryHelper.getApiLineName(line), migratedUrl));
                    changed = true;
                } else {
                    rewritten.add(line);
                }
            }
            if (changed) Hawk.put(HawkConfig.API_LINE_LIST, rewritten);
            if (isLegacyGenerated(active)) {
                String migratedActive = migrateOne(context, active);
                if (migratedActive != null) {
                    Hawk.put(HawkConfig.API_URL, migratedActive);
                    // 首页源记忆按接口地址 md5 存，跟着迁过去
                    String home = Hawk.get("api_home_" + md5(active), "");
                    if (home != null && !home.isEmpty()) Hawk.put("api_home_" + md5(migratedActive), home);
                }
            }
            ArrayList<String> history = Hawk.get(HawkConfig.API_HISTORY, new ArrayList<String>());
            boolean historyChanged = false;
            for (int i = 0; i < history.size(); i++) {
                String url = history.get(i);
                if (isLegacyGenerated(url)) {
                    String migratedUrl = migrateOne(context, url);
                    if (migratedUrl != null) { history.set(i, migratedUrl); historyChanged = true; }
                }
            }
            if (historyChanged) Hawk.put(HawkConfig.API_HISTORY, history);
            // 全部旧条目都迁走才清目录；还有迁不了的就留着它的文件
            boolean anyLegacyLeft = false;
            for (String line : Hawk.get(HawkConfig.API_LINE_LIST, new ArrayList<String>())) {
                if (isLegacyGenerated(HistoryHelper.getApiLineUrl(line))) { anyLegacyLeft = true; break; }
            }
            if (!anyLegacyLeft && !isLegacyGenerated(Hawk.get(HawkConfig.API_URL, ""))) {
                deleteTree(generatedRoot(context));
            }
            cleanupLegacyAggregate();
        } catch (Exception ignored) {
            // 迁移失败不挡启动，旧地址仍可按旧路加载
            migrated = false;
        }
    }

    /**
     * personal.33：自定义站源合集残留清理。合集界面早已去掉，但旧合集接口记录、
     * 内部记录与 peekpro_sources/sources.json 还在，微信打开的 py/js 落进同一目录
     * 一旦触发旧合集就会再生 sources.json 附加物。删合集记录与 sources.json，
     * 源文件一个不动；当前接口若是合集，切到列表里第一条常规接口。
     */
    private static void cleanupLegacyAggregate() {
        try {
            String aggregate = LocalConfigSources.SCRIPT_CATALOG_URL;
            ArrayList<String> lines = Hawk.get(HawkConfig.API_LINE_LIST, new ArrayList<String>());
            ArrayList<String> kept = new ArrayList<>();
            for (String line : lines) {
                if (!aggregate.equals(HistoryHelper.getApiLineUrl(line))) kept.add(line);
            }
            if (kept.size() != lines.size()) Hawk.put(HawkConfig.API_LINE_LIST, kept);
            ArrayList<String> history = Hawk.get(HawkConfig.API_HISTORY, new ArrayList<String>());
            if (history.removeIf(aggregate::equals)) Hawk.put(HawkConfig.API_HISTORY, history);
            if (aggregate.equals(Hawk.get(HawkConfig.API_URL, ""))) {
                String next = kept.isEmpty() ? "" : HistoryHelper.getApiLineUrl(kept.get(0));
                Hawk.put(HawkConfig.API_URL, next == null ? "" : next);
            }
            Hawk.delete("koreplay_local_script_sources");
            File catalog = new File(Environment.getExternalStorageDirectory(),
                    LocalConfigSources.SCRIPT_DIRECTORY + "/" + LocalConfigSources.SCRIPT_CATALOG_NAME);
            if (catalog.isFile()) catalog.delete();
        } catch (Exception ignored) {
        }
    }

    private static boolean isLegacyGenerated(String url) {
        return url != null && (url.contains("koreplay-scan-generated.json")
                || url.contains("koreplay-single-generated.json")
                || url.contains("koreplay-generated.json"));
    }

    /** 读旧引用清单 json 里的原文件路径，拼出新直读地址；读不了返回 null。 */
    private static String migrateOne(Context context, String url) {
        if (!isLegacyGenerated(url)) return url;
        try {
            File file = legacyFile(url);
            if (file == null || !file.isFile()) return null;
            String content = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            JSONArray sites = new JSONObject(content).optJSONArray("sites");
            if (sites == null || sites.length() == 0) return null;
            List<File> scripts = new ArrayList<>();
            for (int i = 0; i < sites.length(); i++) {
                String api = sites.optJSONObject(i) == null ? "" : sites.optJSONObject(i).optString("api");
                if (api.startsWith("file://")) scripts.add(new File(Uri.decode(api.substring("file://".length()))));
            }
            if (scripts.isEmpty()) return null;
            int category = categoryOf(url);
            File root = category == 2 ? scripts.get(0) : commonDirectory(scripts);
            if (root == null) return null;
            String newUrl = makeUrl(category, root);
            register(newUrl, scripts);
            return newUrl;
        } catch (Exception e) {
            return null;
        }
    }

    private static File legacyFile(String url) {
        String trimmed = url.trim();
        if (trimmed.startsWith("clan://localhost/")) {
            String path = Uri.decode(trimmed.substring("clan://localhost/".length()));
            return new File(Environment.getExternalStorageDirectory(), path);
        }
        if (trimmed.startsWith("file://")) return new File(Uri.decode(trimmed.substring("file://".length())));
        if (trimmed.startsWith("/")) return new File(trimmed);
        return null;
    }

    private static File commonDirectory(List<File> scripts) {
        File common = scripts.get(0).getAbsoluteFile().getParentFile();
        for (int i = 1; i < scripts.size() && common != null; i++) {
            File dir = scripts.get(i).getAbsoluteFile().getParentFile();
            while (common != null && dir != null
                    && !dir.getAbsolutePath().equals(common.getAbsolutePath())
                    && !dir.getAbsolutePath().startsWith(common.getAbsolutePath() + File.separator)) {
                common = common.getParentFile();
            }
            if (dir == null) return null;
        }
        return common;
    }

    private static File generatedRoot(Context context) {
        File external = context.getExternalFilesDir(null);
        return external == null ? null : new File(external, "generated_configs");
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }

    public static String md5(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(value.hashCode());
        }
    }
}
