# Chat backend API

The package is independent of Minecraft and rendering. `ChatService.getInstance()` is the application singleton. The Client lifecycle supplies `sigma5` as the local root, imports the initial `FriendManager.pureTextFriends` snapshot only when `chat.json` does not yet exist, supplies the Minecraft **username only**, and calls `shutdown()` on exit. IRC contact edits never write back to combat friends.

```java
public enum ChatChannel { VANILLA, WORLD, PARTY, FRIENDS, CLIENT }
// Each enum value has String displayName().
public record ChatMessage(long id, ChatChannel channel, String conversation,
                          String sender, String text, long timestamp, boolean outgoing) {}

ChatService service = ChatService.getInstance();
service.initialize(Path root, List<String> initialFriends); // throws IOException
service.initialize(Path root, List<String> initialFriends, String initialNickname); // throws IOException

// Public records nested in ChatService (use ChatService.Settings / ChatService.Friend):
public record Settings(String host, int port, boolean tls, String nickname,
                       String worldChannel, String partyChannel) {}
public record Friend(String nickname, String group, boolean online, int unread) {}
```

`settings()` returns an immutable snapshot. Initial host is empty, port is 6697, TLS is enabled, World is `#world`, and Party is empty. No service address is built in and initialization never connects. Only explicit `connect()` opens a connection. There is no automatic reconnect. TLS uses the JVM trust store and verifies both certificate chain and hostname. Plaintext requires an explicit `tls=false` setting. Password/SASL credentials are not collected, sent, or persisted.

- `void configure(Settings) throws IOException` saves atomically. A changed setting disconnects the previous session; saving never connects. An unchanged setting is a no-op.
- `void setPartyChannel(String) throws IOException` updates Party through the same configuration path. Reconnect explicitly to JOIN the new channel. Party is an ordinary IRC channel; no private access or invite guarantee is implied.
- `void connect()`, `void disconnect()`, `void shutdown()`. `shutdown()` is terminal and belongs to the application exit hook, not the chat-window close action.
- `boolean isInitialized()`, `isConnected()`, `isConnecting()`; `String connectionStatus()`, `lastError()`, `currentNickname()`; `long revision()`.
- `boolean send(ChatChannel, String peer, String text)`: validates synchronously and throws `IllegalArgumentException` / `IllegalStateException` for invalid, offline, unjoined, or full-queue sends. **True means queued, not delivered.** An outgoing `ChatMessage` appears only after the current connection successfully writes and flushes the complete IRC line. A failure/timeout produces no success echo. Server delivery errors update `lastError()`; IRC PRIVMSG has no recipient acknowledgement.
- `List<ChatMessage> messages(ChatChannel, String peer)` returns oldest-to-newest immutable history. `peer=null` aggregates the selected category. Private messages use `FRIENDS`, with the other nickname as `conversation`; channel messages use the configured channel as `conversation`. `timestamp` is epoch milliseconds. `VANILLA` is owned by the game HUD and is never sent through IRC.
- `List<ChatMessage> drainHudMessages()` consumes an independent bounded queue. It never removes window history. `void publishClient(String)` adds a `CLIENT` notification to history and this queue; it never touches the HUD directly.
- `List<Friend> friends()`, `List<String> groups()`, `conversations()`. Unknown direct-message senders remain accessible through `conversations()` and `messages(FRIENDS, peer)` without being added as friends.
- `void addFriend(String nickname, String group)`, `removeFriend(String)`, `createGroup(String)`, `moveFriend(String, String)` all throw `IOException` on persistence failure. Changes are published only after persistence succeeds.
- `void markRead(ChatChannel, String peer)` clears a private conversation; null peer clears all private unread counters. `int unread(String peer)` includes unknown senders. Reading history itself does not mark it read.
- `Set<String> onlineUsers()`, `partyMembers()`, `joinedChannels()` contain only server-confirmed state for the current connection. Channel NAMES is published as a complete roster at `366`; JOIN/PART/QUIT/KICK/NICK update membership. Online contacts mean observed shared-channel membership, not an authoritative whole-network online list.

Nickname and channel comparisons use RFC1459 case folding, including `[]\\^` equivalence to `{}|~`. A server NICK event migrates contacts, unread counts, presence, and private history to the new nickname. Queues and callbacks are bound to a connection generation; callbacks, failures, and late writes from a replaced connection cannot mutate its successor.

Limits: IRC lines are at most **512 UTF-8 bytes including CRLF**, with malformed Unicode, NUL, and newline injection rejected. History is capped at 200 messages per conversation and 1,000 globally; the HUD queue is capped at 1,000, queued user writes at 64, unread at 999, contacts at 1,000, groups at 100, and observed members per channel at 4,096. Registration/connect deadline is 15 seconds and write deadline is 10 seconds. Keepalive detects idle broken sockets. All network, sender, and timeout threads are daemon threads.

`chat.json` stores only settings, IRC groups, and IRC contacts. It is outside shareable module `Config` storage. Message text, unread counts, presence, and passwords are never persisted. A malformed existing settings file is preserved and initialization reports `IOException`.

Run the isolated fixture from the repository root in PowerShell, with the installed JDK17 and existing local Gson dependency:

```powershell
$gson = Join-Path $env:USERPROFILE '.m2\repository\com\google\code\gson\gson\2.8.9\gson-2.8.9.jar'
$sources = Get-ChildItem 'src/main/java/com/mentalfrostbyte/jello/managers/util/chat' -Filter '*.java' | ForEach-Object FullName
New-Item -ItemType Directory -Force 'target/chat-check' | Out-Null
& "$env:JAVA_HOME\bin\javac.exe" --release 17 -Xlint:all -encoding UTF-8 -cp $gson -d 'target/chat-check' $sources 'src/test/java/com/mentalfrostbyte/jello/managers/util/chat/ChatServiceCheck.java'
if ($LASTEXITCODE -ne 0) { throw 'Chat compile failed' }
& "$env:JAVA_HOME\bin\java.exe" -cp "target/chat-check;$gson" com.mentalfrostbyte.jello.managers.util.chat.ChatServiceCheck
if ($LASTEXITCODE -ne 0) { throw 'Chat fixture failed' }
```

The standalone main uses loopback IRC/TLS servers and fake blocked/failing outputs only. It generates short-lived test certificates with the JDK's `keytool` under a unique `target/chat-service-check-*` directory, never uses the user's chat settings, and never contacts a public server. Whole-project build and UI/runtime integration are separate checks.
