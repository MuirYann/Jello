package com.mentalfrostbyte.jello.managers.util.chat;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Explicitly connected standard IRC client. All accessors return immutable snapshots. Neither
 * message history nor credentials enter chat.json. This class has no Minecraft/GL dependency.
 * send() returns acceptance into a bounded queue; only a successful socket flush adds an echo.
 */
public final class ChatService {
    private static final int HISTORY_LIMIT = 1000;
    private static final int CONVERSATION_LIMIT = 200;
    private static final int CONTACT_LIMIT = 1000;
    private static final int GROUP_LIMIT = 100;
    private static final int MEMBER_LIMIT = 4096;
    private static final int UNREAD_LIMIT = 999;
    private static final String DEFAULT_GROUP = "Friends";
    private static final ChatService INSTANCE = new ChatService(15_000, 10_000);

    private final Object lock = new Object();
    private final ArrayList<ChatMessage> history = new ArrayList<>();
    private final ArrayDeque<ChatMessage> hudQueue = new ArrayDeque<>();
    private final LinkedHashMap<String, FriendState> friends = new LinkedHashMap<>();
    private final LinkedHashSet<String> groups = new LinkedHashSet<>();
    private final LinkedHashMap<String, Integer> unread = new LinkedHashMap<>();
    private final LinkedHashMap<String, ChannelState> channels = new LinkedHashMap<>();
    private final ThreadPoolExecutor connections;
    private final ThreadPoolExecutor writes;
    private final ScheduledExecutorService timers;
    private final int registrationTimeoutMillis;
    private final int writeTimeoutMillis;
    private Settings config = defaults("SigmaUser");
    private Path root;
    private Session session;
    private boolean initialized;
    private boolean closed;
    private boolean connected;
    private boolean connecting;
    private String status = "Not initialized";
    private String error = "";
    private long revision;
    private long generation;
    private long nextId;

    /** Package-private timeouts let the isolated fixture test deadlines without public servers. */
    ChatService(int registrationTimeoutMillis, int writeTimeoutMillis) {
        this.registrationTimeoutMillis = registrationTimeoutMillis;
        this.writeTimeoutMillis = writeTimeoutMillis;
        connections = new ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(2), daemonFactory("sigma-irc-connect"));
        writes = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(64), daemonFactory("sigma-irc-send"));
        ScheduledThreadPoolExecutor deadlines = new ScheduledThreadPoolExecutor(1, daemonFactory("sigma-irc-timeout"));
        deadlines.setRemoveOnCancelPolicy(true);
        timers = deadlines;
    }

    private static ThreadFactory daemonFactory(String name) {
        return task -> {
            Thread thread = new Thread(task, name);
            thread.setDaemon(true);
            return thread;
        };
    }

    public static ChatService getInstance() { return INSTANCE; }

    public record Settings(String host, int port, boolean tls, String nickname,
                           String worldChannel, String partyChannel) {
        public Settings {
            host = host == null ? "" : host.strip();
            nickname = nickname == null ? "" : nickname.strip();
            worldChannel = normalizeChannel(worldChannel);
            partyChannel = normalizeChannel(partyChannel);
            if (port < 1 || port > 65535) throw new IllegalArgumentException("IRC port must be 1-65535");
            if (host.length() > 253 || unsafe(host) || host.codePoints().anyMatch(Character::isWhitespace)
                    || !IrcProtocol.validUnicode(host) || host.indexOf('/') >= 0 || host.indexOf('\\') >= 0
                    || host.indexOf('@') >= 0 || host.indexOf('#') >= 0) {
                throw new IllegalArgumentException("Enter an IRC hostname or IP address, without a URL");
            }
            if (!IrcProtocol.validNickname(nickname)) throw new IllegalArgumentException("Invalid IRC nickname");
            if (!worldChannel.isEmpty() && fold(worldChannel).equals(fold(partyChannel))) {
                throw new IllegalArgumentException("World and Party must use different IRC channels");
            }
        }
    }

    public record Friend(String nickname, String group, boolean online, int unread) { }

    private record FriendState(String nickname, String group) { }

    private static final class ChannelState {
        final String name;
        final LinkedHashMap<String, String> members = new LinkedHashMap<>();
        LinkedHashMap<String, String> names = new LinkedHashMap<>();
        final LinkedHashSet<String> removedDuringNames = new LinkedHashSet<>();
        final LinkedHashMap<String, String> renamedDuringNames = new LinkedHashMap<>();
        ChannelState(String name) { this.name = name; }
    }

    private static final class Session {
        final long generation;
        final Settings settings;
        final Object outputLock = new Object();
        volatile Socket socket;
        volatile OutputStream output;
        volatile long lastReceived = System.nanoTime();
        volatile long pingSent;
        String nickname;
        ScheduledFuture<?> registrationTimeout;
        ScheduledFuture<?> keepAlive;
        Session(long generation, Settings settings) {
            this.generation = generation;
            this.settings = settings;
            this.nickname = settings.nickname();
        }
    }

    public void initialize(Path root, List<String> initialFriends) throws IOException {
        initialize(root, initialFriends, "SigmaUser");
    }

    /** root is the local sigma5 directory, not the shareable Config directory. */
    public void initialize(Path root, List<String> initialFriends, String initialNickname) throws IOException {
        if (root == null) throw new IllegalArgumentException("Chat settings directory is required");
        Path directory = root.toAbsolutePath().normalize();
        synchronized (lock) {
            if (closed) throw new IllegalStateException("Chat service has shut down");
            if (initialized) {
                if (!directory.equals(this.root)) throw new IllegalStateException("Chat service is already initialized");
                return;
            }
            Files.createDirectories(directory);
            this.root = directory;
            config = defaults(initialNickname(initialNickname));
            groups.add(DEFAULT_GROUP);
            Path file = directory.resolve("chat.json");
            boolean exists = Files.exists(file);
            if (exists) load(file);
            else {
                if (initialFriends != null) for (String name : initialFriends) {
                    if (IrcProtocol.validNickname(name) && friends.size() < CONTACT_LIMIT) {
                        friends.putIfAbsent(fold(name), new FriendState(name, DEFAULT_GROUP));
                    }
                }
                persist(config, friends, groups);
            }
            initialized = true;
            status = config.host().isEmpty() ? "IRC is not configured" : "Disconnected";
            revision++;
        }
    }

    private static Settings defaults(String nickname) {
        return new Settings("", 6697, true, nickname, "#world", "");
    }

    private static String initialNickname(String value) {
        if (IrcProtocol.validNickname(value)) return value;
        if (value == null || value.isBlank()) return "SigmaUser";
        StringBuilder safe = new StringBuilder("Sigma_");
        for (int i = 0; i < value.length() && safe.length() < 32; i++) {
            char c = value.charAt(i);
            if (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_') safe.append(c);
        }
        return safe.toString();
    }

    public Settings settings() { synchronized (lock) { return config; } }
    public boolean isInitialized() { synchronized (lock) { return initialized; } }
    public boolean isConnected() { synchronized (lock) { return connected; } }
    public boolean isConnecting() { synchronized (lock) { return connecting; } }
    public String connectionStatus() { synchronized (lock) { return status; } }
    public String lastError() { synchronized (lock) { return error; } }
    public long revision() { synchronized (lock) { return revision; } }
    public String currentNickname() { synchronized (lock) { return session == null ? config.nickname() : session.nickname; } }

    /** Saving settings never connects. A changed configuration disconnects the previous session. */
    public void configure(Settings next) throws IOException {
        if (next == null) throw new IllegalArgumentException("Settings are required");
        Session old;
        synchronized (lock) {
            requireInitialized();
            if (next.equals(config)) return;
            persist(next, friends, groups);
            old = detachLocked();
            config = next;
            error = "";
            status = next.host().isEmpty() ? "IRC is not configured" : "Disconnected";
            revision++;
        }
        closeSession(old);
    }

    public void setPartyChannel(String channel) throws IOException {
        Settings current = settings();
        configure(new Settings(current.host(), current.port(), current.tls(), current.nickname(), current.worldChannel(), channel));
    }

    public void connect() {
        synchronized (lock) {
            requireInitialized();
            if (connected || connecting) return;
            if (config.host().isEmpty()) {
                error = "Set an IRC server host before connecting.";
                status = "IRC host is not configured";
                revision++;
                return;
            }
            Session next = new Session(++generation, config);
            session = next;
            connected = false;
            connecting = true;
            error = "";
            status = "Connecting";
            revision++;
            next.registrationTimeout = timers.schedule(() -> fail(next, "IRC connection/registration timed out"),
                    registrationTimeoutMillis, TimeUnit.MILLISECONDS);
            try { connections.execute(() -> runConnection(next)); }
            catch (RejectedExecutionException rejected) { fail(next, "Previous IRC connection is still stopping; try again shortly"); }
        }
    }

    public void disconnect() {
        Session old;
        synchronized (lock) {
            old = detachLocked();
            status = initialized ? "Disconnected" : "Not initialized";
            error = "";
            revision++;
        }
        closeSession(old);
    }

    /** Terminal lifecycle hook. All transport, timeout, and sender threads are also daemon threads. */
    public void shutdown() {
        Session old;
        synchronized (lock) {
            if (closed) return;
            closed = true;
            old = detachLocked();
            status = "Disconnected";
            error = "";
            revision++;
        }
        closeSession(old);
        connections.shutdownNow();
        writes.shutdownNow();
        timers.shutdownNow();
    }

    private void requireInitialized() {
        if (!initialized) throw new IllegalStateException("Chat settings are not initialized");
        if (closed) throw new IllegalStateException("Chat service has shut down");
    }

    private boolean currentLocked(Session expected) {
        return expected != null && session == expected && expected.generation == generation;
    }

    private Session detachLocked() {
        Session old = session;
        generation++;
        session = null;
        connected = false;
        connecting = false;
        channels.clear();
        writes.getQueue().clear();
        return old;
    }

    private void runConnection(Session active) {
        Socket raw = new Socket();
        try {
            synchronized (lock) {
                if (!currentLocked(active)) { close(raw); return; }
                active.socket = raw;
            }
            raw.connect(new InetSocketAddress(active.settings.host(), active.settings.port()), registrationTimeoutMillis);
            raw.setTcpNoDelay(true);
            Socket transport = raw;
            if (active.settings.tls()) {
                SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                        .createSocket(raw, active.settings.host(), active.settings.port(), true);
                SSLParameters parameters = ssl.getSSLParameters();
                parameters.setEndpointIdentificationAlgorithm("HTTPS");
                ssl.setSSLParameters(parameters);
                ssl.setSoTimeout(registrationTimeoutMillis);
                synchronized (lock) {
                    if (!currentLocked(active)) { close(ssl); return; }
                    active.socket = ssl;
                }
                ssl.startHandshake(); // Default JVM trust store, chain validation AND hostname verification.
                ssl.setSoTimeout(0);
                transport = ssl;
            }
            synchronized (lock) {
                if (!currentLocked(active)) return;
                active.output = new BufferedOutputStream(transport.getOutputStream());
                status = "Registering";
                revision++;
            }
            write(active, "NICK " + active.nickname);
            write(active, "USER " + active.nickname + " 0 * :Sigma IRC");
            BufferedInputStream input = new BufferedInputStream(transport.getInputStream(), 2048);
            String line;
            while ((line = IrcProtocol.readLine(input)) != null) {
                active.lastReceived = System.nanoTime();
                handle(active, IrcProtocol.parse(line));
                synchronized (lock) { if (!currentLocked(active)) return; }
            }
            fail(active, "IRC connection closed");
        } catch (IOException | RuntimeException failure) {
            fail(active, safeError(failure));
        } finally {
            close(active.socket);
            close(raw);
        }
    }

    private void write(Session active, String line) throws IOException {
        IrcProtocol.validateWireLine(line);
        synchronized (active.outputLock) {
            OutputStream output;
            synchronized (lock) {
                if (!currentLocked(active) || active.output == null) throw new IOException("IRC connection was replaced");
                output = active.output;
            }
            ScheduledFuture<?> timeout = timers.schedule(() -> fail(active, "IRC write timed out"),
                    writeTimeoutMillis, TimeUnit.MILLISECONDS);
            try {
                output.write((line + "\r\n").getBytes(StandardCharsets.UTF_8));
                output.flush();
            } finally { timeout.cancel(false); }
        }
    }

    private void fail(Session active, String message) {
        synchronized (lock) {
            if (!currentLocked(active)) return;
            detachLocked();
            error = cleanStatus(message);
            status = error;
            revision++;
        }
        closeSession(active);
    }

    private static void closeSession(Session active) {
        if (active == null) return;
        if (active.registrationTimeout != null) active.registrationTimeout.cancel(false);
        if (active.keepAlive != null) active.keepAlive.cancel(false);
        close(active.socket);
    }

    private void handle(Session active, IrcProtocol.Line line) throws IOException {
        List<String> response = new ArrayList<>();
        String fatal = null;
        synchronized (lock) {
            if (!currentLocked(active)) return;
            List<String> p = line.parameters();
            String nick = line.nick();
            switch (line.command()) {
                case "PING" -> {
                    if (!p.isEmpty()) response.add("PONG :" + p.get(p.size() - 1));
                }
                case "PONG" -> active.pingSent = 0;
                case "001" -> {
                    if (!connecting || p.isEmpty() || !IrcProtocol.validNickname(p.get(0))) break;
                    active.nickname = p.get(0);
                    connected = true;
                    connecting = false;
                    status = "Connected";
                    error = "";
                    active.registrationTimeout.cancel(false);
                    active.keepAlive = timers.scheduleWithFixedDelay(() -> keepAlive(active), 15, 15, TimeUnit.SECONDS);
                    if (!active.settings.worldChannel().isEmpty()) response.add("JOIN " + active.settings.worldChannel());
                    if (!active.settings.partyChannel().isEmpty()) response.add("JOIN " + active.settings.partyChannel());
                    revision++;
                }
                case "ERROR" -> fatal = p.isEmpty() ? "IRC server error" : p.get(p.size() - 1);
                case "432", "433", "436", "451", "462", "464", "465", "466" ->
                        fatal = "IRC " + line.command() + ": " + (p.isEmpty() ? "registration rejected" : p.get(p.size() - 1));
                case "403", "405", "471", "473", "474", "475", "476", "477", "489" -> {
                    if (p.size() > 1) channels.remove(fold(p.get(1)));
                    error = "IRC " + line.command() + ": " + (p.isEmpty() ? "channel join rejected" : p.get(p.size() - 1));
                    status = connected ? "Connected; channel join failed" : status;
                    revision++;
                }
                case "401", "404", "407", "411", "412" -> {
                    error = "IRC " + line.command() + ": " + (p.isEmpty() ? "message rejected" : p.get(p.size() - 1));
                    revision++;
                }
                case "JOIN" -> {
                    if (!connected || p.isEmpty() || !IrcProtocol.validNickname(nick)) break;
                    for (String channel : p.get(0).split(",")) {
                        if (classification(channel, active.settings) == null) continue;
                        String key = fold(channel);
                        if (fold(nick).equals(fold(active.nickname))) channels.put(key, new ChannelState(channel));
                        ChannelState state = channels.get(key);
                        if (state != null) addMember(state, nick);
                    }
                    revision++;
                }
                case "PART" -> {
                    if (p.isEmpty()) break;
                    for (String channel : p.get(0).split(",")) part(active, nick, channel);
                    revision++;
                }
                case "KICK" -> {
                    if (p.size() < 2) break;
                    for (String victim : p.get(1).split(",")) part(active, victim, p.get(0));
                    if (fold(p.get(1)).equals(fold(active.nickname))) error = "Removed from IRC channel " + p.get(0);
                    revision++;
                }
                case "QUIT" -> {
                    for (ChannelState state : channels.values()) removeMember(state, nick);
                    revision++;
                }
                case "NICK" -> {
                    if (!p.isEmpty() && IrcProtocol.validNickname(p.get(0))) rename(active, nick, p.get(0));
                }
                case "353" -> {
                    if (p.size() < 4) break;
                    ChannelState state = channels.get(fold(p.get(2)));
                    if (state == null) break;
                    if (state.names == null) state.names = new LinkedHashMap<>();
                    for (String value : p.get(3).split(" +")) {
                        int start = 0;
                        while (start < value.length() && "~&@%+".indexOf(value.charAt(start)) >= 0) start++;
                        String name = value.substring(start).split("!", 2)[0];
                        name = state.renamedDuringNames.getOrDefault(fold(name), name);
                        if (IrcProtocol.validNickname(name) && !state.removedDuringNames.contains(fold(name))) putMember(state.names, name);
                    }
                }
                case "366" -> {
                    if (p.size() < 2) break;
                    ChannelState state = channels.get(fold(p.get(1)));
                    if (state != null && state.names != null) {
                        state.members.clear();
                        state.members.putAll(state.names);
                        putMember(state.members, active.nickname);
                        state.names = null;
                        state.removedDuringNames.clear();
                        state.renamedDuringNames.clear();
                        revision++;
                    }
                }
                case "PRIVMSG" -> {
                    if (!connected || p.size() != 2 || !IrcProtocol.validNickname(nick)) break;
                    String target = p.get(0);
                    ChatChannel channel = classification(target, active.settings);
                    String conversation;
                    if (channel != null) {
                        if (!channels.containsKey(fold(target))) break;
                        conversation = channel == ChatChannel.WORLD ? active.settings.worldChannel() : active.settings.partyChannel();
                    } else {
                        if (!fold(target).equals(fold(active.nickname))) break;
                        channel = ChatChannel.FRIENDS;
                        conversation = nick;
                    }
                    addMessageLocked(channel, conversation, nick, cleanIncoming(p.get(1)), false);
                }
                default -> { }
            }
        }
        if (fatal != null) { fail(active, fatal); return; }
        for (String reply : response) write(active, reply);
    }

    private void keepAlive(Session active) {
        boolean ping = false;
        boolean timeout = false;
        synchronized (lock) {
            if (!currentLocked(active) || !connected) return;
            long now = System.nanoTime();
            if (active.pingSent != 0 && now - active.pingSent > TimeUnit.SECONDS.toNanos(45)) timeout = true;
            else if (active.pingSent == 0 && now - active.lastReceived > TimeUnit.SECONDS.toNanos(90)) {
                active.pingSent = now;
                ping = true;
            }
        }
        if (timeout) fail(active, "IRC keepalive timed out");
        else if (ping) {
            try { writes.execute(() -> { try { write(active, "PING :sigma-keepalive"); } catch (IOException e) { fail(active, safeError(e)); } }); }
            catch (RejectedExecutionException full) { fail(active, "IRC send queue is full"); }
        }
    }

    private void part(Session active, String nick, String channel) {
        String key = fold(channel);
        if (fold(nick).equals(fold(active.nickname))) channels.remove(key);
        else {
            ChannelState state = channels.get(key);
            if (state != null) removeMember(state, nick);
        }
    }

    private static void putMember(Map<String, String> members, String nickname) {
        if (members.size() < MEMBER_LIMIT || members.containsKey(fold(nickname))) members.put(fold(nickname), nickname);
    }

    private static void addMember(ChannelState state, String nickname) {
        putMember(state.members, nickname);
        if (state.names != null) {
            state.removedDuringNames.remove(fold(nickname));
            putMember(state.names, nickname);
        }
    }

    private static void removeMember(ChannelState state, String nickname) {
        state.members.remove(fold(nickname));
        if (state.names != null) {
            state.names.remove(fold(nickname));
            if (state.removedDuringNames.size() < MEMBER_LIMIT) state.removedDuringNames.add(fold(nickname));
        }
    }

    private void rename(Session active, String previous, String nickname) {
        if (!IrcProtocol.validNickname(previous)) return;
        String oldKey = fold(previous), newKey = fold(nickname);
        if (fold(active.nickname).equals(oldKey)) active.nickname = nickname;
        for (ChannelState state : channels.values()) {
            if (state.names != null) {
                state.renamedDuringNames.replaceAll((key, value) -> fold(value).equals(oldKey) ? nickname : value);
                if (state.renamedDuringNames.size() < MEMBER_LIMIT || state.renamedDuringNames.containsKey(oldKey)) {
                    state.renamedDuringNames.put(oldKey, nickname);
                }
            }
            if (state.members.containsKey(oldKey) || state.names != null && state.names.containsKey(oldKey)) {
                removeMember(state, previous);
                addMember(state, nickname);
            }
        }
        FriendState friend = friends.get(oldKey);
        if (friend != null) {
            LinkedHashMap<String, FriendState> next = new LinkedHashMap<>(friends);
            FriendState existing = next.get(newKey);
            next.remove(oldKey);
            next.put(newKey, new FriendState(nickname, existing == null ? friend.group() : existing.group()));
            try { persist(config, next, groups); }
            catch (IOException failure) { error = "Unable to save renamed IRC contact: " + safeError(failure); }
            friends.clear();
            friends.putAll(next);
        }
        Integer count = unread.remove(oldKey);
        if (count != null) unread.put(newKey, Math.min(UNREAD_LIMIT, unread.getOrDefault(newKey, 0) + count));
        for (int i = 0; i < history.size(); i++) history.set(i, renamedMessage(history.get(i), oldKey, nickname));
        ArrayDeque<ChatMessage> renamed = new ArrayDeque<>();
        for (ChatMessage message : hudQueue) renamed.add(renamedMessage(message, oldKey, nickname));
        hudQueue.clear();
        hudQueue.addAll(renamed);
        enforceConversationLimits();
        revision++;
    }

    private static ChatMessage renamedMessage(ChatMessage message, String oldKey, String nickname) {
        String conversation = message.channel() == ChatChannel.FRIENDS && fold(message.conversation()).equals(oldKey) ? nickname : message.conversation();
        String sender = message.channel() != ChatChannel.CLIENT && message.channel() != ChatChannel.VANILLA
                && fold(message.sender()).equals(oldKey) ? nickname : message.sender();
        return new ChatMessage(message.id(), message.channel(), conversation, sender, message.text(), message.timestamp(), message.outgoing());
    }

    /** True means queued for the current live session, not delivered to the recipient. */
    public boolean send(ChatChannel channel, String peer, String text) {
        if (channel == null || channel == ChatChannel.VANILLA || channel == ChatChannel.CLIENT) throw new IllegalArgumentException("This channel is not an IRC destination");
        if (text == null || text.isBlank() || unsafe(text) || !IrcProtocol.validUnicode(text)) throw new IllegalArgumentException("Message must contain safe text without control characters or newlines");
        synchronized (lock) {
            if (!connected || session == null || session.output == null) throw new IllegalStateException("IRC is not connected");
            Session active = session;
            String target;
            if (channel == ChatChannel.FRIENDS) {
                if (!IrcProtocol.validNickname(peer)) throw new IllegalArgumentException("Select a valid IRC nickname");
                target = peer;
            } else {
                target = channel == ChatChannel.WORLD ? active.settings.worldChannel() : active.settings.partyChannel();
                if (target.isEmpty()) throw new IllegalStateException("No IRC channel is configured");
                if (!channels.containsKey(fold(target))) throw new IllegalStateException("Waiting for the server to confirm JOIN " + target);
            }
            String line = "PRIVMSG " + target + " :" + text;
            try { IrcProtocol.validateWireLine(line); }
            catch (IOException invalid) { throw new IllegalArgumentException(invalid.getMessage(), invalid); }
            try {
                writes.execute(() -> {
                    try {
                        write(active, line);
                        synchronized (lock) {
                            if (currentLocked(active) && connected) addMessageLocked(channel, target, active.nickname, text, true);
                        }
                    } catch (IOException | RuntimeException failure) { fail(active, safeError(failure)); }
                });
            } catch (RejectedExecutionException full) { throw new IllegalStateException("The IRC send queue is full", full); }
            return true;
        }
    }

    public void publishClient(String text) {
        if (text == null || text.isBlank()) return;
        synchronized (lock) { addMessageLocked(ChatChannel.CLIENT, "", "Client", truncate(text, 4096), false); }
    }

    public List<ChatMessage> messages(ChatChannel channel, String peer) {
        synchronized (lock) {
            ArrayList<ChatMessage> result = new ArrayList<>();
            for (ChatMessage message : history) {
                if (message.channel() == channel && (peer == null || fold(peer).equals(fold(message.conversation())))) result.add(message);
            }
            return List.copyOf(result);
        }
    }

    /** A separate bounded queue: draining it never removes window history. */
    public List<ChatMessage> drainHudMessages() {
        synchronized (lock) {
            List<ChatMessage> result = List.copyOf(hudQueue);
            hudQueue.clear();
            return result;
        }
    }

    private void addMessageLocked(ChatChannel channel, String conversation, String sender, String text, boolean outgoing) {
        ChatMessage message = new ChatMessage(++nextId, channel, conversation, sender, text, System.currentTimeMillis(), outgoing);
        history.add(message);
        enforceConversationLimits();
        while (history.size() > HISTORY_LIMIT) history.remove(0);
        hudQueue.addLast(message);
        while (hudQueue.size() > HISTORY_LIMIT) hudQueue.removeFirst();
        if (channel == ChatChannel.FRIENDS && !outgoing) {
            String key = fold(conversation);
            if (unread.size() >= HISTORY_LIMIT && !unread.containsKey(key)) unread.remove(unread.keySet().iterator().next());
            unread.put(key, Math.min(UNREAD_LIMIT, unread.getOrDefault(key, 0) + 1));
        }
        revision++;
    }

    private void enforceConversationLimits() {
        LinkedHashMap<String, Integer> counts = new LinkedHashMap<>();
        for (int i = history.size() - 1; i >= 0; i--) {
            ChatMessage message = history.get(i);
            String key = message.channel().name() + "\0" + fold(message.conversation());
            int count = counts.merge(key, 1, Integer::sum);
            if (count > CONVERSATION_LIMIT) history.remove(i);
        }
    }

    public List<String> conversations() {
        synchronized (lock) {
            LinkedHashMap<String, String> result = new LinkedHashMap<>();
            for (ChatMessage message : history) if (message.channel() == ChatChannel.FRIENDS) result.put(fold(message.conversation()), message.conversation());
            return List.copyOf(result.values());
        }
    }

    public int unread(String peer) { synchronized (lock) { return unread.getOrDefault(fold(peer), 0); } }

    public void markRead(ChatChannel channel, String peer) {
        if (channel != ChatChannel.FRIENDS) return;
        synchronized (lock) {
            if (peer == null) {
                if (!unread.isEmpty()) { unread.clear(); revision++; }
            } else if (unread.remove(fold(peer)) != null) revision++;
        }
    }

    public List<Friend> friends() {
        synchronized (lock) {
            Set<String> online = onlineKeys();
            ArrayList<Friend> result = new ArrayList<>();
            for (Map.Entry<String, FriendState> entry : friends.entrySet()) {
                FriendState friend = entry.getValue();
                result.add(new Friend(friend.nickname(), friend.group(), connected && online.contains(entry.getKey()), unread.getOrDefault(entry.getKey(), 0)));
            }
            return List.copyOf(result);
        }
    }

    public List<String> groups() { synchronized (lock) { return List.copyOf(groups); } }
    public Set<String> onlineUsers() {
        synchronized (lock) {
            LinkedHashMap<String, String> result = new LinkedHashMap<>();
            for (ChannelState state : channels.values()) result.putAll(state.members);
            return Set.copyOf(result.values());
        }
    }
    public Set<String> partyMembers() {
        synchronized (lock) {
            ChannelState state = channels.get(fold(config.partyChannel()));
            return state == null ? Set.of() : Set.copyOf(state.members.values());
        }
    }
    public Set<String> joinedChannels() {
        synchronized (lock) {
            LinkedHashSet<String> result = new LinkedHashSet<>();
            for (ChannelState state : channels.values()) result.add(state.name);
            return Set.copyOf(result);
        }
    }
    private Set<String> onlineKeys() {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (ChannelState state : channels.values()) result.addAll(state.members.keySet());
        return result;
    }

    public void addFriend(String nickname, String group) throws IOException {
        if (!IrcProtocol.validNickname(nickname)) throw new IllegalArgumentException("Invalid IRC nickname");
        String name = validateGroup(group);
        synchronized (lock) {
            requireInitialized();
            if (friends.size() >= CONTACT_LIMIT && !friends.containsKey(fold(nickname))) throw new IllegalStateException("IRC contact limit reached");
            LinkedHashMap<String, FriendState> next = new LinkedHashMap<>(friends);
            next.put(fold(nickname), new FriendState(nickname, name));
            LinkedHashSet<String> nextGroups = withGroup(name);
            persist(config, next, nextGroups);
            friends.clear(); friends.putAll(next);
            groups.clear(); groups.addAll(nextGroups);
            revision++;
        }
    }

    public void removeFriend(String nickname) throws IOException {
        synchronized (lock) {
            requireInitialized();
            LinkedHashMap<String, FriendState> next = new LinkedHashMap<>(friends);
            if (next.remove(fold(nickname)) == null) return;
            persist(config, next, groups);
            friends.clear(); friends.putAll(next);
            revision++;
        }
    }

    public void createGroup(String group) throws IOException {
        String name = validateGroup(group);
        synchronized (lock) {
            requireInitialized();
            LinkedHashSet<String> next = withGroup(name);
            if (next.equals(groups)) return;
            persist(config, friends, next);
            groups.clear(); groups.addAll(next);
            revision++;
        }
    }

    public void moveFriend(String nickname, String group) throws IOException {
        String name = validateGroup(group);
        synchronized (lock) {
            FriendState existing = friends.get(fold(nickname));
            if (existing == null) throw new IllegalArgumentException("IRC contact not found");
            addFriend(existing.nickname(), name);
        }
    }

    private LinkedHashSet<String> withGroup(String name) {
        LinkedHashSet<String> result = new LinkedHashSet<>(groups);
        if (result.size() >= GROUP_LIMIT && !result.contains(name)) throw new IllegalStateException("IRC group limit reached");
        result.add(name);
        return result;
    }

    private void load(Path file) throws IOException {
        if (Files.size(file) > 1_048_576) throw new IOException("Chat settings file exceeds 1 MiB");
        try {
            JsonObject data = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject stored = data.getAsJsonObject("settings");
            Settings loaded = new Settings(string(stored, "host", config.host()), integer(stored, "port", config.port()),
                    bool(stored, "tls", true), string(stored, "nickname", config.nickname()),
                    string(stored, "worldChannel", config.worldChannel()), string(stored, "partyChannel", ""));
            LinkedHashSet<String> loadedGroups = new LinkedHashSet<>();
            loadedGroups.add(DEFAULT_GROUP);
            JsonArray groupArray = data.getAsJsonArray("groups");
            if (groupArray != null) for (JsonElement element : groupArray) {
                loadedGroups.add(validateGroup(element.getAsString()));
                if (loadedGroups.size() > GROUP_LIMIT) throw new IllegalArgumentException("Too many IRC groups");
            }
            LinkedHashMap<String, FriendState> loadedFriends = new LinkedHashMap<>();
            JsonArray contacts = data.getAsJsonArray("friends");
            if (contacts != null) for (JsonElement element : contacts) {
                JsonObject entry = element.getAsJsonObject();
                String nick = string(entry, "nick", "");
                String group = validateGroup(string(entry, "group", DEFAULT_GROUP));
                if (!IrcProtocol.validNickname(nick) || loadedFriends.size() >= CONTACT_LIMIT) throw new IllegalArgumentException("Invalid IRC contacts");
                loadedFriends.put(fold(nick), new FriendState(nick, group));
                loadedGroups.add(group);
                if (loadedGroups.size() > GROUP_LIMIT) throw new IllegalArgumentException("Too many IRC groups");
            }
            config = loaded;
            friends.clear(); friends.putAll(loadedFriends);
            groups.clear(); groups.addAll(loadedGroups);
        } catch (RuntimeException failure) { throw new IOException("Invalid local chat.json; original file was preserved", failure); }
    }

    private void persist(Settings settings, Map<String, FriendState> contacts, Set<String> groupNames) throws IOException {
        if (root == null) throw new IOException("Chat settings are not initialized");
        JsonObject data = new JsonObject();
        data.addProperty("version", 1);
        JsonObject stored = new JsonObject();
        stored.addProperty("host", settings.host()); stored.addProperty("port", settings.port());
        stored.addProperty("tls", settings.tls()); stored.addProperty("nickname", settings.nickname());
        stored.addProperty("worldChannel", settings.worldChannel()); stored.addProperty("partyChannel", settings.partyChannel());
        data.add("settings", stored);
        JsonArray groupArray = new JsonArray();
        for (String name : groupNames) groupArray.add(name);
        data.add("groups", groupArray);
        JsonArray contactArray = new JsonArray();
        for (FriendState friend : contacts.values()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("nick", friend.nickname()); entry.addProperty("group", friend.group());
            contactArray.add(entry);
        }
        data.add("friends", contactArray);
        Path temporary = Files.createTempFile(root, "chat-", ".tmp");
        try {
            Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().create().toJson(data), StandardCharsets.UTF_8);
            try { Files.move(temporary, root.resolve("chat.json"), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException unsupported) { Files.move(temporary, root.resolve("chat.json"), StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temporary); }
    }

    private static String string(JsonObject object, String name, String fallback) {
        if (object == null || !object.has(name)) return fallback;
        if (!object.get(name).isJsonPrimitive() || !object.get(name).getAsJsonPrimitive().isString()) throw new IllegalArgumentException("Expected string: " + name);
        return object.get(name).getAsString();
    }
    private static int integer(JsonObject object, String name, int fallback) {
        if (object == null || !object.has(name)) return fallback;
        return object.get(name).getAsBigDecimal().intValueExact();
    }
    private static boolean bool(JsonObject object, String name, boolean fallback) {
        if (object == null || !object.has(name)) return fallback;
        if (!object.get(name).isJsonPrimitive() || !object.get(name).getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("Expected boolean: " + name);
        return object.get(name).getAsBoolean();
    }

    private static String normalizeChannel(String value) {
        if (value == null || value.isBlank()) return "";
        String channel = value.strip();
        if (!channel.startsWith("#") && !channel.startsWith("&")) channel = "#" + channel;
        if (channel.length() < 2 || unsafe(channel) || !IrcProtocol.validUnicode(channel)
                || channel.getBytes(StandardCharsets.UTF_8).length > 96 || channel.indexOf(' ') >= 0
                || channel.indexOf(',') >= 0 || channel.indexOf(':') >= 0) throw new IllegalArgumentException("Invalid IRC channel");
        return channel;
    }
    private static String validateGroup(String group) {
        if (group == null || group.isBlank() || group.length() > 64 || unsafe(group) || !IrcProtocol.validUnicode(group)) throw new IllegalArgumentException("Group must contain 1-64 safe characters");
        return group.strip();
    }
    private static boolean unsafe(String text) {
        for (int i = 0; i < text.length(); i++) if (Character.isISOControl(text.charAt(i)) || text.charAt(i) == '\u2028' || text.charAt(i) == '\u2029') return true;
        return false;
    }
    private static ChatChannel classification(String target, Settings settings) {
        if (!settings.worldChannel().isEmpty() && fold(target).equals(fold(settings.worldChannel()))) return ChatChannel.WORLD;
        if (!settings.partyChannel().isEmpty() && fold(target).equals(fold(settings.partyChannel()))) return ChatChannel.PARTY;
        return null;
    }
    private static String fold(String value) { return IrcProtocol.fold(value); }
    private static String cleanIncoming(String text) {
        StringBuilder result = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) if (!Character.isISOControl(text.charAt(i))) result.append(text.charAt(i));
        return result.toString();
    }
    private static String cleanStatus(String text) {
        String value = text == null || text.isBlank() ? "IRC connection failed" : text;
        return truncate(cleanIncoming(value), 512);
    }
    private static String truncate(String value, int length) {
        if (value.length() <= length) return value;
        int end = Character.isHighSurrogate(value.charAt(length - 1)) ? length - 1 : length;
        return value.substring(0, end);
    }
    private static String safeError(Throwable failure) { return cleanStatus(failure.getMessage()); }
    private static void close(Closeable closeable) {
        if (closeable != null) try { closeable.close(); } catch (IOException ignored) { }
    }
}
