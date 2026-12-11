package com.mentalfrostbyte.jello.util.client.recording;

import javax.net.ssl.HttpsURLConnection;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Pinned, bounded Windows bootstrap. Called only from the asynchronous encoder detector. */
final class FfmpegBootstrap {
    static final String VERSION = "9.1";
    // Published asset digest: https://api.github.com/repos/GyanD/codexffmpeg/releases/tags/9.1
    // Gyan is one of the Windows binary providers linked by https://ffmpeg.org/download.html.
    static final URI DOWNLOAD = URI.create("https://github.com/GyanD/codexffmpeg/releases/download/9.1/ffmpeg-9.1-essentials_build.zip");
    static final String ARCHIVE_SHA256 = "b9bbbb3acece000cbeec994f856649354e52c773807841e78908374b24d658fd";
    static final String EXECUTABLE_SHA256 = "ed8f66cb877087a96f5bbb40a2944f0e764f2ad8870d5cb647360d912e62bc07";
    static final long MAX_DOWNLOAD_BYTES = 128L * 1024 * 1024;
    static final long MAX_ENTRY_BYTES = 128L * 1024 * 1024;
    static final long MAX_EXPANDED_BYTES = 512L * 1024 * 1024;
    static final Duration DOWNLOAD_TIMEOUT = Duration.ofSeconds(120);
    private static final String ROOT = "ffmpeg-9.1-essentials_build/";
    private static final Set<String> HTTPS_HOSTS = Set.of("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com");
    private static final Set<Path> ATTEMPTED = ConcurrentHashMap.newKeySet();

    private FfmpegBootstrap() { }

    static boolean supportedPlatform() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        return os.startsWith("windows") && (arch.equals("amd64") || arch.equals("x86_64"));
    }

    static Path toolsDirectory(Path recordings) {
        Path parent = recordings.toAbsolutePath().normalize().getParent();
        return (parent == null ? recordings.toAbsolutePath().normalize() : parent).resolve("tools");
    }

    static Path installedExecutable(Path recordings) {
        return toolsDirectory(recordings).resolve("ffmpeg-" + VERSION + "-win64").resolve("ffmpeg.exe");
    }

    static Path existing(Path recordings) throws IOException {
        Path tool = installedExecutable(recordings);
        if (!Files.exists(tool, LinkOption.NOFOLLOW_LINKS)) return null;
        safeAncestors(tool);
        verifyHash(tool, EXECUTABLE_SHA256, MAX_ENTRY_BYTES);
        return tool;
    }

    static Path install(Path recordings, Consumer<String> status) throws IOException {
        if (!supportedPlatform()) throw new IOException("Automatic FFmpeg installation supports Windows x64; set sigma.ffmpeg or SIGMA_FFMPEG on this platform");
        Path present = existing(recordings);
        if (present != null) return present;
        Path tools = toolsDirectory(recordings);
        if (!ATTEMPTED.add(tools)) throw new IOException("FFmpeg automatic installation already failed this run; check the connection or set sigma.ffmpeg / SIGMA_FFMPEG, then restart to retry");
        safeAncestors(tools);
        Files.createDirectories(tools);
        Path lockPath = tools.resolve(".sigma-ffmpeg-install.lock");
        if (Files.isSymbolicLink(lockPath)) throw new IOException("Refusing a symbolic FFmpeg installation lock");
        try (FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock lock = channel.tryLock()) {
            if (lock == null) throw new IOException("Another client is installing FFmpeg; wait for it to finish and retry");
            present = existing(recordings);
            if (present != null) return present;
            Path archive = Files.createTempFile(tools, ".sigma-ffmpeg-", ".zip.part");
            Path stage = Files.createTempDirectory(tools, ".sigma-ffmpeg-stage-");
            try {
                status.accept("Downloading verified FFmpeg " + VERSION + "…");
                download(DOWNLOAD, archive, DOWNLOAD_TIMEOUT, status);
                status.accept("Verifying FFmpeg archive SHA-256…");
                installArchive(archive, stage, installedExecutable(recordings).getParent(), ARCHIVE_SHA256, EXECUTABLE_SHA256, status);
                return existing(recordings);
            } finally {
                Files.deleteIfExists(archive);
                cleanupStage(stage);
            }
        } catch (java.nio.channels.OverlappingFileLockException failure) {
            throw new IOException("FFmpeg installation is already running", failure);
        }
    }

    /** Package fixture seam; production always passes the two pinned hashes above. */
    static void installArchive(Path archive, Path stage, Path destination, String archiveHash,
                               String executableHash, Consumer<String> status) throws IOException {
        safeAncestors(stage);
        safeAncestors(destination);
        if (!stage.getParent().equals(destination.getParent()) || Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Refusing to replace an existing FFmpeg installation");
        }
        verifyHash(archive, archiveHash, MAX_DOWNLOAD_BYTES);
        status.accept("Extracting verified FFmpeg…");
        extract(archive, stage);
        Path executable = stage.resolve("ffmpeg.exe");
        verifyHash(executable, executableHash, MAX_ENTRY_BYTES);
        String version = FfmpegProcess.capture(java.util.List.of(executable.toString(), "-hide_banner", "-version"), Duration.ofSeconds(4));
        if (!version.startsWith("ffmpeg version " + VERSION + "-")) throw new IOException("Downloaded FFmpeg has an unexpected version");
        status.accept("Installing verified FFmpeg atomically…");
        try { Files.move(stage, destination, StandardCopyOption.ATOMIC_MOVE); }
        catch (AtomicMoveNotSupportedException failure) { throw new IOException("FFmpeg tools drive must support atomic installation", failure); }
    }

    static void extract(Path archive, Path stage) throws IOException {
        long total = 0;
        int entries = 0;
        Set<String> names = new java.util.HashSet<>();
        boolean executable = false, license = false;
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            var iterator = zip.entries();
            while (iterator.hasMoreElements()) {
                ZipEntry entry = iterator.nextElement();
                String name = entry.getName();
                validateEntryName(name);
                if (++entries > 2048 || !names.add(name)) throw new IOException("FFmpeg archive contains too many or duplicate entries");
                long size = entry.getSize();
                if (size < 0 || size > MAX_ENTRY_BYTES || total > MAX_EXPANDED_BYTES - size) throw new IOException("FFmpeg archive exceeds its extraction limit");
                total += size;
                String output;
                if (name.equals(ROOT + "bin/ffmpeg.exe")) { output = "ffmpeg.exe"; executable = true; }
                else if (name.equals(ROOT + "LICENSE")) { output = "LICENSE"; license = true; }
                else if (name.equals(ROOT + "README.txt")) output = "README.txt";
                else continue;
                if (entry.isDirectory()) throw new IOException("Invalid FFmpeg archive file entry");
                Path target = stage.resolve(output);
                // Never resolve archive paths as disk paths: only three fixed, flat filenames are extracted.
                try (InputStream input = zip.getInputStream(entry);
                     OutputStream out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW)) {
                    long copied = copyBounded(input, out, MAX_ENTRY_BYTES, 0, null);
                    if (copied != size) throw new IOException("Truncated FFmpeg archive entry");
                }
            }
        }
        if (!executable || !license) throw new IOException("FFmpeg archive is missing its executable or license");
    }

    static void validateEntryName(String name) throws IOException {
        if (name.isEmpty() || name.length() > 512 || name.startsWith("/") || name.contains("\\") || name.contains(":") || name.indexOf('\0') >= 0) {
            throw new IOException("Unsafe FFmpeg archive path");
        }
        for (String component : name.split("/")) {
            if (component.isEmpty() || component.equals(".") || component.equals("..")) throw new IOException("Unsafe FFmpeg archive path");
        }
    }

    static void download(URI source, Path output, Duration timeout, Consumer<String> status) throws IOException {
        long deadline = System.nanoTime() + timeout.toNanos();
        URI current = source;
        for (int redirect = 0; redirect <= 4; redirect++) {
            validateDownloadUri(current);
            HttpsURLConnection connection = (HttpsURLConnection) current.toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(8_000);
            connection.setReadTimeout(5_000);
            connection.setRequestProperty("User-Agent", "Sigma-Recording/1");
            connection.setRequestProperty("Accept-Encoding", "identity");
            try {
                if (System.nanoTime() >= deadline) throw new IOException("FFmpeg download exceeded its time limit");
                int code = connection.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new IOException("FFmpeg download redirect has no destination");
                    current = current.resolve(location);
                    continue;
                }
                if (code != 200) throw new IOException("FFmpeg download returned HTTP " + code);
                long declared = connection.getContentLengthLong();
                if (declared > MAX_DOWNLOAD_BYTES) throw new IOException("FFmpeg download exceeds its size limit");
                try (InputStream input = connection.getInputStream();
                     OutputStream out = Files.newOutputStream(output, StandardOpenOption.TRUNCATE_EXISTING)) {
                    final long length = declared;
                    long count = copyBounded(input, out, MAX_DOWNLOAD_BYTES, deadline, bytes -> status.accept(length > 0
                            ? "Downloading verified FFmpeg " + VERSION + ": " + Math.min(100, bytes * 100 / length) + "%"
                            : "Downloading verified FFmpeg " + VERSION + ": " + bytes / (1024 * 1024) + " MiB"));
                    if (declared >= 0 && count != declared) throw new IOException("FFmpeg download ended before the complete archive arrived");
                }
                return;
            } finally { connection.disconnect(); }
        }
        throw new IOException("FFmpeg download exceeded its redirect limit");
    }

    static void validateDownloadUri(URI uri) throws IOException {
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null || uri.getFragment() != null
                || uri.getPort() != -1 && uri.getPort() != 443 || !HTTPS_HOSTS.contains(uri.getHost())) {
            throw new IOException("Refusing an untrusted FFmpeg download URL");
        }
    }

    static long copyBounded(InputStream input, OutputStream out, long limit, long deadline, Consumer<Long> progress) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long total = 0, reported = -1;
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("FFmpeg installation was interrupted");
            if (deadline != 0 && System.nanoTime() >= deadline) throw new IOException("FFmpeg download exceeded its time limit");
            if (count > limit - total) throw new IOException("FFmpeg data exceeds its bounded size limit");
            out.write(buffer, 0, count);
            total += count;
            if (progress != null && total / (1024 * 1024) != reported) {
                reported = total / (1024 * 1024);
                progress.accept(total);
            }
        }
        return total;
    }

    static void verifyHash(Path file, String expected, long maximum) throws IOException {
        if (Files.isSymbolicLink(file) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > maximum) {
            throw new IOException("FFmpeg file is missing, unsafe, or exceeds its size limit");
        }
        MessageDigest digest;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
        try (InputStream input = Files.newInputStream(file)) {
            byte[] bytes = new byte[64 * 1024];
            long total = 0;
            int count;
            while ((count = input.read(bytes)) != -1) {
                if (count > maximum - total) throw new IOException("FFmpeg file exceeds its size limit");
                digest.update(bytes, 0, count); total += count;
            }
        }
        if (!HexFormat.of().formatHex(digest.digest()).equals(expected)) throw new IOException("FFmpeg SHA-256 verification failed; refusing to run the downloaded file");
    }

    private static void safeAncestors(Path path) throws IOException {
        for (Path current = path.toAbsolutePath().normalize(); current != null; current = current.getParent()) {
            if (Files.isSymbolicLink(current)) throw new IOException("Refusing a symbolic FFmpeg installation path");
        }
    }

    private static void cleanupStage(Path stage) throws IOException {
        if (!Files.exists(stage, LinkOption.NOFOLLOW_LINKS)) return;
        // This private staging directory contains only our fixed names, never arbitrary archive paths.
        for (String name : java.util.List.of("ffmpeg.exe", "LICENSE", "README.txt")) Files.deleteIfExists(stage.resolve(name));
        Files.deleteIfExists(stage);
    }
}
