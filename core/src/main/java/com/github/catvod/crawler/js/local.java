package com.github.catvod.crawler.js;

import androidx.annotation.Keep;
import com.orhanobut.hawk.Hawk;
import com.whl.quickjs.wrapper.Function;

public class local {@Keep@Function
    public void delete(String str, String str2) {
        try {
            Hawk.delete("jsRuntime_" + str + "_" + str2);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }@Keep@Function
    public String get(String str, String str2) {
        try {
            return Hawk.get("jsRuntime_" + str + "_" + str2, "");
        } catch (Exception e) {
            Hawk.delete(str);
            // 不能把第二参原样返回：smtv 用 local.get(k,k) 探签名，返回 k 会误判成
            // 「key+默认值」型宿主，后续单参 get/set 与原生双/三参对不上、存储全失效
            return "";
        }
    }@Keep@Function
    public void set(String str, String str2, String str3) {
        try {
            Hawk.put("jsRuntime_" + str + "_" + str2, str3);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}