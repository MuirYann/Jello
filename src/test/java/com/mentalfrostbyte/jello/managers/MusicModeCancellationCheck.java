package com.mentalfrostbyte.jello.managers;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.managers.util.Thumbnails;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.mentalfrostbyte.jello.util.client.network.youtube.YoutubeContentType;
import com.mentalfrostbyte.jello.util.client.network.youtube.YoutubeVideoData;
import com.mentalfrostbyte.jello.util.system.sound.AudioRepeatMode;

import javax.sound.sampled.SourceDataLine;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Exercises real cancellation/control methods without starting Minecraft, audio, or network I/O. */
public final class MusicModeCancellationCheck {
    public static void main(String[] args) throws Exception {
        Client client = Client.getInstance();
        ClientMode originalMode = client.clientMode;
        try {
            client.clientMode = ClientMode.JELLO;
            pauseAndResumeKeepGeneration();
            modeSwitchCancelsOwnedResources();
            classicRejectsStartAndResume();
        } finally {
            client.clientMode = originalMode;
        }
        System.out.println("MusicModeCancellationCheck passed");
    }

    private static void pauseAndResumeKeepGeneration() throws Exception {
        MusicManager manager = new MusicManager();
        set(manager, "modeSwitchStopped", false);
        int generation = (int) get(manager, "playbackGeneration");
        AtomicReference<Object> result = new AtomicReference<>();
        CountDownLatch ready = new CountDownLatch(1);
        Thread waiter = new Thread(() -> {
            ready.countDown();
            try {
                result.set(call(manager, "awaitPlayback", new Class<?>[]{int.class}, generation));
            } catch (Exception e) {
                result.set(e);
            }
        }, "MusicPauseCheck");
        waiter.setDaemon(true);
        set(manager, "audioThread", waiter);
        waiter.start();
        check(ready.await(1, TimeUnit.SECONDS), "pause waiter started");
        manager.setPlaying(true);
        waiter.join(1000L);
        check(Boolean.TRUE.equals(result.get()), "ordinary resume releases paused playback");
        manager.setPlaying(false);
        check((int) get(manager, "playbackGeneration") == generation, "pause/resume keeps generation");
        check(!(boolean) get(manager, "modeSwitchStopped"), "ordinary pause keeps mode session");
        manager.stopForModeSwitch();
    }

    private static void modeSwitchCancelsOwnedResources() throws Exception {
        MusicManager manager = new MusicManager();
        set(manager, "modeSwitchStopped", false);
        set(manager, "playing", true);
        Thumbnails playlist = new Thumbnails("check", "check", YoutubeContentType.PLAYLIST);
        set(manager, "videoManager", playlist);
        set(manager, "volume", 37);
        set(manager, "repeat", AudioRepeatMode.LOOP_CURRENT);
        AtomicBoolean lineClosed = new AtomicBoolean();
        SourceDataLine oldLine = fakeLine(lineClosed);
        manager.sourceDataLine = oldLine;
        AtomicBoolean inputClosed = new AtomicBoolean();
        set(manager, "audioInput", new ByteArrayInputStream(new byte[0]) {
            @Override public void close() { inputClosed.set(true); }
        });
        set(manager, "requestedCoverKey", "old-cover");
        AtomicInteger covers = (AtomicInteger) get(manager, "coverGeneration");
        set(manager, "requestedCoverGeneration", covers.get());
        int oldCoverGeneration = covers.get();
        AtomicInteger lyrics = (AtomicInteger) get(manager, "lyricsGeneration");
        int oldLyricsGeneration = lyrics.get();
        int oldGeneration = (int) get(manager, "playbackGeneration");
        CountDownLatch started = new CountDownLatch(3);
        CountDownLatch interrupted = new CountDownLatch(3);
        Thread audio = interruptibleWorker(started, interrupted);
        Thread cover = interruptibleWorker(started, interrupted);
        Thread lyric = interruptibleWorker(started, interrupted);
        set(manager, "audioThread", audio);
        set(manager, "coverThread", cover);
        set(manager, "lyricsThread", lyric);
        audio.start();
        cover.start();
        lyric.start();
        check(started.await(1, TimeUnit.SECONDS), "all old tasks started");
        manager.stopForModeSwitch();
        check(interrupted.await(1, TimeUnit.SECONDS), "audio/cover/lyrics tasks interrupted");
        check(lineClosed.get() && inputClosed.get(), "old line and input closed");
        check(manager.sourceDataLine == null && get(manager, "audioThread") == null, "old ownership detached");
        check(!manager.isPlayingSong(), "switch stops playback before global mode changes");
        check(get(manager, "videoManager") == playlist && manager.getVolume() == 37
                && manager.getRepeat() == AudioRepeatMode.LOOP_CURRENT, "playlist and preferences retained");
        check(covers.get() != oldCoverGeneration && lyrics.get() != oldLyricsGeneration,
                "cover and lyric generations invalidated");
        check(get(manager, "currentVideo") == null && get(manager, "pendingProcessedCover") == null,
                "pending cover work cleared");
        set(manager, "modeSwitchStopped", false); // A later explicit Jello play action.
        set(manager, "playing", true);
        check(!(boolean) call(manager, "isCurrentPlayback", new Class<?>[]{int.class}, oldGeneration),
                "old audio stays invalid after returning to Jello");
        check(!(boolean) call(manager, "isCurrentCoverRequest", new Class<?>[]{String.class, int.class},
                "old-cover", oldCoverGeneration), "old cover stays invalid after returning to Jello");
        SourceDataLine newLine = fakeLine(new AtomicBoolean());
        check(!(boolean) call(manager, "attachAudioLine", new Class<?>[]{int.class, SourceDataLine.class},
                oldGeneration, newLine), "old task cannot attach a new audio line");
        manager.sourceDataLine = newLine;
        call(manager, "stopPlaybackIfCurrent", new Class<?>[]{int.class}, oldGeneration);
        check(manager.isPlayingSong() && manager.sourceDataLine == newLine, "old completion cannot stop new playback");
        manager.stopForModeSwitch();
    }

    private static void classicRejectsStartAndResume() throws Exception {
        Client.getInstance().clientMode = ClientMode.CLASSIC;
        MusicManager manager = new MusicManager();
        int generation = (int) get(manager, "playbackGeneration");
        manager.setPlaying(true);
        manager.playSong(null, new YoutubeVideoData("file:///unused.mp3", "unused", null));
        manager.playPreviousSong();
        manager.playNextSong();
        manager.setDuration(3.0);
        check(!manager.isPlayingSong() && get(manager, "audioThread") == null,
                "Classic rejects all playback/resume entry points");
        check((int) get(manager, "playbackGeneration") == generation, "Classic starts no playback task");
    }

    private static Thread interruptibleWorker(CountDownLatch started, CountDownLatch interrupted) {
        Thread worker = new Thread(() -> {
            started.countDown();
            try {
                new CountDownLatch(1).await();
            } catch (InterruptedException expected) {
                interrupted.countDown();
            }
        }, "MusicCancellationCheck");
        worker.setDaemon(true);
        return worker;
    }

    private static SourceDataLine fakeLine(AtomicBoolean closed) {
        return (SourceDataLine) Proxy.newProxyInstance(MusicModeCancellationCheck.class.getClassLoader(),
                new Class<?>[]{SourceDataLine.class}, (proxy, method, args) -> {
                    if (method.getName().equals("close")) closed.set(true);
                    if (method.getReturnType() == boolean.class) return false;
                    if (method.getReturnType() == int.class) return 0;
                    if (method.getReturnType() == long.class) return 0L;
                    if (method.getReturnType() == float.class) return 0.0F;
                    return null;
                });
    }

    private static Object get(Object object, String name) throws Exception {
        Field field = MusicManager.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    private static void set(Object object, String name, Object value) throws Exception {
        Field field = MusicManager.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    private static Object call(Object object, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = MusicManager.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(object, args);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
