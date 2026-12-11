package com.mijia.devicesim.core;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** v535：详情页「模拟使用情况」的 HA 成功/失败统计。 */
public class CallStatsTest {

    private static JSONObject entry(long ts, String op, String model, String out) throws Exception {
        JSONObject o = new JSONObject();
        o.put("ts", ts);
        o.put("op", op);
        o.put("model", model);
        o.put("out", out);
        return o;
    }

    private static String log(Object... entries) throws Exception {
        JSONArray arr = new JSONArray();
        for (Object e : entries) arr.put(e);
        return arr.toString();
    }

    @Test
    public void countsOnlyHaEntriesOfThatModel() throws Exception {
        String raw = log(
                entry(1000, "HA", "dehumidifier.1", "ok"),
                entry(1001, "GET", "dehumidifier.1", "1"),
                entry(1002, "HA", "aircondition.1", "HTTP 500"));
        CallStats.Tally t = CallStats.ofModel(raw, "dehumidifier.1", 0L);
        assertEquals(1, t.total);
        assertEquals(0, t.failed);
    }

    @Test
    public void countsFailuresAndKeepsNewestReason() throws Exception {
        String raw = log(
                entry(1000, "HA", "m", "HTTP 401"),
                entry(1001, "HA", "m", "异常 timeout"),
                entry(1002, "HA", "m", "ok"));
        CallStats.Tally t = CallStats.ofModel(raw, "m", 0L);
        assertEquals(3, t.total);
        assertEquals(2, t.failed);
        assertEquals("异常 timeout", t.lastFail);
    }

    @Test
    public void sinceFiltersOldEntries() throws Exception {
        String raw = log(entry(100, "HA", "m", "HTTP 500"), entry(900, "HA", "m", "ok"));
        CallStats.Tally t = CallStats.ofModel(raw, "m", 500L);
        assertEquals(1, t.total);
        assertEquals(0, t.failed);
    }

    @Test
    public void brokenLogIsEmpty() {
        CallStats.Tally t = CallStats.ofModel("not json", "m", 0L);
        assertEquals(0, t.total);
        assertEquals(0, t.failed);
    }

    @Test
    public void describeKeepsOldShapeWhenNoFailure() {
        CallStats.Tally t = new CallStats.Tally();
        assertEquals("24 小时 12 次", CallStats.describe(12, t));
    }

    @Test
    public void describeAppendsFailure() {
        CallStats.Tally t = new CallStats.Tally();
        t.failed = 3;
        t.lastFail = "HTTP 401";
        String text = CallStats.describe(12, t);
        assertEquals("24 小时 12 次，失败 3（最近一次 HTTP 401）", text);
    }
}
