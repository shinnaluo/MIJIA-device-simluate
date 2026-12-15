/*
 * Author: Ctrl-Ling
 * Last Modified At: 2026-12-15
 */
package com.mijia.devicesim.ui;

import android.content.Context;
import android.content.SharedPreferences;

import com.mijia.devicesim.core.Log;
import com.mijia.devicesim.core.SimDevice;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * v562：把首页「撤销」栈落到磁盘上。
 *
 * <p>以前撤销栈只是一个内存 ArrayDeque：误删之后只要 App 被系统杀过（这个模块常年挂后台，
 * 太容易发生），撤销条就凭空消失，而隔壁「恢复上一版配置」却能跨重启用三份备份 —— 同一类
 * 「后悔药」两种寿命，用户根本猜不到哪一颗还在。这里把最近两步抄到 SharedPreferences，
 * 冷启动后仍可点。</p>
 *
 * <p>为什么只留两步：一条 undo 里可能带着整份设备序列（拖拽快照）和删掉的整台设备 JSON，
 * 五步全存会让文件到几百 KB。两步覆盖了「手滑删了/刚改错」这类真实场景，更早的还能靠
 * 三份上一版备份捞。</p>
 *
 * <p>序列化只依赖 did 与字段快照，不存对象引用：读回来照旧按 did 定位，和内存里的撤销
 * 走完全同一条 {@code doUndo()} 路径。</p>
 */
final class UndoStore {

    private UndoStore() {
    }

    private static final String PREFS = "undo_stack";
    private static final String KEY = "steps";
    /** 落盘步数上限。*/
    static final int PERSIST_DEPTH = 2;
    /** 单个快照超过这个体积就不落盘（设备特别多时，宁可不持久化也不写一堆字节）。*/
    private static final int MAX_BYTES = 512 * 1024;

    /** 一步操作 → JSON。字段名跟 BatchUndo 的字段一一对应。*/
    static JSONObject toJson(MainActivity.BatchUndo u) throws Exception {
        JSONObject o = new JSONObject();
        o.put("label", u.label);
        o.put("renamed", u.renamed);
        putMap(o, "rooms", u.rooms);
        putMap(o, "enabled", u.enabled);
        putMap(o, "models", u.models);
        putMap(o, "devicesBefore", u.devicesBefore);
        JSONArray removed = new JSONArray();
        for (SimDevice d : u.removed) removed.put(d.toJson());
        o.put("removed", removed);
        JSONArray at = new JSONArray();
        for (Integer i : u.removedAt) at.put(i == null ? 0 : i.intValue());
        o.put("removedAt", at);
        if (u.order != null) {
            JSONArray order = new JSONArray();
            for (SimDevice d : u.order) order.put(d.toJson());
            o.put("order", order);
        }
        if (!u.stateBefore.isEmpty()) {
            JSONObject sb = new JSONObject();
            for (Map.Entry<String, Map<String, Object>> e : u.stateBefore.entrySet()) {
                JSONObject one = new JSONObject();
                for (Map.Entry<String, Object> kv : e.getValue().entrySet()) {
                    one.put(kv.getKey(), kv.getValue() == null ? JSONObject.NULL : kv.getValue());
                }
                sb.put(e.getKey(), one);
            }
            o.put("stateBefore", sb);
        }
        if (u.restoreJson != null) o.put("restoreJson", u.restoreJson);
        if (u.restoreExtras != null) o.put("restoreExtras", u.restoreExtras);
        if (u.restoreVoice != null) o.put("restoreVoice", u.restoreVoice);
        o.put("voiceRemoved", u.voiceRemoved);
        return o;
    }

    private static void putMap(JSONObject o, String name, Map<String, ?> src) throws Exception {
        if (src == null || src.isEmpty()) return;
        JSONObject m = new JSONObject();
        for (Map.Entry<String, ?> e : src.entrySet()) {
            m.put(e.getKey(), e.getValue() == null ? JSONObject.NULL : e.getValue());
        }
        o.put(name, m);
    }

    /** JSON → 一步操作；坏数据返回 null，不让一条坏记录把整栈读废。*/
    static MainActivity.BatchUndo fromJson(JSONObject o) {
        if (o == null) return null;
        try {
            MainActivity.BatchUndo u = new MainActivity.BatchUndo(o.optString("label", "上次操作"));
            u.renamed = o.optBoolean("renamed", false);
            readInto(o.optJSONObject("rooms"), u.rooms);
            JSONObject en = o.optJSONObject("enabled");
            if (en != null) {
                java.util.Iterator<String> it = en.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    u.enabled.put(k, en.optBoolean(k, true));
                }
            }
            readInto(o.optJSONObject("models"), u.models);
            readInto(o.optJSONObject("devicesBefore"), u.devicesBefore);
            JSONArray removed = o.optJSONArray("removed");
            JSONArray removedAt = o.optJSONArray("removedAt");
            if (removed != null) {
                for (int i = 0; i < removed.length(); i++) {
                    JSONObject d = removed.optJSONObject(i);
                    if (d == null) continue;
                    u.removed.add(SimDevice.fromJson(d));
                    int at = removedAt != null ? removedAt.optInt(i, 0) : 0;
                    u.removedAt.add(at);
                }
            }
            JSONArray order = o.optJSONArray("order");
            if (order != null) {
                u.order = new ArrayList<SimDevice>();
                for (int i = 0; i < order.length(); i++) {
                    JSONObject d = order.optJSONObject(i);
                    if (d != null) u.order.add(SimDevice.fromJson(d));
                }
            }
            JSONObject sb = o.optJSONObject("stateBefore");
            if (sb != null) {
                java.util.Iterator<String> it = sb.keys();
                while (it.hasNext()) {
                    String did = it.next();
                    JSONObject one = sb.optJSONObject(did);
                    if (one == null) continue;
                    Map<String, Object> vals = new LinkedHashMap<String, Object>();
                    java.util.Iterator<String> k2 = one.keys();
                    while (k2.hasNext()) {
                        String k = k2.next();
                        vals.put(k, one.opt(k));
                    }
                    u.stateBefore.put(did, vals);
                }
            }
            if (o.has("restoreJson")) u.restoreJson = o.optString("restoreJson", null);
            if (o.has("restoreExtras")) u.restoreExtras = o.optString("restoreExtras", null);
            if (o.has("restoreVoice")) u.restoreVoice = o.optString("restoreVoice", null);
            u.voiceRemoved = o.optBoolean("voiceRemoved", false);
            return u;
        } catch (Throwable t) {
            Log.v("撤销快照读回失败: " + t);
            return null;
        }
    }

    private static void readInto(JSONObject src, Map<String, String> dst) {
        if (src == null) return;
        java.util.Iterator<String> it = src.keys();
        while (it.hasNext()) {
            String k = it.next();
            dst.put(k, src.optString(k, null));
        }
    }

    /** 栈（新→旧）写盘；只存前 {@link #PERSIST_DEPTH} 步，超体积就算了。*/
    static void save(Context ctx, Iterable<MainActivity.BatchUndo> stack) {
        if (ctx == null || stack == null) return;
        try {
            JSONArray arr = new JSONArray();
            int n = 0;
            for (MainActivity.BatchUndo u : stack) {
                if (n++ >= PERSIST_DEPTH) break;
                arr.put(toJson(u));
            }
            String json = arr.toString();
            if (json.getBytes("UTF-8").length > MAX_BYTES) {
                prefs(ctx).edit().remove(KEY).apply();
                return;
            }
            prefs(ctx).edit().putString(KEY, json).apply();
        } catch (Throwable t) {
            Log.v("撤销快照写盘跳过: " + t);
        }
    }

    /** 读回上次进程留下的撤销栈（新→旧）；没有或全坏返回空表。*/
    static List<MainActivity.BatchUndo> load(Context ctx) {
        List<MainActivity.BatchUndo> out = new ArrayList<MainActivity.BatchUndo>();
        if (ctx == null) return out;
        try {
            String json = prefs(ctx).getString(KEY, null);
            if (json == null || json.trim().isEmpty()) return out;
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                MainActivity.BatchUndo u = fromJson(arr.optJSONObject(i));
                if (u != null && !u.isEmpty()) out.add(u);
            }
        } catch (Throwable t) {
            Log.v("撤销快照读取失败: " + t);
        }
        return out;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}