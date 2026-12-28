package cn.jinkra.chat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.slf4j.Logger;

/** 代理这一半：把一个子服的公屏聊天发给其他子服的人；没有 TrChat 的子服由这里排版，格式和 TrChat 的一样。 */
public final class JinkraChatProxy {
    private static final MinecraftChannelIdentifier CHANNEL = MinecraftChannelIdentifier.create("jinkra", "chat");
    private static final String NAMES = """
        # 聊天最前面的子服标签，括号也写在这里。格式：代理里的名字=MiniMessage 文字，改完立即生效。大厅和创造服自己的写法在 TrChat 的 channels/Normal.yml
        lobby=<b><gradient:#38F2B0:#12A5C9>[大厅]
        creative=<b><gradient:#3FC5FF:#5A6BFF>[创造服]
        bingo=<b><gradient:#FFD54A:#FF6B4A>[Bingo]
        iwmc=<b><gradient:#FF8AD8:#8B5CFF>[IWMC]
        """;
    private final Path names = Path.of("plugins", "jinkra-chat", "names.txt").toAbsolutePath();
    private static final String REPLACE = """
        # 没有 TrChat 的子服，聊天里符合正则的部分换成指定的文字，私聊也换。格式：MiniMessage 文字=正则，一行一条，改完立即生效。有 TrChat 的子服写在它的 function.yml
        # <light_purple>:)=(?i)\\bsmile\\b
        """;
    private record Rule(Pattern find, Component to) { }
    private final Path replace = names.resolveSibling("replace.txt");
    private volatile FileTime read;
    private volatile List<Rule> rules = List.of();
    private final ProxyServer proxy;
    private final Logger log;

    @Inject public JinkraChatProxy(ProxyServer proxy, Logger log) { this.proxy = proxy; this.log = log; }

    @Subscribe public void onStart(ProxyInitializeEvent e) { proxy.getChannelRegistrar().register(CHANNEL); }

    @Subscribe public void onMessage(PluginMessageEvent e) {
        if (!e.getIdentifier().equals(CHANNEL)) return;
        e.setResult(PluginMessageEvent.ForwardResult.handled()); // 玩家自己发来的一律不理，也不往下传，免得有人冒充别人说话
        if (!(e.getSource() instanceof ServerConnection from)) return;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(e.getData()))) {
            Player p = from.getPlayer();
            String server = from.getServerInfo().getName();
            switch (in.readUTF()) {
                case "chat" -> {
                    JsonElement json = JsonParser.parseString(in.readUTF());
                    visit(json, server);
                    send(json, to -> !to.getCurrentServer().map(s -> s.getServerInfo().getName().equals(server)).orElse(false));
                }
                case "plain" -> send(line(p, server, in.readUTF(), in.readUTF()), to -> true);
                case "tell" -> tell(p, in.readUTF(), in.readUTF());
                default -> { }
            }
        } catch (IOException | RuntimeException x) { log.warn("一条聊天没转发出去：{}", x.toString()); }
    }

    private void send(JsonElement json, Predicate<Player> who) {
        Component full = GsonComponentSerializer.gson().deserializeFromTree(json), bare = Heads.in(json) ? GsonComponentSerializer.gson().deserializeFromTree(Heads.strip(json.deepCopy())) : full;
        for (Player to : proxy.getAllPlayers()) if (who.test(to)) to.sendMessage(to.getProtocolVersion().getProtocol() >= Heads.SINCE && to.getUniqueId().getMostSignificantBits() != 0 ? full : bare);
    }

    /** 传送指令只在同一个服有用，别的服的人看到时换成“前往那个服” */
    private void visit(JsonElement e, String server) {
        if (e.isJsonArray()) { e.getAsJsonArray().forEach(x -> visit(x, server)); return; }
        if (!e.isJsonObject()) return;
        JsonObject o = e.getAsJsonObject();
        for (String k : new String[]{"click_event", "clickEvent"}) if (o.has(k) && o.get(k).toString().matches(".*\"/(tpa|goto) .*")) {
            JsonObject t = GsonComponentSerializer.gson().serializeToTree(visitable(server)).getAsJsonObject();
            for (String x : new String[]{"click_event", "clickEvent", "hover_event", "hoverEvent"}) { o.remove(x); if (t.has(x)) o.add(x, t.get(x)); }
        }
        if (o.has("extra")) visit(o.get("extra"), server);
    }

    private Component visitable(String server) {
        return Component.text("").clickEvent(ClickEvent.runCommand("/server " + server)).hoverEvent(HoverEvent.showText(Component.text("点一下前往 ", NamedTextColor.GRAY).append(name(server))));
    }

    private JsonElement line(Player p, String server, String message, String skin) {
        Component tag = visitable(server).append(name(server)).append(Component.text(" ", NamedTextColor.GRAY)).append(prefix(p)).append(Component.text(" ┃", TextColor.color(0x77777F)));
        Component who = Component.text(p.getUsername(), NamedTextColor.GRAY).clickEvent(ClickEvent.suggestCommand("/tell " + p.getUsername() + " ")).hoverEvent(HoverEvent.showText(Component.text("点击与他私信", NamedTextColor.YELLOW)));
        JsonArray all = new JsonArray();
        all.add(tree(tag)); all.add(tree(Component.text(" ")));
        all.add(Heads.head(p.getUsername(), skin)); all.add(tree(Component.text(" ")));
        all.add(tree(who)); all.add(tree(Component.text(": ", NamedTextColor.GRAY))); all.add(tree(body(message)));
        JsonObject o = new JsonObject(); o.addProperty("text", ""); o.add("extra", all);
        return o;
    }

    /** 说的话。JinkraFilter 打码用的 ✱ 换个颜色，和 TrChat 的 function.yml 里 censor 那一段一样 */
    private Component body(String message) {
        Component c = Component.text(message, NamedTextColor.WHITE);
        for (Rule r : rules()) c = c.replaceText(b -> b.match(r.find).replacement(r.to));
        return c.replaceText(b -> b.matchLiteral("✱").replacement(Component.text("✱", TextColor.color(0xFF7A8C))));
    }

    /** replace.txt 里的规则，文件改过才重新读；写错的那一行跳过，不影响聊天 */
    private List<Rule> rules() {
        try {
            if (!Files.exists(replace)) { Files.createDirectories(replace.getParent()); Files.writeString(replace, REPLACE); }
            FileTime now = Files.getLastModifiedTime(replace);
            if (now.equals(read)) return rules;
            List<Rule> all = new ArrayList<>();
            for (String l : Files.readAllLines(replace)) {
                int i = l.indexOf('=');
                if (l.startsWith("#") || i < 1) continue;
                try { all.add(new Rule(Pattern.compile(l.substring(i + 1)), MiniMessage.miniMessage().deserialize(l.substring(0, i)))); }
                catch (RuntimeException x) { log.warn("replace.txt 有一行写错了，已跳过：{}", x.getMessage()); }
            }
            rules = all; read = now;
        } catch (IOException x) { log.warn("读不到 replace.txt：{}", x.toString()); }
        return rules;
    }

    private static JsonElement tree(Component c) { return GsonComponentSerializer.gson().serializeToTree(c); }

    private void tell(Player from, String target, String message) {
        Player to = proxy.getPlayer(target).orElse(null);
        if (to == null) { from.sendMessage(Component.text("玩家 " + target + " 不在线", NamedTextColor.RED)); return; }
        from.sendMessage(whisper("你", to.getUsername(), to.getUsername(), message));
        if (to != from) to.sendMessage(whisper(from.getUsername(), "你", from.getUsername(), message));
    }

    private Component whisper(String a, String b, String reply, String message) {
        return Component.text("[", NamedTextColor.DARK_GRAY).append(Component.text(a, NamedTextColor.GREEN)).append(Component.text(" ➦ ", NamedTextColor.GRAY)).append(Component.text(b, NamedTextColor.GREEN))
            .append(Component.text("] ")).append(body(message)).clickEvent(ClickEvent.suggestCommand("/tell " + reply + " ")).hoverEvent(HoverEvent.showText(Component.text("点击回复", NamedTextColor.YELLOW)));
    }

    private Component name(String server) {
        try {
            if (!Files.exists(names)) { Files.createDirectories(names.getParent()); Files.writeString(names, NAMES); }
            for (String l : Files.readAllLines(names)) if (l.startsWith(server + "=")) return MiniMessage.miniMessage().deserialize(l.substring(server.length() + 1));
        } catch (IOException | RuntimeException x) { log.warn("读不到子服名字：{}", x.toString()); }
        return Component.text(server);
    }

    /** 代理上 LuckPerms 里的称号 */
    private Component prefix(Player p) {
        if (!proxy.getPluginManager().isLoaded("luckperms")) return Component.empty();
        var user = net.luckperms.api.LuckPermsProvider.get().getUserManager().getUser(p.getUniqueId());
        String s = user == null ? null : user.getCachedData().getMetaData().getPrefix();
        return s == null ? Component.empty() : LegacyComponentSerializer.builder().character('&').hexColors().build().deserialize(s.replace('§', '&'));
    }
}
