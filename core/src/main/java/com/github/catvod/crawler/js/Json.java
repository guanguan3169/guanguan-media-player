package com.github.catvod.crawler.js;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Json {

    static String categoryPage(String result, String requestedPage) {
        if (result == null || requestedPage == null) return result;
        try {
            JSONObject page = new JSONObject(result);
            // JS receives the page as a string. Some scripts echo it into both fields on every page.
            if (!requestedPage.equals(page.opt("page")) || !requestedPage.equals(page.opt("pagecount")) ||
                    page.optLong("total") > 0 || page.optLong("limit") > 0) return result;
            JSONArray list = page.optJSONArray("list");
            if (list == null || list.length() == 0) return result;
            // Only probe ahead for identified items: the list can then stop on a repeated page.
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.optJSONObject(i);
                if (item == null || item.isNull("vod_id") || item.optString("vod_id").isEmpty()) return result;
            }
            page.remove("pagecount");
            return page.toString();
        } catch (JSONException e) {
            return result;
        }
    }

    public static boolean valid(String text) {
        if (text == null) return false;
        String trim = text.trim();
        try {
            if (trim.startsWith("[")) new JSONArray(trim);
            else new JSONObject(trim);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean invalid(String text) {
        return !valid(text);
    }

    public static String safeString(JsonObject obj, String key) {
        try {
            return obj.getAsJsonPrimitive(key).getAsString().trim();
        } catch (Exception e) {
            return "";
        }
    }

    public static List<String> safeListString(JsonObject obj, String key) {
        List<String> result = new ArrayList<>();
        if (!obj.has(key)) return result;
        if (obj.get(key).isJsonObject()) result.add(safeString(obj, key));
        else for (JsonElement opt : obj.getAsJsonArray(key)) result.add(opt.getAsString());
        return result;
    }

    public static List<JsonElement> safeListElement(JsonObject obj, String key) {
        List<JsonElement> result = new ArrayList<>();
        if (!obj.has(key)) return result;
        if (obj.get(key).isJsonObject()) result.add(obj.get(key).getAsJsonObject());
        for (JsonElement opt : obj.getAsJsonArray(key)) result.add(opt.getAsJsonObject());
        return result;
    }

    public static JsonObject safeObject(JsonElement element) {
        try {
            if (element.isJsonPrimitive()) element = JsonParser.parseString(element.getAsJsonPrimitive().getAsString());
            return element.getAsJsonObject();
        } catch (Exception e) {
            return new JsonObject();
        }
    }

    public static Map<String, String> toMap(JsonElement element) {
        Map<String, String> map = new HashMap<>();
        JsonObject object = safeObject(element);
        for (String key : object.keySet()) map.put(key, safeString(object, key));
        return map;
    }
}