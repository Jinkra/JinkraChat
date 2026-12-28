package cn.jinkra.chat;

import com.destroystokyo.paper.profile.ProfileProperty;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import io.papermc.paper.event.player.AsyncChatEvent;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * 子服这一半：把公屏聊天交给代理转发到所有子服。
 * 有 TrChat 的服照旧由 TrChat 显示，这里只把显示好的那一条再给代理一份；没有 TrChat 的服整条交给代理来发，
 * 顺便避开原版签名聊天经过代理后客户端显示的“聊天验证错误”。
 */
public final class JinkraChat extends JavaPlugin implements Listener {
    private static final String CHANNEL = "jinkra:chat", TR = "me.arasple.mc.trchat.";
    private Plugin tr;
    private boolean warned;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getServer().getMessenger().registerOutgoingPluginChannel(this, CHANNEL);
        getServer().getPluginManager().registerEvents(this, this);
        tr = getServer().getPluginManager().getPlugin("TrChat");
        if (tr == null) return;
        try {
            hook("TrChatSendEvent", this::onSend);
            hook("TrChatReceiveEvent", this::onReceive);
        } catch (ReflectiveOperationException x) { getLogger().severe("接不上 TrChat，聊天不互通：" + x); }
    }

    private interface Step { void run(Event e) throws ReflectiveOperationException; }
    private void hook(String name, Step step) throws ReflectiveOperationException {
        Class<? extends Event> type = tr.getClass().getClassLoader().loadClass(TR + "api.event." + name).asSubclass(Event.class);
        getServer().getPluginManager().registerEvent(type, this, EventPriority.HIGHEST, (l, e) -> {
            if (type.isInstance(e)) try { step.run(e); } catch (ReflectiveOperationException | RuntimeException x) { // 出错就按 TrChat 原样发，不影响本服聊天
                if (!warned) getLogger().warning(name + " 没处理好：" + x + (x.getCause() == null ? "" : "，" + x.getCause()));
                warned = true;
            }
        }, this, true);
    }

    /** TrChat 准备好一条消息，还没发。频道不在名单里的（私聊、管理频道）绝不转发 */
    private void onSend(Event e) throws ReflectiveOperationException {
        Player p = (Player) get(e, "getPlayer");
        JsonElement json = json(get(e, "getComponent"));
        if (Heads.in(json)) { Heads.fill(json, p.getName(), skin(p)); set(e, "setComponent", json); }
        if (getConfig().getStringList("channels").contains((String) get(get(e, "getChannel"), "getId"))) send(p, "chat", json.toString());
    }

    /** 发给某一个人之前：他的客户端不认识头像就去掉 */
    private void onReceive(Event e) throws ReflectiveOperationException {
        if (get(e, "getReceiver") instanceof Player p && knows(p)) return;
        JsonElement json = json(get(e, "getMessage"));
        if (Heads.in(json)) set(e, "setMessage", Heads.strip(json));
    }

    private static JsonElement json(Object component) throws ReflectiveOperationException { return JsonParser.parseString((String) get(component, "toRawMessage")); }
    private static Object get(Object on, String method) throws ReflectiveOperationException {
        Method m = on.getClass().getMethod(method); m.setAccessible(true); return m.invoke(on);
    }
    private void set(Event e, String method, JsonElement json) throws ReflectiveOperationException {
        Class<?> c = tr.getClass().getClassLoader().loadClass(TR + "taboolib.module.chat.Components");
        Object now = c.getMethod("parseRaw", String.class).invoke(c.getField("INSTANCE").get(null), json.toString());
        for (Method m : e.getClass().getMethods()) if (m.getName().equals(method)) m.invoke(e, now);
    }

    private static boolean knows(Player p) {
        if (p.getUniqueId().getMostSignificantBits() == 0) return false; // 基岩版玩家
        Plugin via = Bukkit.getPluginManager().getPlugin("ViaVersion");
        if (via == null) return true;
        try {
            ClassLoader l = via.getClass().getClassLoader();
            Object api = l.loadClass("com.viaversion.viaversion.api.Via").getMethod("getAPI").invoke(null);
            return (int) l.loadClass("com.viaversion.viaversion.api.ViaAPI").getMethod("getPlayerVersion", UUID.class).invoke(api, p.getUniqueId()) >= Heads.SINCE;
        } catch (ReflectiveOperationException x) { return false; }
    }

    // ---------- 没有 TrChat 的服 ----------

    // 用 HIGHEST：脏话拦截、AuthMe、Bingo 的队伍聊天都先处理完，被它们取消的不管
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        if (tr != null) return;
        e.setCancelled(true);
        plain(e.getPlayer(), PlainTextComponentSerializer.plainText().serialize(e.message()));
    }

    private void plain(Player p, String message) {
        getLogger().info(p.getName() + ": " + message);
        send(p, "plain", message, skin(p));
    }

    /** 私聊：对方在本服而且有 TrChat，就让 TrChat 发；其他情况由代理送到对方所在的服 */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        String[] a = e.getMessage().substring(1).split(" +", 3);
        String name = a[0].toLowerCase(Locale.ROOT).replaceFirst("^.*:", "");
        List<String> tell = getConfig().getStringList("private-commands");
        if (tell.contains(name) && a.length == 3 && !a[1].startsWith("@")) {
            boolean here = Bukkit.getPlayerExact(a[1]) != null;
            if (tr != null && here) return;
            e.setCancelled(true);
            if (!here && !e.getPlayer().hasPermission("trchat.private")) { // 和 TrChat 的私聊用同一个权限，不能靠换服绕过去
                e.getPlayer().sendMessage(Component.text(tr == null ? "他不在这个服，你没有跨服私聊的权限" : "你没有私聊的权限", NamedTextColor.RED));
                return;
            }
            getLogger().info(e.getPlayer().getName() + " -> " + a[1] + ": " + a[2]);
            send(e.getPlayer(), "tell", a[1], a[2]);
        } else if (name.equals("me") && a.length > 1 && tr == null) {
            e.setCancelled(true);
            plain(e.getPlayer(), e.getMessage().substring(1).split(" +", 2)[1]);
        }
    }

    private static String skin(Player p) {
        for (ProfileProperty x : p.getPlayerProfile().getProperties()) if (x.getName().equals("textures")) return Heads.small(x.getValue());
        return "";
    }

    private void send(Player p, String... parts) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream(); DataOutputStream o = new DataOutputStream(b);
            for (String s : parts) o.writeUTF(s);
            p.sendPluginMessage(this, CHANNEL, b.toByteArray());
        } catch (IOException | RuntimeException x) { getLogger().warning("没转发出去：" + x); }
    }
}
