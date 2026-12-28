# JinkraChat

群组服聊天互通：公屏跨服显示、跨服私聊、名字旁显示头像。

## 要求

- 子服：Paper 1.20 以上（Leaf、Purpur 等同系核心也可以），Java 17 以上
- 代理：Velocity 4.4.1
- 可选：TrChat 2.4.9、ViaVersion、LuckPerms

## 说明

子服和代理用**同一个 jar**，都要装。

- 任何一个子服的公屏，其他子服都能看到。
- 装了 TrChat 的子服照旧由 TrChat 显示；没装的由代理排成同样的格式，顺便避开经过代理后出现的“聊天验证错误”。
- `/tell` 可以发给别的子服的人，需要 `trchat.private` 权限。
- 名字旁边显示头像。1.21.9 以前的 Java 客户端和基岩版不支持，会自动去掉。
- 点别的子服的人说的话，可以直接前往那个子服。

| 文件 | 作用 | 生效 |
| --- | --- | --- |
| 子服 `plugins/JinkraChat/config.yml` | 哪些 TrChat 频道互通，哪些是私聊指令 | 重启子服 |
| 代理 `plugins/jinkra-chat/names.txt` | 聊天最前面的子服名字 | 立即 |
| 代理 `plugins/jinkra-chat/replace.txt` | 没装 TrChat 的子服，聊天和跨服私聊里符合正则的部分换成指定的文字 | 立即 |

- 只转发 `channels` 里写的频道，**私聊和管理频道不要写进去**。
- TrChat 的 `Normal.yml` 里不要开 `Proxy: true`，否则会显示两遍。
- 想在 TrChat 里显示头像，在 `Normal.yml` 的格式里加一段 `head: { head: '%player_uuid%' }`。没装本插件时不要加，旧客户端认不出。
- `replace.txt` 一行一条，格式是 `MiniMessage 文字=正则`，比如 `<light_purple>:)=(?i)\bsmile\b`。写错的那一行会跳过，不影响聊天。装了 TrChat 的子服，公屏的替换写在 TrChat 自己的 `function.yml` 里。
- 消息里的 `✱` 会显示成珊瑚红，这是给 [JinkraFilter](https://github.com/Jinkra/JinkraFilter) 打码用的。

## 安装

从 [Releases](https://github.com/Jinkra/JinkraChat/releases) 下载 `JinkraChat.jar`，放进**每个子服和代理**的 `plugins` 文件夹，全部重启。

## 编译

需要 JDK 25 以上。把依赖放进 `libs` 文件夹：

- `libraries`：启动过一次的 Paper 或 Leaf 1.21.11 服务端生成的依赖文件夹，整个复制过来
- `velocity-4.4.1-*.jar`
- `LuckPerms-Bukkit-*.jar`

```powershell
powershell -ExecutionPolicy Bypass -File build.ps1 -Jdk "JDK 所在的文件夹"
```

成品是 `dist\JinkraChat.jar`。

© Made by [Jinkra](https://jinkra.slatt.cn)
