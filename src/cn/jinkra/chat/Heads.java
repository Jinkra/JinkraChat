package cn.jinkra.chat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** 聊天组件 JSON 里的玩家头像。1.21.9 以前的客户端和基岩版不认识，发给他们之前要去掉。 */
final class Heads {
    static final int SINCE = 773; // 1.21.9 的协议号

    /** skin 是 small() 的结果；没有皮肤就只写名字，由客户端自己查 */
    static JsonObject head(String name, String skin) {
        JsonObject o = new JsonObject(), h = new JsonObject();
        o.addProperty("name", name);
        if (!skin.isEmpty()) {
            JsonObject t = new JsonObject(); JsonArray a = new JsonArray();
            t.addProperty("name", "textures"); t.addProperty("value", skin); a.add(t);
            o.add("properties", a);
        }
        h.addProperty("object", "player"); h.add("player", o);
        return h;
    }

    /** 头像只用得到皮肤图的地址，签名、披风、时间都不带，省流量 */
    static String small(String textures) {
        try {
            String url = JsonParser.parseString(new String(Base64.getDecoder().decode(textures), StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("textures").getAsJsonObject("SKIN").get("url").getAsString();
            return Base64.getEncoder().encodeToString(("{\"textures\":{\"SKIN\":{\"url\":\"" + url + "\"}}}").getBytes(StandardCharsets.UTF_8));
        } catch (RuntimeException x) { return ""; }
    }

    static boolean is(JsonElement e) { return e.isJsonObject() && e.getAsJsonObject().has("player") && !e.getAsJsonObject().has("text"); }

    static boolean in(JsonElement e) {
        if (is(e)) return true;
        if (e.isJsonArray()) { for (JsonElement x : e.getAsJsonArray()) if (in(x)) return true; return false; }
        return e.isJsonObject() && e.getAsJsonObject().has("extra") && in(e.getAsJsonObject().get("extra"));
    }

    /** 把 TrChat 只写了 UUID 的头像换成带皮肤的 */
    static void fill(JsonElement e, String name, String skin) {
        if (is(e)) { JsonObject h = head(name, skin); e.getAsJsonObject().add("object", h.get("object")); e.getAsJsonObject().add("player", h.get("player")); }
        else if (e.isJsonArray()) e.getAsJsonArray().forEach(x -> fill(x, name, skin));
        else if (e.isJsonObject() && e.getAsJsonObject().has("extra")) fill(e.getAsJsonObject().get("extra"), name, skin);
    }

    /** 去掉头像和它后面的那个空格 */
    static JsonElement strip(JsonElement e) {
        if (is(e)) return JsonParser.parseString("{\"text\":\"\"}");
        if (e.isJsonArray()) {
            JsonArray r = new JsonArray(); boolean cut = false;
            for (JsonElement x : e.getAsJsonArray()) {
                if (cut && plain(x).equals(" ")) { cut = false; continue; }
                if (in(x) && plain(x).isEmpty()) { cut = true; continue; }
                r.add(strip(x));
            }
            if (r.size() == 0) r.add("");
            return r;
        }
        if (e.isJsonObject() && e.getAsJsonObject().has("extra")) e.getAsJsonObject().add("extra", strip(e.getAsJsonObject().get("extra")));
        return e;
    }

    private static String plain(JsonElement e) {
        if (e.isJsonPrimitive()) return e.getAsString();
        StringBuilder b = new StringBuilder();
        if (e.isJsonArray()) e.getAsJsonArray().forEach(x -> b.append(plain(x)));
        else { JsonObject o = e.getAsJsonObject(); if (o.has("text")) b.append(o.get("text").getAsString()); if (o.has("extra")) b.append(plain(o.get("extra"))); }
        return b.toString();
    }
}
