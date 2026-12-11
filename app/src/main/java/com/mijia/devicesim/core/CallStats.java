package com.mijia.devicesim.core;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * v535：按型号统计调用流水 —— 详情页那张「模拟使用情况」原来只报次数，
 * 失败要人自己翻最近 5 条原文才看得出来。
 *
 * <p>只统计 {@code op=HA} 的条目（米家属性读取是 {@code GET}，量大且不关心成败），
 * 成败按 {@code HaBridge.recordHa} 的书写约定判断：{@code out} 以 {@code ok} 开头算成功，
 * 其余（{@code HTTP 401}、{@code 异常 …}）算失败。纯计算，可直接 JVM 单测。
 */
public final class CallStats {

    /** 一次统计的结果。 */
    public static final class Tally {
        public int total;
        public int failed;
        /** 最近一条失败原因（没有失败为空串）。*/
        public String lastFail = "";
    }

    private CallStats() {
    }

    public static Tally ofModel(String rawLog, String model, long since) {
        Tally t = new Tally();
        if (rawLog == null || rawLog.trim().isEmpty() || model == null || model.isEmpty()) return t;
        long newestFailTs = Long.MIN_VALUE;
        try {
            JSONArray arr = new JSONArray(rawLog);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (!"HA".equals(o.optString("op"))) continue;
                if (!model.equals(o.optString("model", ""))) continue;
                long ts = o.optLong("ts", 0L);
                if (ts < since) continue;
                t.total++;
                String out = o.optString("out", "").trim();
                if (out.startsWith("ok")) continue;
                t.failed++;
                if (ts >= newestFailTs) {
                    newestFailTs = ts;
                    t.lastFail = out;
                }
            }
        } catch (Throwable ignored) {
            // 流水损坏就按「没统计到」处理，详情页照常显示其它行
        }
        return t;
    }

    /** 详情页那一行的文案；失败为 0 时不缀尾巴，和改造前读起来一致。*/
    public static String describe(int total, Tally t) {
        if (t == null || t.failed == 0) return "24 小时 " + total + " 次";
        StringBuilder sb = new StringBuilder("24 小时 ").append(total).append(" 次，失败 ").append(t.failed);
        if (!t.lastFail.isEmpty()) sb.append("（最近一次 ").append(t.lastFail).append("）");
        return sb.toString();
    }
}
