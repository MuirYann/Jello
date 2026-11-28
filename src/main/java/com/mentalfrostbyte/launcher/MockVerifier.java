  
                                                                                     
                                                                                
   
package com.mentalfrostbyte.launcher;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class MockVerifier {
    public static void main(String[] args) {
        if (GraphicsEnvironment.isHeadless()) {
            net.minecraft.client.main.Main.main(args);
            return;
        }

        CountDownLatch done = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> new VerifierWindow(args, done).setVisible(true));
        try {
            done.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        net.minecraft.client.main.Main.main(args);
    }

    private static final class VerifierWindow extends JFrame {
        private final String[] args;
        private final CountDownLatch done;
        private final JProgressBar bar = new JProgressBar(0, 100);
        private final JLabel status = new JLabel("Preparing local runtime...");
        private final JLabel detail = new JLabel("Local build check - no account or license validation");
        private final Timer timer;
        private int progress;

        VerifierWindow(String[] args, CountDownLatch done) {
            this.args = args;
            this.done = done;

            this.setUndecorated(true);
            this.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            this.setSize(470, 260);
            this.setLocationRelativeTo(null);
            this.setAlwaysOnTop(true);
            this.setBackground(new Color(10, 11, 15));

            JPanel root = new JPanel(new BorderLayout());
            root.setBackground(new Color(10, 11, 15));
            root.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(new Color(45, 48, 60), 1),
                    new EmptyBorder(18, 22, 16, 22)
            ));
            this.setContentPane(root);

            JLabel title = new JLabel("SIGMA  //  LOCAL VERIFICATION");
            title.setFont(new Font("Segoe UI", Font.BOLD, 18));
            title.setForeground(new Color(235, 238, 245));

            JLabel sub = new JLabel("LOCAL BUILD CHECK");
            sub.setFont(new Font("Segoe UI", Font.PLAIN, 10));
            sub.setForeground(new Color(120, 200, 255));

            JPanel header = new JPanel();
            header.setOpaque(false);
            header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
            header.add(title);
            header.add(Box.createVerticalStrut(4));
            header.add(sub);
            root.add(header, BorderLayout.NORTH);

            JPanel body = new JPanel();
            body.setOpaque(false);
            body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
            body.add(Box.createVerticalStrut(26));

            this.bar.setStringPainted(true);
            this.bar.setForeground(new Color(66, 171, 255));
            this.bar.setBackground(new Color(27, 30, 39));
            this.bar.setBorderPainted(false);
            this.bar.setPreferredSize(new Dimension(420, 14));
            body.add(this.bar);
            body.add(Box.createVerticalStrut(12));

            this.status.setFont(new Font("Segoe UI", Font.PLAIN, 12));
            this.status.setForeground(new Color(205, 210, 222));
            body.add(this.status);
            body.add(Box.createVerticalStrut(5));

            this.detail.setFont(new Font("Segoe UI", Font.PLAIN, 10));
            this.detail.setForeground(new Color(120, 126, 142));
            body.add(this.detail);
            root.add(body, BorderLayout.CENTER);

            JLabel foot = new JLabel("Local mock screen - no authentication is performed");
            foot.setFont(new Font("Segoe UI", Font.PLAIN, 10));
            foot.setForeground(new Color(92, 98, 112));
            root.add(foot, BorderLayout.SOUTH);

            this.timer = new Timer(60, e -> this.tick());
            this.timer.start();
        }

        private void tick() {
            this.progress = Math.min(100, this.progress + 2);
            this.bar.setValue(this.progress);

            if (this.progress < 22) {
                this.status.setText("Checking local client files...");
            } else if (this.progress < 48) {
                this.status.setText("Loading modules and resources...");
            } else if (this.progress < 74) {
                this.status.setText("Preparing render backend...");
            } else if (this.progress < 100) {
                this.status.setText("Starting Minecraft...");
            } else {
                this.status.setText("Ready");
            }

            if (this.progress >= 100) {
                this.timer.stop();
                this.setVisible(false);
                this.dispose();
                this.done.countDown();
            }
        }
    }
}
