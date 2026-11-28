import java.io.File;
import java.util.Arrays;

import net.minecraft.client.main.Main;

public class Start {
    public static void main(String[] args) {
        Main.main(concat(new String[]{"--version", "vanilla", "--accessToken", "0", "--assetsDir", resolveAssetsDirectory(),
                "--assetIndex", "1.16", "--userProperties", "{}"}, args));
    }

    private static String resolveAssetsDirectory() {
        String fromEnvironment = System.getenv("assetDirectory");
        if (fromEnvironment != null && !fromEnvironment.isBlank()) {
            return fromEnvironment;
        }

        File local = new File("assets");
        if (hasIndex(local)) {
            return local.getAbsolutePath();
        }

        String appData = System.getenv("APPDATA");
        if (appData != null && !appData.isBlank()) {
            File official = new File(new File(appData, ".minecraft"), "assets");
            if (hasIndex(official)) {
                return official.getAbsolutePath();
            }
        }

        File home = new File(new File(System.getProperty("user.home", "."), ".minecraft"), "assets");
        if (hasIndex(home)) {
            return home.getAbsolutePath();
        }

        return local.getAbsolutePath();
    }

    private static boolean hasIndex(File assetsDirectory) {
        return new File(new File(assetsDirectory, "indexes"), "1.16.json").isFile();
    }

    public static <T> T[] concat(T[] first, T[] second) {
        T[] result = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, result, first.length, second.length);
        return result;
    }
}
