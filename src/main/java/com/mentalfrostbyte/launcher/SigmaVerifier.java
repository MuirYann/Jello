package com.mentalfrostbyte.launcher;

import javax.swing.*;
import java.awt.*;
import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class SigmaVerifier {
    private static final String FRAME_CLASS = "info.sigmaclient.jelloprelauncher.gui.DownloadFrame";
    private static final long VERIFY_MILLIS = 3000L;
    private static final long CLIENT_START_DELAY = 2000L;

    public static void main(String[] args) {
        if (GraphicsEnvironment.isHeadless()) {
            net.minecraft.client.main.Main.main(args);
            return;
        }

        final JFrame[] frame = new JFrame[1];
        final Method[] setProgress = new Method[1];
        final CountDownLatch ready = new CountDownLatch(1);

        SwingUtilities.invokeLater(() -> {
            try {
                Class<?> frameClass = Class.forName(FRAME_CLASS);
                Object instance = frameClass.getDeclaredConstructor().newInstance();
                if (instance instanceof JFrame f) {
                    f.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
                    f.setTitle("Sigma Jello Bootstrap");
                    f.setAlwaysOnTop(true);
                    Method progress = frameClass.getMethod("setProgress", int.class, String.class);
                    progress.invoke(f, 0, "Checking local client files...");
                    frame[0] = f;
                    setProgress[0] = progress;
                }
            } catch (Throwable throwable) {
                throwable.printStackTrace();
            } finally {
                ready.countDown();
            }
        });

        try {
            ready.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        if (frame[0] == null) {
            net.minecraft.client.main.Main.main(args);
            return;
        }

        Thread clientThread = new Thread(() -> {
            try {
                Thread.sleep(CLIENT_START_DELAY);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            try {
                net.minecraft.client.main.Main.main(args);
            } catch (Throwable throwable) {
                throwable.printStackTrace();
            }
        }, "SigmaClientMain");
        clientThread.setDaemon(false);
        clientThread.start();

        long startNanos = System.nanoTime();
        for (int i = 1; i <= 100; i++) {
            long targetNanos = startNanos + (VERIFY_MILLIS * 1_000_000L * i) / 100L;
            long remainingNanos = targetNanos - System.nanoTime();
            if (remainingNanos > 0L) {
                try {
                    TimeUnit.NANOSECONDS.sleep(remainingNanos);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            try {
                setProgress[0].invoke(frame[0], i, stage(i));
            } catch (Throwable ignored) {
                break;
            }
        }

        JFrame f = frame[0];
        if (f != null) {
            SwingUtilities.invokeLater(() -> {
                f.setVisible(false);
                f.dispose();
            });
        }
    }

    private static String stage(int progress) {
        if (progress < 24) {
            return "Checking local client files...";
        }
        if (progress < 48) {
            return "Loading modules and resources...";
        }
        if (progress < 72) {
            return "Preparing render backend...";
        }
        if (progress < 96) {
            return "Starting Minecraft...";
        }
        return "Ready";
    }
}
