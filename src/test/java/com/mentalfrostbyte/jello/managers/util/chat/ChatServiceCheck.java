package com.mentalfrostbyte.jello.managers.util.chat;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Standalone JDK17/Gson main. Every network fixture binds loopback; no public IRC is used. */
public final class ChatServiceCheck {
    private static int assertions;

    public static void main(String[] args) throws Exception {
        Path output = Path.of("target").toAbsolutePath().normalize();
        Files.createDirectories(output);
        Path root = Files.createTempDirectory(output, "chat-service-check-");
        protocol();
        defaultsAndStorage(root.resolve("storage"));
        loopback(root.resolve("irc"));
        deadlinesAndFailedWrites(root.resolve("deadlines"));
        tls(root.resolve("tls"));
        check(Thread.getAllStackTraces().keySet().stream().filter(t -> t.getName().startsWith("sigma-irc-")).allMatch(Thread::isDaemon), "all backend workers are daemon threads");
        System.out.println("PASSED: " + assertions + " chat backend assertions (JDK17 + Gson; loopback/fake output only)");
        System.out.println("Isolated fixtures: " + root);
    }

    private static void protocol() throws Exception {
        IrcProtocol.Line parsed = IrcProtocol.parse("@time=ignored :Alice!user@host PRIVMSG #world :hello  world");
        check(parsed.nick().equals("Alice") && parsed.command().equals("PRIVMSG"), "IRCv3 tags/prefix parsed");
        check(parsed.parameters().equals(List.of("#world", "hello  world")), "trailing parameter preserves spaces");
        check(IrcProtocol.parse(":x PART #world :bye").parameter(0).equals("#world"), "PART uses its first parameter");
        check(IrcProtocol.parse(":x JOIN #world").parameter(0).equals("#world"), "JOIN accepts middle parameter");
        check(IrcProtocol.parse(":x NICK :NewNick").parameter(0).equals("NewNick"), "NICK trailing form");
        check(IrcProtocol.fold("A[\\]^Z").equals(IrcProtocol.fold("a{|}~z")), "RFC1459 special characters fold");
        check(!IrcProtocol.validNickname("1bad") && IrcProtocol.validNickname("Good_1"), "RFC nickname grammar");
        check(IrcProtocol.readLine(input("a".repeat(510) + "\r\n")).length() == 510, "512 bytes including CRLF is accepted");
        expect(IOException.class, () -> IrcProtocol.readLine(input("a".repeat(511) + "\r\n")));
        expect(IOException.class, () -> IrcProtocol.readLine(input("bad\rinside\r\n")));
        expect(IOException.class, () -> IrcProtocol.readLine(input("LF only\n")));
        expect(IOException.class, () -> IrcProtocol.readLine(input("truncated")));
        expect(IOException.class, () -> IrcProtocol.readLine(new ByteArrayInputStream(new byte[]{(byte) 0xc3, 0x28, 13, 10})));
        expect(IOException.class, () -> IrcProtocol.validateWireLine("x\0bad"));
        expect(IOException.class, () -> IrcProtocol.validateWireLine("\ud800"));
        IrcProtocol.validateWireLine("界".repeat(170));
        expect(IOException.class, () -> IrcProtocol.validateWireLine("界".repeat(171)));
    }

    private static void defaultsAndStorage(Path root) throws Exception {
        ChatService service = new ChatService(2000, 1000);
        try {
            service.initialize(root, List.of("Alice", "aLICE", "1invalid", "Bob["), "MC_User");
            check(!service.isConnected() && !service.isConnecting(), "initialization does not connect");
            check(service.settings().host().isEmpty() && service.settings().tls() && service.settings().port() == 6697, "empty host and TLS default");
            check(service.settings().nickname().equals("MC_User"), "initial nickname comes only from supplied username");
            check(service.friends().size() == 2 && service.friends().stream().noneMatch(ChatService.Friend::online), "initial import deduplicates without invented online state");
            service.connect();
            check(!service.isConnecting() && service.lastError().contains("host"), "missing host fails before networking");
            expect(IllegalStateException.class, () -> service.send(ChatChannel.FRIENDS, "Alice", "offline"));
            check(service.messages(ChatChannel.FRIENDS, null).isEmpty(), "offline send has no echo");
            service.createGroup("学校");
            service.addFriend("ALICE", "学校");
            check(service.friends().size() == 2, "add existing folded friend updates instead of duplicating");
            service.addFriend("Bob{", "学校");
            check(service.friends().size() == 2, "RFC special-character aliases are one friend");
            service.moveFriend("bob[", "Friends");
            service.createGroup("Empty group");
            expect(IllegalArgumentException.class, () -> service.addFriend("Bad\r\nQUIT", "Friends"));
            expect(IllegalArgumentException.class, () -> service.createGroup("bad\nJOIN"));
            expect(IllegalArgumentException.class, () -> new ChatService.Settings("bad host", 6697, true, "Nick", "#w", ""));
            expect(IllegalArgumentException.class, () -> new ChatService.Settings("https://host", 6697, true, "Nick", "#w", ""));
            expect(IllegalArgumentException.class, () -> new ChatService.Settings("host", 0, true, "Nick", "#w", ""));
            expect(IllegalArgumentException.class, () -> new ChatService.Settings("host", 6697, true, "Nick", "#w\r\nQUIT", ""));
            expect(IllegalArgumentException.class, () -> new ChatService.Settings("host", 6697, true, "Nick", "#W[", "#w{"));
            List<ChatService.Friend> snapshot = service.friends();
            expect(UnsupportedOperationException.class, () -> snapshot.clear());
            for (int i = 0; i < 250; i++) service.publishClient("notice " + i);
            check(service.messages(ChatChannel.CLIENT, null).size() == 200, "per-conversation history limit");
            check(service.drainHudMessages().size() == 250 && service.drainHudMessages().isEmpty(), "HUD queue drains independently");
            check(service.messages(ChatChannel.CLIENT, null).size() == 200, "HUD drain retains window history");
            String json = Files.readString(root.resolve("chat.json"));
            check(!json.contains("notice") && !json.contains("password") && !json.contains("unread") && !json.contains("online"), "no messages/passwords/transient presence persisted");
            check(!Files.exists(root.resolve("Config")), "chat data never enters Config");
            while (service.groups().size() < 100) service.createGroup("Group" + service.groups().size());
            expect(IllegalStateException.class, () -> service.createGroup("Over capacity"));
            try (ServiceScope reloaded = new ServiceScope(new ChatService(2000, 1000))) {
                reloaded.service.initialize(root, List.of("MustNotReimport"), "OtherUsername");
                check(reloaded.service.settings().nickname().equals("MC_User"), "saved nickname overrides bootstrap username");
                check(reloaded.service.friends().size() == 2 && reloaded.service.groups().size() == 100
                        && reloaded.service.groups().containsAll(List.of("学校", "Empty group")), "friends and exactly 100 groups restored");
                check(reloaded.service.messages(ChatChannel.CLIENT, null).isEmpty(), "history is not restored");
                check(reloaded.service.friends().stream().noneMatch(ChatService.Friend::online), "reloaded contacts offline");
            }
            service.removeFriend("aLiCe");
            check(service.friends().size() == 1, "case-folded removal");
            Path broken = root.resolve("broken");
            Files.createDirectories(broken);
            Files.writeString(broken.resolve("chat.json"), "{broken");
            try (ServiceScope bad = new ServiceScope(new ChatService(2000, 1000))) {
                expect(IOException.class, () -> bad.service.initialize(broken, List.of(), "Test"));
                check(Files.readString(broken.resolve("chat.json")).equals("{broken"), "corrupt settings preserved");
            }
        } finally { service.shutdown(); }
        expect(IllegalStateException.class, service::connect);
        service.shutdown();
        check(!service.isConnected() && !service.isConnecting(), "terminal shutdown is idempotent and offline");
    }

    private static void loopback(Path root) throws Exception {
        ChatService service = new ChatService(2500, 1000);
        service.initialize(root, List.of("Alice", "Bob["), "TestUser");
        try (Fixture server = new Fixture()) {
            server.connect(service, "TestUser", "#world", "#party");
            check(service.isConnected() && service.joinedChannels().isEmpty(), "001 connects but does not invent joined channels");
            expect(IllegalStateException.class, () -> service.send(ChatChannel.WORLD, null, "before JOIN"));
            server.send("PING :token with spaces");
            check(server.read().equals("PONG :token with spaces"), "PING/PONG preserves trailing token");
            server.send(":TestUser!u@h JOIN #world");
            server.send(":TestUser!u@h JOIN :#party");
            server.send(":fixture 353 TestUser = #world :@TestUser +Alice WorldOnly Bob[");
            server.send(":fixture 353 TestUser = #party :TestUser PartyOnly");
            server.send(":fixture 353 TestUser = #unjoined :Mallory");
            server.barrier();
            check(!service.onlineUsers().contains("Alice"), "partial NAMES not published before 366");
            server.send(":Alice!u@h PART #world :leaving during NAMES");
            server.send(":Bob[!u@h NICK :Robert");
            server.send(":LateNick!u@h NICK :LateRenamed");
            server.send(":fixture 353 TestUser = #world :Alice Bob[ MoreUsers LateNick");
            server.send(":fixture 366 TestUser #world :End of NAMES");
            server.send(":fixture 366 TestUser #party :End of NAMES");
            server.barrier();
            check(service.onlineUsers().containsAll(Set.of("WorldOnly", "Robert", "MoreUsers", "PartyOnly", "LateRenamed")), "366 publishes complete real rosters");
            check(!service.onlineUsers().contains("LateNick"), "nickname changed before its NAMES chunk is not resurrected");
            check(!service.onlineUsers().contains("Alice") && !service.onlineUsers().contains("Bob[") && !service.onlineUsers().contains("Mallory"), "PART/NICK during NAMES and unjoined channel do not leak stale members");
            check(service.partyMembers().equals(Set.of("TestUser", "PartyOnly")), "party membership uses its actual channel");
            check(service.friends().stream().anyMatch(f -> f.nickname().equals("Robert") && f.online()), "server NICK maintains IRC friend");
            server.send(":Alice!u@h JOIN :#world");
            server.send(":Alice!u@h PRIVMSG #world :world hello");
            server.send(":PartyOnly!u@h PRIVMSG #party :party hello");
            server.send(":Unknown!u@h PRIVMSG TestUser :private hello");
            server.send(":Unknown!u@h PRIVMSG #other :not our channel");
            server.send(":Unknown!u@h PRIVMSG SomebodyElse :not addressed to us");
            server.barrier();
            check(service.messages(ChatChannel.WORLD, null).size() == 1 && service.messages(ChatChannel.PARTY, null).size() == 1, "world/party classification");
            check(service.messages(ChatChannel.FRIENDS, "unknown").size() == 1 && service.conversations().contains("Unknown"), "unknown direct messages remain visible");
            check(service.messages(ChatChannel.FRIENDS, null).size() == 1 && service.unread("UNKNOWN") == 1, "only direct messages are private, unknown unread visible");
            service.addFriend("Unknown", "New group");
            check(service.friends().stream().anyMatch(f -> f.nickname().equals("Unknown") && f.unread() == 1 && !f.online()), "adding unknown sender preserves unread and truthful presence");
            long beforeRead = service.revision();
            service.markRead(ChatChannel.FRIENDS, "unknown");
            check(service.unread("Unknown") == 0 && service.revision() > beforeRead, "markRead updates revision");
            check(service.drainHudMessages().size() == 3, "incoming HUD queue has exact classifications");
            check(service.send(ChatChannel.PARTY, null, "hello from client"), "live send accepted into bounded queue");
            check(server.read().equals("PRIVMSG #party :hello from client"), "real wire PRIVMSG");
            waitFor(() -> service.messages(ChatChannel.PARTY, null).size() == 2, "outgoing echo after flush");
            check(service.messages(ChatChannel.PARTY, null).get(1).outgoing(), "outgoing flag after write");
            String prefix = "PRIVMSG #world :";
            String max = "界".repeat((510 - prefix.length()) / 3);
            service.send(ChatChannel.WORLD, null, max);
            check(server.read().getBytes(StandardCharsets.UTF_8).length + 2 <= 512, "UTF-8 send respects wire-byte limit");
            expect(IllegalArgumentException.class, () -> service.send(ChatChannel.WORLD, null, max + "界"));
            expect(IllegalArgumentException.class, () -> service.send(ChatChannel.PARTY, null, "line one\r\nJOIN #ops"));
            expect(IllegalArgumentException.class, () -> service.send(ChatChannel.PARTY, null, "\ud800"));
            server.send(":TestUser!u@h NICK :RenamedSelf");
            server.send(":Unknown!u@h NICK :RenamedFriend");
            server.barrier();
            check(service.currentNickname().equals("RenamedSelf"), "self nickname follows server NICK");
            check(service.messages(ChatChannel.FRIENDS, "RenamedFriend").size() == 1 && !service.conversations().contains("Unknown"), "NICK migrates private conversation");
            check(Files.readString(root.resolve("chat.json")).contains("RenamedFriend"), "renamed contact persists");
            server.send(":Robert!u@h QUIT :bye");
            server.send(":Alice!u@h PART #world :bye");
            server.send(":operator!u@h KICK #party PartyOnly :bye");
            server.barrier();
            check(!service.onlineUsers().contains("Robert") && !service.onlineUsers().contains("Alice") && !service.partyMembers().contains("PartyOnly"), "QUIT/PART/KICK remove real presence");
            for (int i = 0; i < 1020; i++) server.send(":Flooder!u@h PRIVMSG RenamedSelf :message " + i);
            for (int i = 0; i < 8; i++) for (int j = 0; j < 150; j++) server.send(":Peer" + (char) ('A' + i) + "!u@h PRIVMSG RenamedSelf :bounded " + j);
            server.barrier();
            check(service.unread("Flooder") == 999, "unread saturates at bounded limit");
            check(service.messages(ChatChannel.FRIENDS, "Flooder").size() <= 200, "flooded conversation remains bounded");
            check(service.messages(ChatChannel.FRIENDS, null).size() <= 1000 && service.drainHudMessages().size() == 1000, "global history and HUD queue bounded");
            Object staleSession = session(service);
            service.disconnect();
            check(service.onlineUsers().isEmpty() && service.partyMembers().isEmpty(), "disconnect clears members immediately");
            check(service.friends().stream().noneMatch(ChatService.Friend::online), "disconnect resets contact online state");
            expect(IllegalStateException.class, () -> service.send(ChatChannel.FRIENDS, "Alice", "offline"));
            try (Fixture second = new Fixture()) {
                second.connect(service, "TestUser", "#world", "");
                second.send(":TestUser!u@h JOIN :#world");
                second.barrier();
                long revision = service.revision();
                inject(service, staleSession, ":fixture ERROR :stale error");
                inject(service, staleSession, ":Ghost!u@h JOIN :#world");
                inject(service, staleSession, ":Ghost!u@h PRIVMSG TestUser :stale message");
                inject(service, staleSession, ":TestUser!u@h NICK :WrongGeneration");
                Method oldFailure = ChatService.class.getDeclaredMethod("fail", staleSession.getClass(), String.class);
                oldFailure.setAccessible(true);
                oldFailure.invoke(service, staleSession, "stale write failure");
                check(service.isConnected() && service.revision() == revision && service.lastError().isEmpty(), "old-generation error, join, nick, messages, and worker failures ignored");
                check(service.onlineUsers().equals(Set.of("TestUser")), "reconnect has only new real membership");
                second.send("ERROR :server shutdown");
                waitFor(() -> !service.isConnected(), "ERROR terminates the connection");
                check(service.onlineUsers().isEmpty() && service.lastError().equals("server shutdown"), "ERROR closes and clears channel state");
            }
        } finally { service.shutdown(); }
    }

    private static void deadlinesAndFailedWrites(Path root) throws Exception {
        ChatService timeout = new ChatService(250, 250);
        timeout.initialize(root.resolve("registration"), List.of(), "TestUser");
        try (Fixture stalled = new Fixture()) {
            timeout.configure(new ChatService.Settings("127.0.0.1", stalled.port(), false, "TestUser", "#world", ""));
            timeout.connect();
            stalled.accept();
            check(stalled.read().startsWith("NICK ") && stalled.read().startsWith("USER "), "registration fixture receives wire commands");
            waitFor(() -> !timeout.isConnecting(), "registration deadline expires without 001");
            check(timeout.lastError().contains("timed out") && !timeout.isConnected(), "registration timeout is observable");
        } finally { timeout.shutdown(); }

        ChatService service = new ChatService(2000, 250);
        service.initialize(root.resolve("output"), List.of(), "TestUser");
        try (Fixture server = new Fixture()) {
            server.connect(service, "TestUser", "#world", "");
            Object active = session(service);
            Field output = active.getClass().getDeclaredField("output");
            output.setAccessible(true);
            BlockingOutput blocked = new BlockingOutput();
            output.set(active, blocked);
            service.send(ChatChannel.FRIENDS, "Alice", "blocked");
            check(blocked.started.await(2, TimeUnit.SECONDS), "fake output enters actual write");
            check(service.messages(ChatChannel.FRIENDS, null).isEmpty(), "queued or blocked write has no echo");
            int accepted = 0;
            try {
                while (accepted < 100) { service.send(ChatChannel.FRIENDS, "Alice", "queued"); accepted++; }
                throw new AssertionError("send queue should be bounded");
            } catch (IllegalStateException full) { check(accepted <= 64, "send queue bounded at 64 waiting writes"); }
            waitFor(() -> !service.isConnected(), "blocked output deadline disconnects");
            check(service.lastError().contains("write timed out"), "write timeout reports an error");
            blocked.release.countDown();
            waitFor(() -> blocked.finished.getCount() == 0, "fake output released");
            check(service.messages(ChatChannel.FRIENDS, null).isEmpty(), "timed-out old write cannot echo after disconnect");
        } finally { service.shutdown(); }

        ChatService broken = new ChatService(2000, 1000);
        broken.initialize(root.resolve("failure"), List.of(), "TestUser");
        try (Fixture server = new Fixture()) {
            server.connect(broken, "TestUser", "#world", "");
            Object active = session(broken);
            Field output = active.getClass().getDeclaredField("output");
            output.setAccessible(true);
            output.set(active, new OutputStream() { @Override public void write(int value) throws IOException { throw new IOException("fixture write failure"); } });
            broken.send(ChatChannel.FRIENDS, "Alice", "must fail");
            waitFor(() -> !broken.isConnected(), "I/O write failure disconnects");
            check(broken.messages(ChatChannel.FRIENDS, null).isEmpty() && broken.lastError().contains("fixture write failure"), "failed output never echoes success");
        } finally { broken.shutdown(); }
    }

    private static void tls(Path root) throws Exception {
        Files.createDirectories(root);
        Path trusted = root.resolve("localhost.p12");
        Path untrusted = root.resolve("untrusted.p12");
        keytool(trusted, "CN=localhost", "dns:localhost");
        keytool(untrusted, "CN=localhost", "dns:localhost");
        String previousStore = System.getProperty("javax.net.ssl.trustStore");
        String previousPassword = System.getProperty("javax.net.ssl.trustStorePassword");
        System.setProperty("javax.net.ssl.trustStore", trusted.toString());
        System.setProperty("javax.net.ssl.trustStorePassword", "fixture-only");
        try {
            try (SSLServerSocket server = tlsServer(trusted); ServiceScope scope = new ServiceScope(new ChatService(3000, 1000))) {
                ChatService service = scope.service;
                service.initialize(root.resolve("valid"), List.of(), "TestUser");
                service.configure(new ChatService.Settings("localhost", server.getLocalPort(), true, "TestUser", "", ""));
                service.connect();
                try (Socket peer = server.accept()) {
                    peer.setSoTimeout(3000);
                    BufferedReader reader = reader(peer);
                    check(reader.readLine().equals("NICK TestUser") && reader.readLine().startsWith("USER "), "trusted TLS handshake registers");
                    writer(peer, ":fixture 001 TestUser :welcome");
                    waitFor(service::isConnected, "valid TLS becomes connected");
                }
            }
            try (SSLServerSocket server = tlsServer(trusted); ServiceScope scope = new ServiceScope(new ChatService(3000, 1000))) {
                ChatService service = scope.service;
                service.initialize(root.resolve("wrong-host"), List.of(), "TestUser");
                service.configure(new ChatService.Settings("127.0.0.1", server.getLocalPort(), true, "TestUser", "", ""));
                service.connect();
                try (Socket peer = server.accept()) {
                    peer.setSoTimeout(3000);
                    try { peer.getInputStream().read(); } catch (IOException expected) { }
                    waitFor(() -> !service.isConnecting(), "TLS hostname rejection completes");
                    check(!service.isConnected() && !service.lastError().isEmpty(), "certificate without matching IP SAN is rejected");
                }
            }
            try (SSLServerSocket server = tlsServer(untrusted); ServiceScope scope = new ServiceScope(new ChatService(3000, 1000))) {
                ChatService service = scope.service;
                service.initialize(root.resolve("untrusted"), List.of(), "TestUser");
                service.configure(new ChatService.Settings("localhost", server.getLocalPort(), true, "TestUser", "", ""));
                service.connect();
                try (Socket peer = server.accept()) {
                    peer.setSoTimeout(3000);
                    try { peer.getInputStream().read(); } catch (IOException expected) { }
                    waitFor(() -> !service.isConnecting(), "TLS chain rejection completes");
                    check(!service.isConnected() && !service.lastError().isEmpty(), "untrusted certificate chain is rejected");
                }
            }
        } finally {
            restore("javax.net.ssl.trustStore", previousStore);
            restore("javax.net.ssl.trustStorePassword", previousPassword);
        }
    }

    private static void keytool(Path target, String subject, String san) throws Exception {
        String executable = Path.of(System.getProperty("java.home"), "bin", "keytool.exe").toString();
        Process process = new ProcessBuilder(executable, "-genkeypair", "-alias", "fixture", "-keyalg", "RSA", "-keysize", "2048",
                "-validity", "2", "-dname", subject, "-ext", "SAN=" + san, "-storetype", "PKCS12", "-keystore", target.toString(),
                "-storepass", "fixture-only", "-keypass", "fixture-only", "-noprompt").inheritIO().start();
        if (!process.waitFor(15, TimeUnit.SECONDS) || process.exitValue() != 0) throw new AssertionError("Local TLS fixture generation failed");
        assertions++;
    }

    private static SSLServerSocket tlsServer(Path store) throws Exception {
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream input = Files.newInputStream(store)) { keys.load(input, "fixture-only".toCharArray()); }
        KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        factory.init(keys, "fixture-only".toCharArray());
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(factory.getKeyManagers(), null, null);
        SSLServerSocket server = (SSLServerSocket) context.getServerSocketFactory().createServerSocket(0, 16, InetAddress.getByName("localhost"));
        server.setSoTimeout(4000);
        return server;
    }

    private static void restore(String key, String value) { if (value == null) System.clearProperty(key); else System.setProperty(key, value); }

    private static Object session(ChatService service) throws Exception {
        Field field = ChatService.class.getDeclaredField("session");
        field.setAccessible(true);
        return field.get(service);
    }

    /** Replays a previously captured transport callback after reconnect, without an external socket. */
    private static void inject(ChatService service, Object old, String line) throws Exception {
        Method method = ChatService.class.getDeclaredMethod("handle", old.getClass(), IrcProtocol.Line.class);
        method.setAccessible(true);
        method.invoke(service, old, IrcProtocol.parse(line));
    }

    private static final class BlockingOutput extends OutputStream {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch finished = new CountDownLatch(1);
        @Override public void write(int value) throws IOException { write(new byte[]{(byte) value}, 0, 1); }
        @Override public void write(byte[] value, int offset, int length) throws IOException {
            started.countDown();
            try { if (!release.await(3, TimeUnit.SECONDS)) throw new IOException("fixture blocked"); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IOException(interrupted); }
            finally { finished.countDown(); }
        }
    }

    private static final class ServiceScope implements AutoCloseable {
        final ChatService service;
        ServiceScope(ChatService service) { this.service = service; }
        @Override public void close() { service.shutdown(); }
    }

    private static final class Fixture implements AutoCloseable {
        final ServerSocket server;
        Socket peer;
        BufferedReader input;
        BufferedWriter output;
        int barriers;
        Fixture() throws IOException {
            server = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
            server.setSoTimeout(4000);
        }
        int port() { return server.getLocalPort(); }
        void accept() throws IOException {
            peer = server.accept();
            peer.setSoTimeout(4000);
            input = reader(peer);
            output = new BufferedWriter(new OutputStreamWriter(peer.getOutputStream(), StandardCharsets.UTF_8));
        }
        void connect(ChatService service, String nickname, String world, String party) throws Exception {
            service.configure(new ChatService.Settings("127.0.0.1", port(), false, nickname, world, party));
            service.connect();
            accept();
            check(read().equals("NICK " + nickname), "configured NICK sent");
            check(read().startsWith("USER " + nickname + " "), "standard USER sent without MC credentials");
            check(service.isConnecting() && !service.isConnected(), "TCP open does not claim registered");
            send(":fixture 001 " + nickname + " :welcome");
            if (!world.isEmpty()) check(read().equals("JOIN " + world), "World JOIN follows 001");
            if (!party.isEmpty()) check(read().equals("JOIN " + party), "Party JOIN follows 001");
            waitFor(service::isConnected, "001 registered");
        }
        void send(String line) throws IOException { output.write(line + "\r\n"); output.flush(); }
        String read() throws IOException {
            String line = input.readLine();
            if (line == null) throw new IOException("fixture saw unexpected EOF");
            return line;
        }
        void barrier() throws IOException {
            String nonce = "barrier" + ++barriers;
            send("PING :" + nonce);
            check(read().equals("PONG :" + nonce), "fixture event barrier");
        }
        @Override public void close() throws IOException { if (peer != null) peer.close(); server.close(); }
    }

    private static InputStream input(String value) { return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8)); }
    private static BufferedReader reader(Socket socket) throws IOException { return new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)); }
    private static void writer(Socket socket, String line) throws IOException { socket.getOutputStream().write((line + "\r\n").getBytes(StandardCharsets.UTF_8)); socket.getOutputStream().flush(); }
    private static void waitFor(BooleanSupplier condition, String message) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(5);
        check(condition.getAsBoolean(), message);
    }
    @FunctionalInterface private interface Action { void run() throws Exception; }
    private static void expect(Class<? extends Throwable> type, Action action) throws Exception {
        try { action.run(); }
        catch (Throwable failure) { if (type.isInstance(failure)) { assertions++; return; } throw failure; }
        throw new AssertionError("Expected " + type.getSimpleName());
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        assertions++;
    }
}
