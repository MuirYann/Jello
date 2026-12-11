package com.mentalfrostbyte.jello.util.client.recording;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.CRC32;

/** JDK-only local repository. Stable UUID folders make display renames independent of open readers. */
final class RecordingStore {
    static final long MAX_LIBRARY_BYTES = 8L * 1024 * 1024 * 1024;
    static final long MAX_RECORDING_BYTES = 2L * 1024 * 1024 * 1024;
    static final long MAX_DURATION_MILLIS = 60L * 60L * 1000L;
    static final int MAX_FRAMES = 720_000;
    static final int MAX_RECORDINGS = 512;
    private static final int META_MAGIC = 0x4a524d31; // JRM1
    private static final int MAX_METADATA_BYTES = 1_048_576;
    private static final Pattern UUID_PATTERN = Pattern.compile("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}");
    private static final Pattern FRAME_NAME = Pattern.compile("[0-9]{8}\\.frame");
    private static final DateTimeFormatter NAME_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss").withZone(ZoneId.systemDefault());
    private final Path root;
    private final Consumer<String> warnings;
    private final Map<String, Stored> entries = new HashMap<>();
    private final AtomicLong usedBytes = new AtomicLong();
    private boolean loaded;
    private final Object previewLock = new Object();
    private VideoFrameReader previewReader;
    private String previewRecording;
    private int previewWidth, previewHeight;

    RecordingStore(Path directory, Consumer<String> warnings) throws IOException {
        this.root = directory.toAbsolutePath().normalize();
        this.warnings = warnings;
        if (Files.isSymbolicLink(root)) throw new IOException("Recordings directory cannot be a symbolic link");
        Files.createDirectories(root);
        try (Stream<Path> paths = Files.walk(root, 3)) {
            long size = 0;
            for (Path path : (Iterable<Path>) paths::iterator) {
                if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) size = Math.addExact(size, Files.size(path));
            }
            usedBytes.set(size);
        }
    }
    Path directory() { return root; }
    long usedBytes() { return usedBytes.get(); }

    synchronized List<RecordingEntry> list() throws IOException {
        load();
        List<RecordingEntry> result = new ArrayList<>();
        for (Stored stored : entries.values()) if (stored.complete && stored.entry.frameCount > 0) result.add(stored.entry);
        result.sort(Comparator.comparingLong(RecordingEntry::createdAt).reversed());
        return List.copyOf(result);
    }

    private void load() throws IOException {
        if (loaded) return;
        if (Files.isSymbolicLink(root)) throw new IOException("Recordings directory changed to a symbolic link");
        int count = 0;
        try (DirectoryStream<Path> children = Files.newDirectoryStream(root)) {
            for (Path child : children) {
                if (!UUID_PATTERN.matcher(child.getFileName().toString()).matches()
                        || !Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(child)) continue;
                if (++count > MAX_RECORDINGS) {
                    warnings.accept("Recording library exceeds the 512-recording limit");
                    break;
                }
                try { recover(child); }
                catch (IOException | RuntimeException failure) { warnings.accept("Could not recover " + child.getFileName() + ": " + failure.getMessage()); }
            }
        }
        loaded = true;
    }

    private void recover(Path folder) throws IOException {
        String id = folder.getFileName().toString();
        Metadata metadata = null;
        boolean repaired = false;
        try { metadata = readMetadata(child(folder, "recording.meta")); }
        catch (IOException | RuntimeException ignored) {
            repaired = true;
            try { metadata = readMetadata(child(folder, "recording.meta.bak")); }
            catch (IOException | RuntimeException alsoIgnored) { /* Rebuild from committed frame headers. */ }
        }
        if (metadata != null && !metadata.entry.id.equals(id)) { metadata = null; repaired = true; }
        Path videoIndex = child(folder, VideoFrameIndex.INDEX);
        if (Files.exists(videoIndex, LinkOption.NOFOLLOW_LINKS)) {
            recoverVideo(folder, metadata, repaired);
            return;
        }
        if (Files.exists(child(folder, ".video-times.part"), LinkOption.NOFOLLOW_LINKS)) {
            warnings.accept("Interrupted video recording " + id + ": partial video and timestamps were preserved for recovery");
            return;
        }
        Path framesDirectory = child(folder, "frames");
        if (!Files.isDirectory(framesDirectory, LinkOption.NOFOLLOW_LINKS)) return;
        List<Path> candidates = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(framesDirectory)) {
            for (Path file : files) {
                if (FRAME_NAME.matcher(file.getFileName().toString()).matches()) {
                    if (candidates.size() >= MAX_FRAMES) throw new IOException("Recording exceeds the frame-count limit");
                    candidates.add(file);
                }
            }
        }
        candidates.sort(Comparator.comparing(path -> path.getFileName().toString()));
        List<FrameRef> frames = new ArrayList<>();
        long previous = -1;
        long bytes = 0;
        boolean hasHud = true;
        for (Path file : candidates) {
            try {
                FrameCodec.Header header = FrameCodec.header(file);
                if (header.timestamp() <= previous) throw new IOException("Frame timestamps are not increasing");
                if (!frames.isEmpty()) {
                    FrameCodec.Header first = frames.get(0).header;
                    if (header.width() != first.width() || header.height() != first.height() || header.fps() != first.fps()) {
                        throw new IOException("Frame format changed within one recording");
                    }
                }
                if (metadata == null || !metadata.complete || repaired) FrameCodec.verify(file, header);
                frames.add(new FrameRef(file, header));
                previous = header.timestamp();
                bytes += header.fileSize();
                hasHud &= header.hudLength() > 0;
            } catch (IOException failure) {
                repaired = true;
                warnings.accept("Skipped damaged frame in " + id + ": " + failure.getMessage());
            }
        }
        if (frames.isEmpty()) return;
        FrameCodec.Header first = frames.get(0).header;
        long minimumDuration = Math.min(MAX_DURATION_MILLIS, previous + (long) Math.ceil(1000.0 / first.fps()));
        long duration = metadata == null || !metadata.complete ? minimumDuration
                : Math.max(minimumDuration, Math.min(MAX_DURATION_MILLIS, metadata.entry.durationMillis));
        String name = metadata == null ? "Recovered " + id.substring(0, 8) : metadata.entry.name;
        long created = metadata == null ? Files.getLastModifiedTime(folder, LinkOption.NOFOLLOW_LINKS).toMillis() : metadata.entry.createdAt;
        List<Long> kills = new ArrayList<>();
        Map<Long, String> killNames = new LinkedHashMap<>();
        if (metadata != null) {
            for (Long time : metadata.entry.kills) {
                if (time >= 0 && time <= duration) {
                    kills.add(time);
                    killNames.put(time, metadata.entry.killNames().getOrDefault(time, "Player"));
                }
            }
        }
        RecordingEntry entry = new RecordingEntry(id, name, metadata == null ? "Unknown (recovered)" : metadata.entry.server,
                created, duration, first.width(), first.height(), first.fps(), frames.size(), kills, killNames, hasHud);
        Stored stored = new Stored(entry, List.copyOf(frames), true, bytes);
        entries.put(id, stored);
        if (metadata == null || repaired || !metadata.complete || metadata.entry.frameCount != frames.size()
                || metadata.entry.durationMillis != duration || metadata.entry.hasHud != hasHud) {
            writeMetadata(folder, entry, true);
            warnings.accept("Recovered local recording: " + name);
        }
    }

    private void recoverVideo(Path folder, Metadata metadata, boolean repaired) throws IOException {
        VideoFrameIndex.Frames frames = VideoFrameIndex.read(child(folder, VideoFrameIndex.INDEX),
                child(folder, VideoFrameIndex.CLEAN), child(folder, VideoFrameIndex.HUD));
        String id = folder.getFileName().toString();
        long lastTime = frames.get(frames.size() - 1).header().timestamp();
        long minimumDuration = Math.min(MAX_DURATION_MILLIS, lastTime + (long) Math.ceil(1000.0 / frames.fps));
        long duration = metadata == null ? minimumDuration : Math.max(minimumDuration, metadata.entry.durationMillis);
        String name = metadata == null ? "Recovered " + id.substring(0, 8) : metadata.entry.name;
        long created = metadata == null ? Files.getLastModifiedTime(folder, LinkOption.NOFOLLOW_LINKS).toMillis() : metadata.entry.createdAt;
        List<Long> kills = metadata == null ? List.of() : metadata.entry.kills;
        Map<Long, String> names = metadata == null ? Map.of() : metadata.entry.killNames();
        RecordingEntry entry = new RecordingEntry(id, name, metadata == null ? "Unknown (recovered)" : metadata.entry.server,
                created, duration, frames.width, frames.height, frames.fps, frames.size(), kills, names, true);
        long bytes = Files.size(frames.clean) + Files.size(frames.hud) + Files.size(child(folder, VideoFrameIndex.INDEX));
        entries.put(id, new Stored(entry, frames, true, bytes));
        if (metadata == null || repaired || !metadata.complete || metadata.entry.frameCount != frames.size()
                || metadata.entry.width != frames.width || metadata.entry.height != frames.height || metadata.entry.fps != frames.fps
                || metadata.entry.durationMillis != duration) {
            writeMetadata(folder, entry, true);
            warnings.accept("Recovered local video recording: " + name);
        }
    }

    synchronized RecordingEntry create(String server, long createdAt, int width, int height, int fps) throws IOException {
        if (width < 1 || width > FrameCodec.MAX_CAPTURE_WIDTH || height < 1 || height > FrameCodec.MAX_CAPTURE_HEIGHT
                || fps < 1 || fps > 200) throw new IOException("Unsupported capture format");
        load();
        if (entries.size() >= MAX_RECORDINGS) throw new IOException("The recording library is full (512 recordings)");
        checkDiskSpace();
        String base = "Recording " + NAME_TIME.format(Instant.ofEpochMilli(createdAt));
        String name = base;
        for (int suffix = 2; nameExists(name, null); suffix++) name = base + " (" + suffix + ")";
        String id = UUID.randomUUID().toString();
        Path folder = child(root, id);
        Files.createDirectory(folder);
        Files.createDirectory(child(folder, "frames"));
        RecordingEntry entry = new RecordingEntry(id, name, server, createdAt, 0, width, height, fps, 0,
                List.of(), Map.of(), true);
        writeMetadata(folder, entry, false);
        entries.put(id, new Stored(entry, List.of(), false, 0));
        return entry;
    }

    synchronized void checkpoint(RecordingEntry entry, boolean complete, List<FrameRef> frames, long bytes) throws IOException {
        load();
        if (!entries.containsKey(entry.id)) throw new IOException("Recording does not belong to this library");
        writeMetadata(folder(entry.id), entry, complete);
        if (complete) entries.put(entry.id, new Stored(entry,
                frames instanceof VideoFrameIndex.Frames ? frames : List.copyOf(frames), true, bytes));
    }

    synchronized RecordingEntry rename(RecordingEntry requested, String value) throws IOException {
        load();
        String name = validateName(value);
        Stored stored = requireStored(requested);
        if (!stored.complete) throw new IOException("Wait for the recording writer to finish before renaming");
        if (nameExists(name, requested.id)) throw new FileAlreadyExistsException("A recording named '" + name + "' already exists");
        RecordingEntry renamed = stored.entry.withName(name);
        writeMetadata(folder(requested.id), renamed, true);
        entries.put(requested.id, new Stored(renamed, stored.frames, true, stored.bytes));
        return renamed;
    }

    synchronized List<FrameRef> frames(RecordingEntry entry) throws IOException {
        load();
        Stored stored = requireStored(entry);
        if (!stored.complete || stored.frames.isEmpty()) throw new IOException("Recording is still being saved or has no frames");
        return stored.frames;
    }

    BufferedImage readFrame(RecordingEntry entry, long timeMillis, boolean includeHud) throws IOException {
        return readFrame(entry, timeMillis, includeHud, entry == null ? 0 : entry.width, entry == null ? 0 : entry.height);
    }
    BufferedImage readPreviewFrame(RecordingEntry entry, long timeMillis, boolean includeHud, int maxWidth, int maxHeight) throws IOException {
        if (maxWidth < 1 || maxHeight < 1) throw new IllegalArgumentException("Preview bounds must be positive");
        if (entry == null) throw new IOException("Choose a recording to preview");
        double scale = Math.min(1.0, Math.min(maxWidth / (double) entry.width, maxHeight / (double) entry.height));
        int width = Math.max(1, (int) Math.round(entry.width * scale));
        int height = Math.max(1, (int) Math.round(entry.height * scale));
        return readFrame(entry, timeMillis, includeHud, width, height);
    }
    private BufferedImage readFrame(RecordingEntry entry, long timeMillis, boolean includeHud, int width, int height) throws IOException {
        FrameRef frame = frameAt(frames(entry), timeMillis);
        if (!frame.isVideo()) return resize(FrameCodec.read(frame.path, frame.header, includeHud), width, height);
        synchronized (previewLock) {
            if (previewReader == null || !entry.id.equals(previewRecording) || width != previewWidth || height != previewHeight) {
                closeReaderLocked();
                previewReader = new VideoFrameReader(this, width, height);
                previewRecording = entry.id; previewWidth = width; previewHeight = height;
            }
            try { return previewReader.image(frame, includeHud); }
            catch (IOException failure) { closeReaderLocked(); throw failure; }
        }
    }
    private static BufferedImage resize(BufferedImage source, int width, int height) {
        if (source.getWidth() == width && source.getHeight() == height && source.getType() == BufferedImage.TYPE_INT_RGB) return source;
        BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = result.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally { graphics.dispose(); }
        return result;
    }
    void closeReaders() {
        synchronized (previewLock) { closeReaderLocked(); }
    }
    private void closeReaderLocked() {
        if (previewReader != null) previewReader.close();
        previewReader = null; previewRecording = null; previewWidth = previewHeight = 0;
    }

    synchronized void delete(RecordingEntry requested) throws IOException {
        load();
        Stored stored = requireStored(requested);
        if (!stored.complete || stored.entry.frameCount == 0) throw new IOException("Wait for the recording to finish saving before deleting it");
        Path source = folder(stored.entry.id);
        if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(source)) throw new IOException("Recording folder is unavailable or unsafe");
        List<Path> contents = new ArrayList<>();
        long bytes = 0;
        Path frameFolder = child(source, "frames");
        try (DirectoryStream<Path> children = Files.newDirectoryStream(source)) {
            for (Path child : children) {
                String name = child.getFileName().toString();
                if (name.equals("frames")) {
                    if (!Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(child)) throw new IOException("Unsafe recording frames directory");
                    contents.add(child);
                    try (DirectoryStream<Path> frames = Files.newDirectoryStream(child)) {
                        for (Path frame : frames) {
                            String frameName = frame.getFileName().toString();
                            if (!(FRAME_NAME.matcher(frameName).matches() || frameName.equals(".recording-uncommitted.tmp"))
                                    || Files.isSymbolicLink(frame) || !Files.isRegularFile(frame, LinkOption.NOFOLLOW_LINKS)) {
                                throw new IOException("Refusing to delete an unexpected or unsafe recording frame path");
                            }
                            contents.add(frame); bytes = Math.addExact(bytes, Files.size(frame));
                        }
                    }
                } else if (List.of("recording.meta", "recording.meta.bak", VideoFrameIndex.INDEX, VideoFrameIndex.CLEAN,
                        VideoFrameIndex.HUD, ".clean.mkv.part", ".hud.mkv.part", ".video-times.part").contains(name)) {
                    if (Files.isSymbolicLink(child) || !Files.isRegularFile(child, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Unsafe recording file");
                    contents.add(child); bytes = Math.addExact(bytes, Files.size(child));
                } else throw new IOException("Refusing to delete an unexpected recording path: " + name);
            }
        }
        if (!contents.contains(frameFolder)) throw new IOException("Recording frames directory is missing");
        closeReaders();
        Path tombstone = child(root, ".deleting-" + stored.entry.id);
        try { Files.move(source, tombstone, java.nio.file.StandardCopyOption.ATOMIC_MOVE); }
        catch (java.nio.file.AtomicMoveNotSupportedException unsupported) { throw new IOException("This filesystem cannot safely stage recording deletion", unsupported); }
        entries.remove(stored.entry.id);
        try {
            List<Path> staged = contents.stream().map(source::relativize).map(tombstone::resolve).sorted(java.util.Comparator.comparingInt(Path::getNameCount).reversed()).toList();
            Path stagedFrames = tombstone.resolve("frames");
            for (Path path : staged) {
                Path parent = path.getParent();
                if (Files.isSymbolicLink(tombstone) || !path.toAbsolutePath().normalize().startsWith(tombstone)
                        || !(parent.equals(tombstone) || parent.equals(stagedFrames))
                        || Files.isSymbolicLink(parent) || Files.isSymbolicLink(path)) throw new IOException("Recording deletion path changed or became unsafe");
                boolean directory = path.equals(stagedFrames);
                if (directory ? !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) : !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Recording deletion path changed type");
                }
                Files.delete(path);
            }
            Files.delete(tombstone);
            releaseBytes(bytes);
        } catch (IOException failure) {
            long remaining = 0;
            try (Stream<Path> paths = Files.walk(tombstone)) {
                for (Path path : (Iterable<Path>) paths::iterator) if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) remaining = Math.addExact(remaining, Files.size(path));
            } catch (IOException countFailure) { failure.addSuppressed(countFailure); }
            releaseBytes(Math.max(0, bytes - remaining));
            throw new IOException("Recording was removed from the library, but some local files could not be cleaned up: " + failure.getMessage(), failure);
        }
    }

    static FrameRef frameAt(List<FrameRef> frames, long timeMillis) {
        int low = 0;
        int high = frames.size() - 1;
        while (low < high) {
            int middle = (low + high + 1) >>> 1;
            if (frames.get(middle).header.timestamp() <= timeMillis) low = middle;
            else high = middle - 1;
        }
        return frames.get(low);
    }

    Path framePath(String id, int index) throws IOException {
        if (index < 0 || index >= MAX_FRAMES) throw new IOException("Recording frame-count limit reached");
        return child(child(folder(id), "frames"), String.format(Locale.ROOT, "%08d.frame", index));
    }

    Path exportsDirectory() throws IOException {
        Path exports = child(root, "exports");
        Files.createDirectories(exports);
        return exports;
    }

    private Stored requireStored(RecordingEntry entry) throws IOException {
        if (entry == null || !UUID_PATTERN.matcher(entry.id).matches()) throw new IOException("Invalid recording identifier");
        folder(entry.id); // Check every path component again before use.
        Stored stored = entries.get(entry.id);
        if (stored == null) throw new IOException("Recording does not belong to this library");
        return stored;
    }
    private Path folder(String id) throws IOException {
        if (id == null || !UUID_PATTERN.matcher(id).matches()) throw new IOException("Invalid recording identifier");
        return child(root, id);
    }
    private static Path child(Path parent, String name) throws IOException {
        if (name.isBlank() || name.equals(".") || name.equals("..") || name.contains("/") || name.contains("\\")) {
            throw new IOException("Unsafe recording path component");
        }
        Path path = parent.resolve(name).toAbsolutePath().normalize();
        if (!path.getParent().equals(parent.toAbsolutePath().normalize()) || Files.isSymbolicLink(parent)
                || Files.isSymbolicLink(path)) throw new IOException("Unsafe recording path");
        return path;
    }

    static String validateName(String input) {
        if (input == null || input.isBlank() || input.length() > 80 || !input.equals(input.strip())
                || input.startsWith(".") || input.endsWith(".")) throw new IllegalArgumentException("Use a name of 1–80 characters without leading/trailing spaces or dots");
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (Character.isISOControl(c) || "<>:\"/\\|?*".indexOf(c) >= 0 || c == 0x7f) {
                throw new IllegalArgumentException("Recording name contains a reserved path character");
            }
            if (Character.isHighSurrogate(c)) {
                if (++i >= input.length() || !Character.isLowSurrogate(input.charAt(i))) throw new IllegalArgumentException("Invalid Unicode name");
            } else if (Character.isLowSurrogate(c)) throw new IllegalArgumentException("Invalid Unicode name");
        }
        String normalized = Normalizer.normalize(input, Normalizer.Form.NFC);
        String stem = normalized.split("\\.", 2)[0].toUpperCase(Locale.ROOT);
        if (stem.equals("CON") || stem.equals("PRN") || stem.equals("AUX") || stem.equals("NUL")
                || stem.equals("CLOCK$") || stem.equals("CONIN$") || stem.equals("CONOUT$")
                || stem.matches("(?:COM|LPT)[1-9¹²³]")) throw new IllegalArgumentException("Recording name is reserved by the operating system");
        return normalized;
    }
    private boolean nameExists(String name, String exceptId) {
        String key = Normalizer.normalize(name, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        for (Stored stored : entries.values()) {
            if (!stored.entry.id.equals(exceptId)
                    && Normalizer.normalize(stored.entry.name, Normalizer.Form.NFC).toLowerCase(Locale.ROOT).equals(key)) return true;
        }
        return false;
    }

    void reserveBytes(long count) throws IOException {
        if (count < 0 || count > MAX_LIBRARY_BYTES) throw new IOException("Invalid recording storage reservation");
        checkDiskSpace();
        while (true) {
            long current = usedBytes.get();
            if (current > MAX_LIBRARY_BYTES - count) throw new IOException("Recording library reached its 8 GiB disk limit");
            if (usedBytes.compareAndSet(current, current + count)) return;
        }
    }
    void releaseBytes(long count) { if (count > 0) usedBytes.updateAndGet(value -> Math.max(0, value - count)); }
    private void checkDiskSpace() throws IOException {
        if (Files.getFileStore(root).getUsableSpace() < 256L * 1024 * 1024) throw new IOException("Recording stopped: less than 256 MiB of free disk space");
        if (usedBytes.get() >= MAX_LIBRARY_BYTES) throw new IOException("Recording library reached its 8 GiB disk limit");
    }

    private void writeMetadata(Path folder, RecordingEntry entry, boolean complete) throws IOException {
        byte[] encoded = encodeMetadata(entry, complete);
        Path primary = child(folder, "recording.meta");
        Path backup = child(folder, "recording.meta.bak");
        long before = size(primary) + size(backup);
        long reservation = encoded.length * 2L;
        reserveBytes(reservation);
        try {
            AtomicFiles.write(backup, out -> out.write(encoded));
            AtomicFiles.write(primary, out -> out.write(encoded));
        } finally {
            long after = size(primary) + size(backup);
            releaseBytes(Math.max(0, reservation + before - after));
        }
    }
    private static long size(Path path) throws IOException {
        return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) ? Files.size(path) : 0;
    }
    private static byte[] encodeMetadata(RecordingEntry entry, boolean complete) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(META_MAGIC);
        out.writeUTF(entry.id);
        out.writeUTF(entry.name);
        out.writeUTF(entry.server);
        out.writeLong(entry.createdAt);
        out.writeLong(entry.durationMillis);
        out.writeInt(entry.width);
        out.writeInt(entry.height);
        out.writeInt(entry.fps);
        out.writeInt(entry.frameCount);
        out.writeBoolean(entry.hasHud);
        out.writeBoolean(complete);
        out.writeInt(entry.kills.size());
        for (long time : entry.kills) {
            out.writeLong(time);
            out.writeUTF(entry.killNames().getOrDefault(time, "Player"));
        }
        out.flush();
        CRC32 checksum = new CRC32();
        checksum.update(bytes.toByteArray());
        out.writeInt((int) checksum.getValue());
        out.flush();
        if (bytes.size() > MAX_METADATA_BYTES) throw new IOException("Recording metadata is too large");
        return bytes.toByteArray();
    }
    private static Metadata readMetadata(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(path)
                || Files.size(path) < 4 || Files.size(path) > MAX_METADATA_BYTES) throw new IOException("Missing or invalid recording metadata");
        byte[] bytes = Files.readAllBytes(path);
        CRC32 checksum = new CRC32();
        checksum.update(bytes, 0, bytes.length - 4);
        try (DataInputStream trailer = new DataInputStream(new ByteArrayInputStream(bytes, bytes.length - 4, 4))) {
            if ((int) checksum.getValue() != trailer.readInt()) throw new IOException("Recording metadata checksum failed");
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes, 0, bytes.length - 4))) {
            if (in.readInt() != META_MAGIC) throw new IOException("Unsupported recording metadata");
            String id = in.readUTF();
            String name = validateName(in.readUTF());
            String server = in.readUTF();
            long createdAt = in.readLong();
            long duration = in.readLong();
            int width = in.readInt();
            int height = in.readInt();
            int fps = in.readInt();
            int count = in.readInt();
            boolean hud = in.readBoolean();
            boolean complete = in.readBoolean();
            int killCount = in.readInt();
            if (!UUID_PATTERN.matcher(id).matches() || createdAt < 0 || duration < 0 || duration > MAX_DURATION_MILLIS
                    || width < 1 || width > FrameCodec.MAX_CAPTURE_WIDTH || height < 1 || height > FrameCodec.MAX_CAPTURE_HEIGHT
                    || fps < 1 || fps > 200 || count < 0 || count > MAX_FRAMES || killCount < 0 || killCount > 10_000) {
                throw new IOException("Invalid recording metadata values");
            }
            List<Long> kills = new ArrayList<>();
            Map<Long, String> names = new LinkedHashMap<>();
            for (int i = 0; i < killCount; i++) {
                long time = in.readLong();
                String player = in.readUTF();
                if (time < 0 || time > MAX_DURATION_MILLIS || player.length() > 256) throw new IOException("Invalid kill marker");
                kills.add(time);
                names.put(time, player);
            }
            if (in.available() != 0) throw new IOException("Unexpected recording metadata data");
            return new Metadata(new RecordingEntry(id, name, server, createdAt, duration, width, height, fps,
                    count, kills, names, hud), complete);
        }
    }
    Path videoPath(String id, String name) throws IOException { return child(folder(id), name); }

    record FrameRef(Path path, FrameCodec.Header header, int videoIndex) {
        FrameRef(Path path, FrameCodec.Header header) { this(path, header, -1); }
        boolean isVideo() { return videoIndex >= 0; }
    }
    private record Metadata(RecordingEntry entry, boolean complete) { }
    private record Stored(RecordingEntry entry, List<FrameRef> frames, boolean complete, long bytes) { }
}
